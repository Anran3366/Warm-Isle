package com.qqbot.agent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 当前可用的工具清单：内置 Bean + 运行时 Provider（插件）。
 *
 * <p>specs 每次请求按账号生成，插件启用/禁用后下一次对话就生效。
 * 工具太多会让模型挑不准，最多下发 {@value #MAX_TOOLS} 个。</p>
 */
@Component
public class ToolRegistry {

    private static final Logger log = LoggerFactory.getLogger(ToolRegistry.class);
    private static final int MAX_TOOLS = 24;

    private final Map<String, Tool> builtins = new LinkedHashMap<>();
    private final List<ToolProvider> providers;

    @org.springframework.beans.factory.annotation.Autowired
    public ToolRegistry(List<Tool> beans, List<ToolProvider> providers) {
        for (Tool t : beans) {
            builtins.put(t.name(), t);
        }
        this.providers = providers == null ? List.of() : providers;
        log.info("已注册 {} 个内置工具: {}", builtins.size(), builtins.keySet());
    }

    /** 测试/旧装配兼容 */
    public ToolRegistry(List<Tool> beans) {
        this(beans, List.of());
    }

    /** 下发给模型的 tools 数组 */
    public List<Map<String, Object>> specs(long botId) {
        Map<String, Tool> all = new LinkedHashMap<>(builtins);
        for (ToolProvider p : providers) {
            try {
                for (Tool t : p.tools(botId)) {
                    all.putIfAbsent(t.name(), t);
                }
            } catch (Exception e) {
                log.warn("加载工具失败 bot={}: {}", botId, e.getMessage());
            }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Tool t : all.values()) {
            if (out.size() >= MAX_TOOLS) {
                break;
            }
            out.add(Map.of("type", "function", "function", Map.of(
                    "name", t.name(),
                    "description", t.description(),
                    "parameters", t.parameters())));
        }
        return out;
    }

    public List<Map<String, Object>> specs() {
        return specs(0);
    }

    public Tool find(String name, long botId) {
        Tool t = builtins.get(name);
        if (t != null) {
            return t;
        }
        for (ToolProvider p : providers) {
            try {
                for (Tool x : p.tools(botId)) {
                    if (x.name().equals(name)) {
                        return x;
                    }
                }
            } catch (Exception ignored) {
                // 某个 provider 挂了不影响别的
            }
        }
        return null;
    }

    public int size() {
        return builtins.size();
    }
}
