package com.qqbot.agent;

import java.util.Map;

/**
 * 模型可以调用的一项能力。
 *
 * <p>名字只用小写字母/数字/下划线；description 写"什么时候该用"，parameters 是 JSON Schema。
 * 新增能力只需要实现它并声明成 Bean，不用改提示词。</p>
 */
public interface Tool {

    String name();

    String description();

    /** JSON Schema：{"type":"object","properties":{...},"required":[...]} */
    Map<String, Object> parameters();

    ToolResult invoke(Map<String, Object> args, ToolContext ctx) throws Exception;
}
