package com.qqbot.plugin.service;

import com.qqbot.plugin.registry.InstalledPlugin;
import com.qqbot.plugin.registry.PluginRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 把 service 型插件的启动/停止/卸载接到受限 agent，并把 endpoint 自动写回插件记录。 */
@Component
public class PluginServiceManager {

    private static final Logger log = LoggerFactory.getLogger(PluginServiceManager.class);

    private final ServiceAgentClient agent;
    private final PluginRegistry registry;

    public PluginServiceManager(ServiceAgentClient agent, PluginRegistry registry) {
        this.agent = agent;
        this.registry = registry;
    }

    public void ensure(InstalledPlugin plugin) {
        if (plugin == null || plugin.manifest() == null || !plugin.manifest().usesService()) {
            return;
        }
        String endpoint = agent.start(plugin);
        registry.setEndpoint(plugin.pluginId(), endpoint);
    }

    public com.fasterxml.jackson.databind.JsonNode scan(InstalledPlugin plugin) {
        if (plugin == null || plugin.manifest() == null || plugin.manifest().service() == null) {
            throw new IllegalStateException("不是 service 插件");
        }
        return agent.scan(plugin.manifest().service().image());
    }

    public com.fasterxml.jackson.databind.JsonNode status(String pluginId) {
        return agent.status(pluginId);
    }

    public com.fasterxml.jackson.databind.JsonNode logs(String pluginId) {
        return agent.logs(pluginId);
    }

    public void restart(String pluginId) {
        com.fasterxml.jackson.databind.JsonNode r = agent.restart(pluginId);
        String endpoint = r.path("endpoint").asText("");
        if (!endpoint.isBlank()) {
            registry.setEndpoint(pluginId, endpoint);
        }
    }

    public void stop(String pluginId) {
        try {
            agent.stop(pluginId);
        } catch (Exception e) {
            log.warn("停止 service {} 失败: {}", pluginId, e.getMessage());
        }
    }

    public void remove(String pluginId) {
        remove(pluginId, false);
    }

    public void remove(String pluginId, boolean purgeData) {
        try {
            agent.remove(pluginId, purgeData);
        } catch (Exception e) {
            log.warn("删除 service {} 失败: {}", pluginId, e.getMessage());
        }
    }
}
