package com.qqbot.plugin;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 插件配置（前缀 {@code qqbot.plugin}）。
 *
 * <p><b>默认关闭</b>：不配置时插件链路整条空转，行为与改造前逐字节一致（设计文档 §1.3）。
 * staging 实例通过环境变量显式打开。
 */
@Component
@ConfigurationProperties(prefix = "qqbot.plugin")
public class PluginProperties {

    private boolean enabled = false;
    private String dir = "./data/plugins";
    private String hostVersion = "1.0.0";
    private int maxSyncMs = 20_000;
    private Store store = new Store();
    private Limits limits = new Limits();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getDir() {
        return dir;
    }

    public void setDir(String dir) {
        this.dir = dir;
    }

    public String getHostVersion() {
        return hostVersion;
    }

    public void setHostVersion(String hostVersion) {
        this.hostVersion = hostVersion;
    }

    /** 同步调用硬上限（N3）：超过此时长的 action 由 PluginTaskRunner 转异步 */
    public int getMaxSyncMs() {
        return maxSyncMs;
    }

    public void setMaxSyncMs(int maxSyncMs) {
        this.maxSyncMs = maxSyncMs;
    }

    public Store getStore() {
        return store;
    }

    public void setStore(Store store) {
        this.store = store;
    }

    public Limits getLimits() {
        return limits;
    }

    public void setLimits(Limits limits) {
        this.limits = limits;
    }

    public static class Store {
        private String url = "";
        private int connectTimeoutMs = 3000;
        private int readTimeoutMs = 10_000;
        private int indexTtlSeconds = 900;

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public int getConnectTimeoutMs() {
            return connectTimeoutMs;
        }

        public void setConnectTimeoutMs(int connectTimeoutMs) {
            this.connectTimeoutMs = connectTimeoutMs;
        }

        public int getReadTimeoutMs() {
            return readTimeoutMs;
        }

        public void setReadTimeoutMs(int readTimeoutMs) {
            this.readTimeoutMs = readTimeoutMs;
        }

        public int getIndexTtlSeconds() {
            return indexTtlSeconds;
        }

        public void setIndexTtlSeconds(int indexTtlSeconds) {
            this.indexTtlSeconds = indexTtlSeconds;
        }
    }

    public static class Limits {
        private int perUserPerDay = 10;
        private int globalPerHour = 60;
        private int circuitFailures = 5;
        private int circuitOpenSeconds = 300;

        public int getPerUserPerDay() {
            return perUserPerDay;
        }

        public void setPerUserPerDay(int perUserPerDay) {
            this.perUserPerDay = perUserPerDay;
        }

        public int getGlobalPerHour() {
            return globalPerHour;
        }

        public void setGlobalPerHour(int globalPerHour) {
            this.globalPerHour = globalPerHour;
        }

        public int getCircuitFailures() {
            return circuitFailures;
        }

        public void setCircuitFailures(int circuitFailures) {
            this.circuitFailures = circuitFailures;
        }

        public int getCircuitOpenSeconds() {
            return circuitOpenSeconds;
        }

        public void setCircuitOpenSeconds(int circuitOpenSeconds) {
            this.circuitOpenSeconds = circuitOpenSeconds;
        }
    }
}
