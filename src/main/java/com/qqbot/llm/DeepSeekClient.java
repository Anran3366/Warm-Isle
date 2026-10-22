package com.qqbot.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qqbot.config.BotProperties;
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
public class DeepSeekClient {

    private static final Logger log = LoggerFactory.getLogger(DeepSeekClient.class);

    private final BotProperties props;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public DeepSeekClient(BotProperties props, ObjectMapper mapper) {
        this.props = props;
        this.mapper = mapper;
    }

    /**
     * 发起一次对话补全，返回助手回复文本。
     *
     * @throws IllegalStateException 未配置 API Key
     * @throws RuntimeException      请求或解析失败
     */
    public String chat(List<Map<String, String>> messages) {
        String apiKey = props.getLlm().getApiKey();
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("未配置 DeepSeek API Key（.env 里的 DEEPSEEK_API_KEY）");
        }

        try {
            ObjectNode body = mapper.createObjectNode();
            body.put("model", props.getLlm().getModel());
            body.put("temperature", props.getLlm().getTemperature());
            body.put("max_tokens", props.getLlm().getMaxTokens());
            body.put("stream", false);
            ArrayNode arr = body.putArray("messages");
            for (Map<String, String> m : messages) {
                ObjectNode item = arr.addObject();
                item.put("role", m.get("role"));
                item.put("content", m.get("content"));
            }

            String url = props.getLlm().getBaseUrl().replaceAll("/+$", "") + "/chat/completions";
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
            JsonNode usage = root.path("usage");
            log.info("LLM 完成 tokens: prompt={} completion={} costHint={}",
                    usage.path("prompt_tokens").asInt(),
                    usage.path("completion_tokens").asInt(),
                    usage.path("total_tokens").asInt());
            return content.trim();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("调用 DeepSeek 被中断", e);
        } catch (Exception e) {
            throw new RuntimeException("调用 DeepSeek 失败: " + e.getMessage(), e);
        }
    }

    private String truncate(String s) {
        if (s == null) {
            return "";
        }
        return s.length() <= 300 ? s : s.substring(0, 300) + "...";
    }
}
