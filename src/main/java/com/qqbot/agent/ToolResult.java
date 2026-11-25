package com.qqbot.agent;

/**
 * 工具执行结果。
 *
 * @param ok            是否成功（失败也照样回填给模型，让它决定怎么圆）
 * @param summary       回填给模型的短文本，绝不塞图片字节
 * @param replyDelivered 是否已经替模型把回复发出去了（语音这种"替代文字"的工具用）
 * @param needsFollowUp 是否需要模型拿着结果再生成一轮（检索类工具用）
 */
public record ToolResult(boolean ok, String summary, boolean replyDelivered, boolean needsFollowUp) {

    public static ToolResult ok(String summary) {
        return new ToolResult(true, summary, false, false);
    }

    public static ToolResult followUp(String summary) {
        return new ToolResult(true, summary, false, true);
    }

    public static ToolResult fail(String summary) {
        return new ToolResult(false, summary, false, false);
    }

    public static ToolResult delivered(String summary) {
        return new ToolResult(true, summary, true, false);
    }
}
