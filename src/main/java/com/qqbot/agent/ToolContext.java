package com.qqbot.agent;

/** 一次工具调用的上下文：谁、在哪个账号下、刚说了什么 */
public record ToolContext(long botId, long userId, String userText, String userKind) {
}
