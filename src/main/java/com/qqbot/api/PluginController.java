package com.qqbot.api;

import com.qqbot.memory.Db;
import com.qqbot.plugin.PluginProperties;
import com.qqbot.plugin.install.PluginInstaller;
import com.qqbot.plugin.registry.InstalledPlugin;
import com.qqbot.plugin.registry.PluginRegistry;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 插件后台：本地 zip 安装、启停、卸载、运行记录（商店 Tab 在 M2 接） */
@RestController
@RequestMapping("/api/plugins")
public class PluginController {

    private final PluginRegistry registry;
    private final PluginInstaller installer;
    private final PluginProperties props;
    private final com.qqbot.plugin.registry.CapabilityPrompt capabilityPrompt;
    private final Db db;

    public PluginController(PluginRegistry registry, PluginInstaller installer,
                            PluginProperties props,
                            com.qqbot.plugin.registry.CapabilityPrompt capabilityPrompt, Db db) {
        this.registry = registry;
        this.installer = installer;
        this.props = props;
        this.capabilityPrompt = capabilityPrompt;
        this.db = db;
    }

    @GetMapping
    public Map<String, Object> list() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("pluginEnabled", props.isEnabled());
        List<Long> botIds = props.isEnabled() ? registry.allBotIds() : List.of();
        out.put("bots", botIds);
        List<Map<String, Object>> items = new ArrayList<>();
        for (InstalledPlugin p : registry.installed()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.pluginId());
            m.put("name", p.manifest() == null ? p.pluginId() : p.manifest().name());
            m.put("version", p.version());
            m.put("runtime", p.runtime());
            m.put("source", p.source());
            m.put("status", p.status());
            m.put("description", p.manifest() == null ? "" : p.manifest().description());
            m.put("endpoint", p.endpoint());
            List<Long> enabledFor = new ArrayList<>();
            for (Long botId : botIds) {
                if (registry.enabled(botId, p.pluginId())) {
                    enabledFor.add(botId);
                }
            }
            m.put("enabledFor", enabledFor);
            if (p.manifest() != null && p.manifest().intent() != null) {
                m.put("intent", p.manifest().intent().id());
            }
            items.add(m);
        }
        out.put("installed", items);
        return out;
    }

    @PostMapping(value = "/inspect", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> inspect(@RequestParam("file") MultipartFile file) throws Exception {
        PluginInstaller.InspectResult r = installer.inspect(file.getBytes());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", r.ok());
        out.put("issues", r.issues());
        if (r.manifest() != null) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.manifest().id());
            m.put("name", r.manifest().name());
            m.put("version", r.manifest().version());
            m.put("runtime", r.manifest().runtime());
            m.put("description", r.manifest().description());
            m.put("intent", r.manifest().intent() == null ? null : r.manifest().intent().id());
            m.put("outbound", r.manifest().outboundHosts());
            m.put("memoryWrite", r.manifest().memoryPolicy());
            m.put("returnsAudio", r.manifest().returnsAudio());
            out.put("manifest", m);
        }
        return out;
    }

    @PostMapping(value = "/install", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> install(@RequestParam("file") MultipartFile file) throws Exception {
        if (!props.isEnabled()) {
            return Map.of("ok", false, "message", "插件功能未启用（qqbot.plugin.enabled=false）");
        }
        PluginInstaller.InstallResult r = installer.install(file.getBytes(), "upload");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", r.ok());
        out.put("pluginId", r.pluginId());
        out.put("version", r.version());
        out.put("issues", r.issues());
        return out;
    }

    @PostMapping("/{id}/enable")
    public Map<String, Object> enable(@PathVariable String id, @RequestParam long botId) {
        registry.setEnabled(botId, id, true, null, manifestHash(id));
        capabilityPrompt.markEnabled(botId);
        return Map.of("ok", true);
    }

    @PostMapping("/{id}/disable")
    public Map<String, Object> disable(@PathVariable String id, @RequestParam long botId) {
        registry.setEnabled(botId, id, false, null, null);
        return Map.of("ok", true);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> uninstall(@PathVariable String id) {
        installer.uninstall(id);
        return Map.of("ok", true);
    }

    @PostMapping("/{id}/endpoint")
    public Map<String, Object> endpoint(@PathVariable String id, @RequestBody Map<String, String> body) {
        String url = body.getOrDefault("url", "").trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return Map.of("ok", false, "message", "地址需以 http:// 或 https:// 开头");
        }
        registry.setEndpoint(id, url);
        return Map.of("ok", true);
    }

    /**
     * 插件详情：把包内 manifest 原样吐给前端，由后台渲染成「这个插件要什么、连哪里、能做什么」。
     * 只读，不改任何状态。
     */
    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable String id) {
        InstalledPlugin p = registry.find(id);
        if (p == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND, "插件未安装: " + id);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", p.pluginId());
        out.put("installId", p.installId());
        out.put("version", p.version());
        out.put("runtime", p.runtime());
        out.put("source", p.source());
        out.put("sha256", p.sha256());
        out.put("status", p.status());
        out.put("endpoint", p.endpoint());
        out.put("dir", p.dir() == null ? null : p.dir().toString());
        out.put("manifest", p.manifest());
        // 每个账号是否启用（后台按账号开关，详情里要能看出「给谁开了」）
        Map<String, Boolean> enabled = new LinkedHashMap<>();
        if (props.isEnabled()) {
            for (Long botId : registry.allBotIds()) {
                enabled.put(String.valueOf(botId), registry.enabled(botId, id));
            }
        }
        out.put("enabledFor", enabled);
        return out;
    }

    @GetMapping("/runs")
    public List<Map<String, Object>> runs(@RequestParam(defaultValue = "50") int limit) {
        List<Map<String, Object>> out = new ArrayList<>();
        String sql = "SELECT plugin_id, plugin_version, status, error_code, latency_ms, created_at "
                + "FROM plugin_runs ORDER BY id DESC LIMIT ?";
        for (Long botId : registry.allBotIds()) {
            try (Connection c = db.open(botId); PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, Math.min(200, Math.max(1, limit)));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("botId", botId);
                        m.put("pluginId", rs.getString(1));
                        m.put("version", rs.getString(2));
                        m.put("status", rs.getString(3));
                        m.put("errorCode", rs.getString(4));
                        m.put("latencyMs", rs.getInt(5));
                        m.put("createdAt", rs.getString(6));
                        out.add(m);
                    }
                }
            } catch (Exception ignored) {
                // 某个账号库还没有 plugin_runs 就跳过
            }
        }
        return out;
    }

    private String manifestHash(String id) {
        InstalledPlugin p = registry.find(id);
        return p == null ? null : p.sha256();
    }
}
