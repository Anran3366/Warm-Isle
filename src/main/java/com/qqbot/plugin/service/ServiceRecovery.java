package com.qqbot.plugin.service;

import com.qqbot.plugin.registry.InstalledPlugin;
import com.qqbot.plugin.registry.PluginRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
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
