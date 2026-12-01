package com.qqbot.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qqbot.config.BotProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * DeepSeek Chat Completions 客户端（非流式）。
 * 只依赖 JDK HttpClient，避免额外 SDK。
 */
@Component
public class DeepSeekClient implements com.qqbot.agent.ToolChat {

    private static final Logger log = LoggerFactory.getLogger(DeepSeekClient.class);

    private final BotProperties props;
    private final ObjectMapper mapper;
    private final com.qqbot.budget.BudgetGuard budget;
    private final com.qqbot.memory.SharedSettings settings;
    private final com.qqbot.memory.UsageStore usage;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Autowired
    public DeepSeekClient(BotProperties props, ObjectMapper mapper,
                          com.qqbot.budget.BudgetGuard budget,
                          com.qqbot.memory.SharedSettings settings,
                          com.qqbot.memory.UsageStore usage) {
        this.props = props;
        this.mapper = mapper;
        this.budget = budget;
        this.settings = settings;
        this.usage = usage;
    }

    /** 测试/旧装配兼容：没有 SharedSettings/UsageStore 时只用 .env。 */
    public DeepSeekClient(BotProperties props, ObjectMapper mapper,
                          com.qqbot.budget.BudgetGuard budget,
                          com.qqbot.memory.SharedSettings settings) {
        this(props, mapper, budget, settings, null);
    }

    public DeepSeekClient(BotProperties props, ObjectMapper mapper,
                          com.qqbot.budget.BudgetGuard budget) {
        this(props, mapper, budget, null, null);
    }

    /** 设置页写入的值优先，其次才是 .env；改 Key 不用重启。 */
    private String setting(String key, String fallback) {
        if (settings == null) {
            return fallback;
        }
        String v = settings.get(key, null);
        return v == null || v.isBlank() ? fallback : v;
    }

    /**
     * 发起一次对话补全。
     *
     * @throws IllegalStateException 未配置 API Key
     * @throws RuntimeException      请求或解析失败
     */
    public LlmResult chat(List<Map<String, String>> messages) {
        return chat(messages, props.getLlm().getTemperature(), props.getLlm().getMaxTokens(), 0);
    }

    /** 带用户归属的普通对话，用于成本页按用户统计。 */
    public LlmResult chat(List<Map<String, String>> messages, long qqId) {
        return chat(messages, props.getLlm().getTemperature(), props.getLlm().getMaxTokens(), qqId);
    }

    /** 指定温度与输出上限（抽取/摘要用低温） */
    public LlmResult chat(List<Map<String, String>> messages, double temperature, int maxTokens) {
        return chat(messages, temperature, maxTokens, 0);
    }

    public LlmResult chat(List<Map<String, String>> messages, double temperature, int maxTokens,
                          long qqId) {
        String apiKey = setting("llm.apiKey", props.getLlm().getApiKey());
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("未配置 DeepSeek API Key（初始化页面或 .env 的 DEEPSEEK_API_KEY）");
        }
        if (budget.exceeded()) {
            throw new BudgetExceededException("今日预算用尽");
        }

