package com.qqbot.plugin.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/**
 * 插件 manifest（schemaVersion=2）。
 *
 * <p>字段规则见设计文档 §5.3；这里是<b>数据载体</b>，校验在 {@code ManifestValidator}。
 * 所有嵌套对象都允许未知字段，便于向后兼容（新字段旧宿主忽略）。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PluginManifest(
        Integer schemaVersion,
        String id,
        String name,
        String version,
        Integer apiVersion,
        String runtime,
        String description,
        Author author,
        String license,
        List<String> tags,
        String icon,
        String readme,
        Compat compat,
        Intent intent,
        List<Action> actions,
        Hosted hosted,
        LocalEndpoint local,
        Permissions permissions,
        Catalog catalog,
        PromptSpec prompt,
        Map<String, String> data,
        List<String> variables,
        MemorySpec memory,
        Quota quota,
        VoiceSpec voice,
        List<ConfigField> config,
        StorageSpec storage,
        List<ScheduleSpec> schedules,
        List<ImportSpec> imports,
        ProactiveSpec proactive,
        PrivacySpec privacy,
        String requirements,
        ServiceSpec service,
        String changelog) {

    @JsonIgnore
    public boolean usesData() {
        return "data".equals(runtime);
    }

    @JsonIgnore
    public boolean usesPrompt() {
        return "prompt".equals(runtime);
    }

    @JsonIgnore
    public boolean usesHosted() {
        return "hosted".equals(runtime);
    }

    @JsonIgnore
    public boolean usesLocal() {
        return "local".equals(runtime);
    }

    /** 托管容器：由宿主 service-agent 启动，endpoint 自动写入 */
    @JsonIgnore
    public boolean usesService() {
        return "service".equals(runtime);
    }

    /** 主动消息时是否允许宿主调用插件的 proactive action */
    @JsonIgnore
    public boolean supportsProactive() {
        return proactive != null && proactive.action() != null && !proactive.action().isBlank();
    }

    /** 发完即弃：宿主不把插件音频写进 voices/，历史里只留文字记录 */
    @JsonIgnore
    public boolean ephemeralAudio() {
        return privacy != null && Boolean.TRUE.equals(privacy.ephemeralAudio());
    }

    /** 是否产出音频：决定要不要走语音频控与 sendPrivateRecordSync */
    @JsonIgnore
    public boolean returnsAudio() {
        return actions != null && actions.stream()
                .anyMatch(a -> a.returns() != null && a.returns().contains("audio"));
    }

    @JsonIgnore
    public boolean returnsImage() {
        return actions != null && actions.stream()
                .anyMatch(a -> a.returns() != null && a.returns().contains("image"));
    }

    @JsonIgnore
    public Action action(String name) {
        if (actions == null) {
            return null;
        }
        for (Action a : actions) {
            if (a.name() != null && a.name().equals(name)) {
                return a;
            }
        }
        return null;
    }

    @JsonIgnore
    public Action primaryAction() {
        return actions == null || actions.isEmpty() ? null : actions.get(0);
    }

    @JsonIgnore
    public int perUserPerDay() {
        Integer v = quota == null ? null : quota.perUserPerDay();
        return v == null ? 5 : Math.min(50, Math.max(1, v));
    }

    @JsonIgnore
    public String memoryPolicy() {
        return memory == null || memory.policy() == null ? "none" : memory.policy();
    }

    /** 作者声明过的配置项；为空表示这个插件没有可调参数 */
    @JsonIgnore
    public List<ConfigField> configFields() {
        return config == null ? List.of() : config;
    }

    @JsonIgnore
    public ConfigField configField(String key) {
        for (ConfigField f : configFields()) {
            if (f != null && key != null && key.equals(f.key())) {
                return f;
            }
        }
        return null;
    }

    /** 声明过的出站域名（小写，含 hosted.endpoint 推导值由调用方补） */
    @JsonIgnore
    public List<String> outboundHosts() {
        if (permissions == null || permissions.network() == null
                || permissions.network().outbound() == null) {
            return List.of();
        }
        return permissions.network().outbound().stream()
                .filter(s -> s != null && !s.isBlank())
                .map(s -> s.toLowerCase().trim())
                .toList();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Author(String name, String url, String email) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Compat(String minHostVersion, String maxHostVersion) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Intent(String id, List<String> examples, Boolean exclusive) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Action(String name, String description, Map<String, Param> params,
                         List<String> returns, Integer timeoutMs) {

        public boolean hasRequiredParams() {
            return params != null && params.values().stream()
                    .anyMatch(p -> p != null && Boolean.TRUE.equals(p.required()));
        }

        public List<String> requiredParams() {
            if (params == null) {
                return List.of();
            }
            return params.entrySet().stream()
                    .filter(e -> e.getValue() != null && Boolean.TRUE.equals(e.getValue().required()))
                    .map(Map.Entry::getKey)
                    .toList();
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Param(String type, Boolean required, String description,
                        List<String> values, String pattern) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Hosted(String endpoint, String health, String auth) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LocalEndpoint(String endpointHint, String health, String invoke, String setup,
                                List<Requirement> requires) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Requirement(String name, String hint, Boolean optional) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Permissions(Network network, MemoryPerm memory, LocalPerm localService) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Network(List<String> outbound, String purpose) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MemoryPerm(Boolean write) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LocalPerm(Boolean allow, String reason) {
    }

    /** data 型的查表结构：match 参与意图匹配，entries 是真正的内容 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Catalog(String key, List<String> match, List<Entry> entries) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Entry(String value, List<String> aliases, String file, Long durationMs) {
    }

    /** prompt 型：system 是包内模板文件相对路径；模板渲染后只进 user 消息（§10.6） */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PromptSpec(String system, Integer maxTokens, Double temperature) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MemorySpec(String policy, String type, String keyTemplate,
                             String valueTemplate, Double importance) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Quota(Integer perUserPerDay, Integer globalPerHour) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VoiceSpec(String strategy) {
    }

    /** 主动媒体：宿主可在主动消息里调用这个 action；冷却单位小时 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProactiveSpec(String action, Integer cooldownHours) {
    }

    /** 隐私：ephemeralAudio=true 时插件音频不落宿主 voices/ */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PrivacySpec(Boolean ephemeralAudio) {
    }

    /** 服务型插件：镜像/端口/健康检查/资源；不自带可执行文件 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ServiceSpec(String image, Integer port, String health, String invoke,
                              java.util.Map<String, String> env, Integer memoryMB, Double cpus,
                              java.util.List<AssetSpec> assets, ImageAsset imageAsset, BundleSpec bundle) {
    }

    /** 服务资产：模型/索引等大文件，agent 启动前下载并校验 sha256 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AssetSpec(String name, String url, String sha256, Long size) {
    }

    /** 镜像 tar：本地没有 image 时，agent 下载、校验、docker load，再启动。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ImageAsset(String url, String sha256, Long size) {
    }

    /** 一个 release 包：整包内包含 manifest/checksums/models/image.tar */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BundleSpec(String url, String sha256, Long size) {
    }

    /**
     * 插件配置项定义（宿主据此在后台渲染表单，并按 {@code type} 校验取值）。
     *
     * <p>{@code type}：{@code number} / {@code switch} / {@code select} / {@code text}。
     * 值按「账号 × 插件 × key」存在 bot 库的 {@code plugin_state.config} 里，
     * 未设置时取 {@code default}。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ConfigField(String key, String label, String type,
                              @JsonProperty("default") Object defaultValue,
                              Number min, Number max, List<ConfigOption> options,
                              String description, String unit) {

        @JsonIgnore
        public String typeOrDefault() {
            return type == null || type.isBlank() ? "text" : type.toLowerCase();
        }

        @JsonIgnore
        public String effectiveDefault() {
            return defaultValue == null ? "" : String.valueOf(defaultValue);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ConfigOption(String value, String label) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record StorageSpec(Integer version, List<TableSpec> tables) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TableSpec(String name, String label, Integer retentionDays,
                            List<ColumnSpec> columns, List<IndexSpec> indexes) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ColumnSpec(String name, String type, Boolean primaryKey, Boolean autoIncrement,
                             Boolean notNull, Boolean index, Boolean unique,
                             String label, String ui,
                             @JsonProperty("default") Object defaultValue) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record IndexSpec(List<String> columns, Boolean unique) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ScheduleSpec(String id, String cron, String timezone, String target,
                               String scope, String recipientsKey, String action,
                               String contentSource, String template, String catchUp,
                               Integer graceMinutes, Boolean enabled, SaveSpec save) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SaveSpec(String table, Map<String, String> fields) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ImportSpec(String id, String label, Boolean perUser,
                             List<String> accept, Long maxBytes, String parser,
                             String prompt, Integer chunkChars, Integer maxChars,
                             List<String> targets, Boolean review) {
    }

    @JsonIgnore
    public List<TableSpec> tables() {
        return storage == null || storage.tables() == null ? List.of() : storage.tables();
    }

    @JsonIgnore
    public TableSpec table(String name) {
        for (TableSpec t : tables()) {
            if (t != null && name != null && name.equals(t.name())) {
                return t;
            }
        }
        return null;
    }

    @JsonIgnore
    public List<ScheduleSpec> schedulesOrEmpty() {
        return schedules == null ? List.of() : schedules;
    }

    @JsonIgnore
    public List<ConfigField> configFieldsOrEmpty() {
        return config == null ? List.of() : config;
    }

    @JsonIgnore
    public List<ImportSpec> importsOrEmpty() {
        return imports == null ? List.of() : imports;
    }

    @JsonIgnore
    public ImportSpec importSpec(String id) {
        for (ImportSpec s : importsOrEmpty()) {
            if (s != null && id != null && id.equals(s.id())) {
                return s;
            }
        }
        return null;
    }
}
