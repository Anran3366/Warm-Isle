package com.qqbot.agent.plugins;

import com.qqbot.agent.Tool;
import com.qqbot.agent.ToolContext;
import com.qqbot.agent.ToolProvider;
import com.qqbot.agent.ToolResult;
import com.qqbot.plugin.PluginGateway;
import com.qqbot.plugin.PluginProperties;
import com.qqbot.plugin.model.PluginManifest;
import com.qqbot.plugin.permission.PermissionCatalog;
import com.qqbot.plugin.registry.InstalledPlugin;
import com.qqbot.plugin.registry.PluginRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 把已启用插件的 actions 变成工具：装插件 → 下一次对话模型就能看见。
 *
 * <p>工具名：plugin_&lt;插件id&gt;_&lt;action&gt;，参数照 manifest 的 params 生成 JSON Schema。</p>
 */
@Component
public class PluginToolProvider implements ToolProvider {

    private static final Logger log = LoggerFactory.getLogger(PluginToolProvider.class);

    private final PluginRegistry registry;
    private final PluginGateway gateway;
    private final PluginProperties props;
    private final java.util.Set<Long> logged = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public PluginToolProvider(PluginRegistry registry, PluginGateway gateway, PluginProperties props) {
        this.registry = registry;
        this.gateway = gateway;
        this.props = props;
    }

    @Override
    public List<Tool> tools(long botId) {
        if (!props.isEnabled()) {
            return List.of();
        }
        List<Tool> out = new ArrayList<>();
        try {
            for (InstalledPlugin p : registry.activeFor(botId)) {
                PluginManifest m = p.manifest();
                if (m == null || m.actions() == null || m.actions().isEmpty()) {
                    continue;
                }
                if (props.isPrivacyMode() && PermissionCatalog.blockedInPrivacyMode(m)) {
                    continue;
                }
                for (PluginManifest.Action a : m.actions()) {
                    if (a == null || a.name() == null || a.name().isBlank()) {
                        continue;
                    }
                    out.add(new ActionTool(p, a, registry, gateway));
                }
            }
        } catch (Exception e) {
            log.warn("生成插件工具失败 bot={}: {}", botId, e.getMessage());
        }
        if (!out.isEmpty() && logged.add(botId)) {
            log.info("插件工具 bot={}: {}", botId, out.stream().map(Tool::name).toList());
        }
        return out;
    }

    static String toolName(String pluginId, String action) {
        String raw = "plugin_" + pluginId + "_" + action;
        String s = raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        return s.length() > 64 ? s.substring(0, 64) : s;
    }

    static Map<String, Object> schema(PluginManifest.Action action) {
        Map<String, Object> props = new LinkedHashMap<>();
        List<String> required = new ArrayList<>();
        if (action.params() != null) {
            for (Map.Entry<String, PluginManifest.Param> e : action.params().entrySet()) {
                PluginManifest.Param p = e.getValue();
                if (p == null) {
                    continue;
                }
                Map<String, Object> spec = new LinkedHashMap<>();
                spec.put("type", switch (p.type() == null ? "" : p.type().toLowerCase(Locale.ROOT)) {
                    case "number", "integer", "int", "float" -> "number";
                    case "boolean", "bool", "switch" -> "boolean";
                    default -> "string";
                });
                if (p.description() != null && !p.description().isBlank()) {
                    spec.put("description", p.description());
                }
                if (p.values() != null && !p.values().isEmpty()) {
                    spec.put("enum", p.values());
                }
                props.put(e.getKey(), spec);
                if (Boolean.TRUE.equals(p.required())) {
                    required.add(e.getKey());
                }
            }
        }
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", props);
        if (!required.isEmpty()) {
            schema.put("required", required);
        }
        return schema;
    }

    /** 一个插件 action 包装成工具 */
    private static final class ActionTool implements Tool {

        private final InstalledPlugin plugin;
        private final PluginManifest.Action action;
        private final PluginRegistry registry;
        private final PluginGateway gateway;
        private final String name;
        private final String description;
        private final Map<String, Object> schema;

        private ActionTool(InstalledPlugin plugin, PluginManifest.Action action,
                           PluginRegistry registry, PluginGateway gateway) {
            this.plugin = plugin;
            this.action = action;
            this.registry = registry;
            this.gateway = gateway;
            this.name = toolName(plugin.pluginId(), action.name());
            String desc = action.description();
            if (desc == null || desc.isBlank()) {
                desc = plugin.manifest().description();
            }
            String title = plugin.manifest().name() == null ? plugin.pluginId() : plugin.manifest().name();
            String full = title + "：" + (desc == null ? action.name() : desc);
            this.description = full.length() > 300 ? full.substring(0, 300) : full;
            this.schema = schema(action);
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public String description() {
            return description;
        }

        @Override
        public Map<String, Object> parameters() {
            return schema;
        }

        @Override
        public ToolResult invoke(Map<String, Object> args, ToolContext ctx) {
            if (!registry.enabled(ctx.botId(), plugin.pluginId())) {
                return ToolResult.fail("这个插件现在没有启用");
            }
            Map<String, String> params = new LinkedHashMap<>();
            if (args != null) {
                args.forEach((k, v) -> {
                    if (v != null) {
                        params.put(k, String.valueOf(v));
                    }
                });
            }
            PluginGateway.ToolInvoke r = gateway.invokeTool(ctx.botId(), ctx.userId(), plugin,
                    action.name(), params);
            if (!r.ok()) {
                return ToolResult.fail(r.summary());
            }
            if (r.text() != null && !r.text().isBlank()) {
                String text = r.text().length() > 1200 ? r.text().substring(0, 1200) : r.text();
                return new ToolResult(true, r.summary() + "\n" + text, false, true);
            }
            if (r.delivered()) {
                return ToolResult.delivered(r.summary());
            }
            return ToolResult.ok(r.summary());
        }
    }
}
