package com.qqbot.agent;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ToolRegistryTest {

    static Tool tool(String name) {
        return new Tool() {
            public String name() { return name; }
            public String description() { return name; }
            public Map<String, Object> parameters() { return Map.of("type", "object"); }
            public ToolResult invoke(Map<String, Object> args, ToolContext ctx) { return ToolResult.ok("ok"); }
        };
    }

    @Test
    void specsIncludeProviderTools() {
        ToolProvider provider = botId -> List.of(tool("plugin_demo_sing"));
        ToolRegistry registry = new ToolRegistry(List.of(tool("draw_picture")), List.of(provider));

        List<Map<String, Object>> specs = registry.specs(1L);
        assertEquals(2, specs.size());
        assertNotNull(registry.find("plugin_demo_sing", 1L));
        assertNull(registry.find("plugin_demo_sing", 1L) == null ? null : null);
    }

    @Test
    void providerFailureDoesNotBreakOtherTools() {
        ToolProvider broken = botId -> { throw new IllegalStateException("boom"); };
        ToolRegistry registry = new ToolRegistry(List.of(tool("draw_picture")), List.of(broken));

        assertEquals(1, registry.specs(1L).size());
        assertNotNull(registry.find("draw_picture", 1L));
    }

    @Test
    void capsToolCount() {
        List<Tool> many = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            many.add(tool("t" + i));
        }
        ToolRegistry registry = new ToolRegistry(many);
        assertEquals(24, registry.specs(1L).size());
    }
}
