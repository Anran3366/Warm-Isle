package com.qqbot.agent;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Agent 循环：请求 → 模型要工具 → 执行 → 回填 → 再请求。
 *
 * <p>最多 3 轮，防止模型来回调工具死循环。工具有副作用（发图/发表情），
 * 真正发出去发生在执行器里，模型只拿到一句结果摘要。</p>
 */
@Component
public class AgentRunner {

    private static final Logger log = LoggerFactory.getLogger(AgentRunner.class);
    private static final int MAX_STEPS = 3;

    /** @param text 最终正文；delivered=true 表示工具已经替它发出去了，不用再发文字 */
    public record Outcome(String text, boolean delivered, List<String> calls) {
    }

    private final ToolChat chat;
    private final ToolRegistry registry;
    private final ObjectMapper mapper;

    public AgentRunner(ToolChat chat, ToolRegistry registry, ObjectMapper mapper) {
        this.chat = chat;
        this.registry = registry;
        this.mapper = mapper;
    }

    public Outcome run(List<Map<String, Object>> messages, ToolContext ctx, long qqId) {
        List<String> called = new ArrayList<>();
        String lastText = "";
        for (int step = 0; step < MAX_STEPS; step++) {
            ToolChatResult r = chat.chat(messages, registry.specs(ctx.botId()), qqId);
            lastText = r.content();
            if (!r.wantsTools()) {
                return new Outcome(r.content(), false, called);
            }

            messages.add(assistantWithCalls(r));
            boolean needsFollowUp = false;
            for (ToolCall call : r.toolCalls()) {
                ToolResult result = invoke(call, ctx);
                called.add(call.name());
                log.info("tool_call user={} name={} args={} ok={} summary={}",
                        ctx.userId(), call.name(), call.arguments(), result.ok(), result.summary());
                messages.add(toolMessage(call.id(), result.summary()));
                needsFollowUp |= result.needsFollowUp();
                if (result.replyDelivered()) {
                    return new Outcome("", true, called);
                }
            }
            // 模型把正文和工具调用一起给了：工具执行完直接用正文，省一轮
            if (!r.content().isBlank() && !needsFollowUp) {
                return new Outcome(r.content(), false, called);
            }
        }
        log.warn("agent 超过最大轮数 user={} 已调用={} 最后正文长度={}",
                ctx.userId(), called, lastText.length());
        return new Outcome(lastText, false, called);
    }

    private ToolResult invoke(ToolCall call, ToolContext ctx) {
        Tool tool = registry.find(call.name(), ctx.botId());
        if (tool == null) {
            return ToolResult.fail("没有叫 " + call.name() + " 的工具");
        }
        Map<String, Object> args = Map.of();
        try {
            if (call.arguments() != null && !call.arguments().isBlank()) {
                args = mapper.readValue(call.arguments(), new TypeReference<Map<String, Object>>() {
                });
            }
        } catch (Exception e) {
            return ToolResult.fail("参数不是合法 JSON：" + call.arguments());
        }
        try {
            return tool.invoke(args, ctx);
        } catch (Exception e) {
            log.warn("工具执行异常 name={}: {}", call.name(), e.getMessage());
            return ToolResult.fail("执行失败：" + e.getMessage());
        }
    }

    private Map<String, Object> assistantWithCalls(ToolChatResult r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", "assistant");
        m.put("content", r.content().isBlank() ? null : r.content());
        List<Map<String, Object>> calls = new ArrayList<>();
        for (ToolCall c : r.toolCalls()) {
            calls.add(Map.of(
                    "id", c.id(),
                    "type", "function",
                    "function", Map.of("name", c.name(), "arguments", c.arguments())));
        }
        m.put("tool_calls", calls);
        return m;
    }

    private Map<String, Object> toolMessage(String callId, String summary) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", "tool");
        m.put("tool_call_id", callId);
        m.put("content", summary);
        return m;
    }
}
