package com.qqbot.plugin.service;

import com.qqbot.plugin.registry.InstalledPlugin;
import com.qqbot.plugin.registry.PluginRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** qqbot 重启后，把「仍被启用」的 service 插件重新 ensure 一遍。 */
@Component
public class ServiceRecovery {

    private static final Logger log = LoggerFactory.getLogger(ServiceRecovery.class);

    private final PluginRegistry registry;
    private final PluginServiceManager manager;

    public ServiceRecovery(PluginRegistry registry, PluginServiceManager manager) {
        this.registry = registry;
        this.manager = manager;
    }

    /** Docker 重启/外部 recreate 可能改变宿主端口；每分钟把 endpoint 校正回 DB。 */
    @Scheduled(fixedDelay = 60_000L, initialDelay = 30_000L)
    public void syncEndpoints() {
        for (InstalledPlugin p : registry.installed()) {
            if (p.manifest() == null || !p.manifest().usesService()) continue;
            boolean enabled = registry.allBotIds().stream().anyMatch(b -> registry.enabled(b, p.pluginId()));
            if (!enabled) continue;
            try {
                String endpoint = manager.status(p.pluginId()).path("endpoint").asText("");
                if (!endpoint.isBlank() && !endpoint.equals(p.endpoint())) {
                    registry.setEndpoint(p.pluginId(), endpoint);
                    log.info("service endpoint 校正 {}: {}", p.pluginId(), endpoint);
                }
            } catch (Exception ignored) {
                // 容器暂时不在时下一轮再试
            }
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recover() {
        Thread t = new Thread(() -> {
            for (InstalledPlugin p : registry.installed()) {
                if (p.manifest() == null || !p.manifest().usesService()) {
                    continue;
                }
                boolean enabled = registry.allBotIds().stream()
                        .anyMatch(b -> registry.enabled(b, p.pluginId()));
                if (!enabled) {
                    continue;
                }
                try {
                    manager.ensure(p);
                    log.info("service 恢复成功: {}", p.pluginId());
                } catch (Exception e) {
                    log.warn("service 恢复失败 {}: {}", p.pluginId(), e.getMessage());
                }
            }
        }, "service-recovery");
        t.setDaemon(true);
        t.start();
    }
}
