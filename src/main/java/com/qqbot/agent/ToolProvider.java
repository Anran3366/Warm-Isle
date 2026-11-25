package com.qqbot.agent;

import java.util.List;

/** 运行时提供工具（插件等）：每次请求按账号刷新，不用重启 */
public interface ToolProvider {

    List<Tool> tools(long botId);
}
