package com.qqbot.agent;

import java.util.List;

/** 一次带工具的补全结果 */
public record ToolChatResult(String content, List<ToolCall> toolCalls,
                             int promptTokens, int completionTokens) {

    public ToolChatResult {
        content = content == null ? "" : content;
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public boolean wantsTools() {
        return !toolCalls.isEmpty();
    }
}