        String model = setting("llm.model", props.getLlm().getModel());
        try {
            ObjectNode body = mapper.createObjectNode();
            body.put("model", model);
            body.put("temperature", temperature);
            body.put("max_tokens", maxTokens);
            body.put("stream", false);
            ArrayNode arr = body.putArray("messages");
            for (Map<String, String> m : messages) {
                ObjectNode item = arr.addObject();
                item.put("role", m.get("role"));
                item.put("content", m.get("content"));
            }

            String url = setting("llm.baseUrl", props.getLlm().getBaseUrl())
                    .replaceAll("/+$", "") + "/chat/completions";
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(90))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build();

            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new RuntimeException("DeepSeek 返回 " + response.statusCode() + ": "
                        + truncate(response.body()));
            }

            JsonNode root = mapper.readTree(response.body());
            String content = root.path("choices").path(0).path("message").path("content").asText("");
            JsonNode usageNode = root.path("usage");
            int promptTokens = usageNode.path("prompt_tokens").asInt();
            int completionTokens = usageNode.path("completion_tokens").asInt();
            log.info("LLM 完成 model={} tokens: prompt={} completion={}", model, promptTokens, completionTokens);
            // 所有模型调用都在这里记账，避免某个调用点忘记 usage.add 导致预算失真
            if (usage != null) {
                usage.add(model, promptTokens, completionTokens,
                        cost(promptTokens, completionTokens), qqId);
            }
            return new LlmResult(content.trim(), promptTokens, completionTokens);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("调用 DeepSeek 被中断", e);
        } catch (Exception e) {
            throw new RuntimeException("调用 DeepSeek 失败: " + e.getMessage(), e);
        }
    }


    /** 带工具的一次补全：tools 是 JSON Schema 数组，返回模型要调的工具 */
    @Override
    public com.qqbot.agent.ToolChatResult chat(java.util.List<java.util.Map<String, Object>> messages,
                                               java.util.List<java.util.Map<String, Object>> tools,
                                               long qqId) {
        String apiKey = setting("llm.apiKey", props.getLlm().getApiKey());
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("未配置 DeepSeek API Key（初始化页面或 .env 的 DEEPSEEK_API_KEY）");
        }
        if (budget.exceeded()) {
            throw new BudgetExceededException("今日预算用尽");
        }
        String model = setting("llm.model", props.getLlm().getModel());
        try {
            ObjectNode body = mapper.createObjectNode();
            body.put("model", model);
            body.put("temperature", props.getLlm().getTemperature());
            body.put("max_tokens", props.getLlm().getMaxTokens());
            body.put("stream", false);

            ArrayNode arr = body.putArray("messages");
            for (java.util.Map<String, Object> m : messages) {
                ObjectNode item = arr.addObject();
                item.put("role", String.valueOf(m.get("role")));
                Object content = m.get("content");
                if (content == null) {
                    item.putNull("content");
                } else {
                    item.put("content", String.valueOf(content));
                }
                if (m.get("tool_calls") instanceof java.util.List<?> calls) {
                    item.set("tool_calls", mapper.valueToTree(calls));
                }
                if (m.get("tool_call_id") != null) {
                    item.put("tool_call_id", String.valueOf(m.get("tool_call_id")));
                }
            }
            body.set("tools", mapper.valueToTree(tools));

            String url = setting("llm.baseUrl", props.getLlm().getBaseUrl())
                    .replaceAll("/+$", "") + "/chat/completions";
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(90))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new RuntimeException("DeepSeek 返回 " + response.statusCode() + ": " + truncate(response.body()));
            }
            JsonNode root = mapper.readTree(response.body());
            JsonNode message = root.path("choices").path(0).path("message");
            String content = message.path("content").asText("");
            java.util.List<com.qqbot.agent.ToolCall> calls = new java.util.ArrayList<>();
            for (JsonNode tc : message.path("tool_calls")) {
                calls.add(new com.qqbot.agent.ToolCall(
                        tc.path("id").asText(""),
                        tc.path("function").path("name").asText(""),
                        tc.path("function").path("arguments").asText("{}")));
            }
            JsonNode usageNode = root.path("usage");
            int promptTokens = usageNode.path("prompt_tokens").asInt();
            int completionTokens = usageNode.path("completion_tokens").asInt();
            log.info("LLM 完成(工具) model={} tokens: prompt={} completion={} calls={}",
                    model, promptTokens, completionTokens, calls.size());
            if (usage != null) {
                usage.add(model, promptTokens, completionTokens,
                        cost(promptTokens, completionTokens), qqId);
            }
            return new com.qqbot.agent.ToolChatResult(content, calls, promptTokens, completionTokens);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("调用 DeepSeek 被中断", e);
        } catch (Exception e) {
            throw new RuntimeException("调用 DeepSeek 失败: " + e.getMessage(), e);
        }
    }

    /** 按配置单价估算本次花费（元） */
    public double cost(int promptTokens, int completionTokens) {
        return promptTokens / 1_000_000.0 * props.getLlm().getPriceIn()
                + completionTokens / 1_000_000.0 * props.getLlm().getPriceOut();
    }

    private String truncate(String s) {
        if (s == null) {
            return "";
        }
        return s.length() <= 300 ? s : s.substring(0, 300) + "...";
    }
}
