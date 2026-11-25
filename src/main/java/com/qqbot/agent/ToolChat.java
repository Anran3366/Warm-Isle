package com.qqbot.agent;

import java.util.List;
import java.util.Map;

/** 抽象掉具体模型客户端，方便测试时替换成假的 */
public interface ToolChat {

    ToolChatResult chat(List<Map<String, Object>> messages,
                        List<Map<String, Object>> tools, long qqId);
}
