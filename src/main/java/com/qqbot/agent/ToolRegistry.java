package com.qqbot.agent;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 当前可用的工具清单；以后插件工具也注册到这里 */
@Component
public class ToolRegistry {

    private final Map<String, Tool> tools = new LinkedHashMap<>();

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ToolRegistry.class);

    public ToolRegistry(List<Tool> beans) {
        for (Tool t : beans) {
            tools.put(t.name(), t);
        }
        log.info("已注册 {} 个工具: {}", tools.size(), tools.keySet());
    }

    /** 下发给模型的 tools 数组 */
    public List<Map<String, Object>> specs() {
        return tools.values().stream().map(t -> Map.<String, Object>of(
                "type", "function",
                "function", Map.of(
                        "name", t.name(),
                        "description", t.description(),
                        "parameters", t.parameters()))).toList();
    }

    public Tool find(String name) {
        return tools.get(name);
    }

    public int size() {
        return tools.size();
    }
}
