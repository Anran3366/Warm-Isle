package com.qqbot.plugin.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qqbot.plugin.PluginProperties;
import com.qqbot.plugin.model.PluginManifest;
import com.qqbot.plugin.registry.InstalledPlugin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 受限 service-agent 的客户端。
 *
 * <p>宿主不直接碰 docker.sock；agent 只允许白名单镜像、固定挂载/资源、无特权，
 * 并在启动后做健康检查，返回自动分配的宿主端口。
 */
@Component
public class ServiceAgentClient {

    private static final Logger log = LoggerFactory.getLogger(ServiceAgentClient.class);

    private final PluginProperties props;
    private final ObjectMapper mapper;
    private final HttpClient client = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public ServiceAgentClient(PluginProperties props, ObjectMapper mapper) {
        this.props = props;
        this.mapper = mapper;
    }

    public String start(InstalledPlugin plugin) {
        PluginManifest.ServiceSpec svc = plugin.manifest().service();
        if (svc == null || svc.image() == null || svc.image().isBlank()) {
            throw new IllegalStateException("service 声明不完整");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("pluginId", plugin.pluginId());
        body.put("image", svc.image());
        body.put("containerPort", svc.port());
        body.put("healthPath", svc.health());
        body.put("env", svc.env() == null ? Map.of() : svc.env());
        body.put("memoryMB", svc.memoryMB() == null ? 1024 : svc.memoryMB());
        body.put("cpus", svc.cpus() == null ? 1.0 : svc.cpus());
        java.util.List<java.util.Map<String, Object>> assets = new java.util.ArrayList<>();
        if (svc.assets() != null) {
            for (PluginManifest.AssetSpec a : svc.assets()) {
                java.util.Map<String, Object> item = new LinkedHashMap<>();
                item.put("name", a.name());
                item.put("url", a.url());
                item.put("sha256", a.sha256());
                item.put("size", a.size());
                assets.add(item);
            }
        }
        body.put("assets", assets);
        if (svc.bundle() != null) {
            java.util.Map<String, Object> b = new LinkedHashMap<>();
            b.put("url", svc.bundle().url());
            b.put("sha256", svc.bundle().sha256());
            b.put("size", svc.bundle().size());
            body.put("bundle", b);
        }
        if (svc.imageAsset() != null) {
            java.util.Map<String, Object> ia = new LinkedHashMap<>();
            ia.put("url", svc.imageAsset().url());
            ia.put("sha256", svc.imageAsset().sha256());
            ia.put("size", svc.imageAsset().size());
            body.put("imageAsset", ia);
        }
        JsonNode r = call("POST", "/v1/services", body);
        String endpoint = r.path("endpoint").asText("");
        if (endpoint.isBlank()) {
            throw new IllegalStateException("service-agent 未返回 endpoint");
        }
        log.info("service {} 已启动: {}", plugin.pluginId(), endpoint);
        return endpoint;
    }

    public JsonNode scan(String image) {
        return call("POST", "/v1/images/scan", Map.of("image", image), 600);
    }

    public JsonNode status(String pluginId) {
        return call("GET", "/v1/services/" + enc(pluginId), null);
    }

    public JsonNode logs(String pluginId) {
        return call("GET", "/v1/services/" + enc(pluginId) + "/logs", null);
    }

    public JsonNode restart(String pluginId) {
        return call("POST", "/v1/services/" + enc(pluginId) + "/restart", Map.of());
    }

    public void stop(String pluginId) {
        call("POST", "/v1/services/" + enc(pluginId) + "/stop", Map.of());
    }

    public void remove(String pluginId, boolean purgeData) {
        call("DELETE", "/v1/services/" + enc(pluginId) + (purgeData ? "?purge=1" : ""), null);
    }

    public void remove(String pluginId) {
        remove(pluginId, false);
    }

    private JsonNode call(String method, String path, Map<String, Object> body) {
        return call(method, path, body, props.getServiceAgent().getTimeoutSeconds());
    }

    private JsonNode call(String method, String path, Map<String, Object> body, int timeoutSeconds) {
        String base = baseUrl();
        String token = props.getServiceAgent().getToken();
        if (base.isBlank() || token == null || token.isBlank()) {
            throw new IllegalStateException("service-agent 未配置（PLUGIN_SERVICE_AGENT_URL/TOKEN）");
        }
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                    .version(HttpClient.Version.HTTP_1_1)
                    .timeout(Duration.ofSeconds(Math.max(5, timeoutSeconds)))
                    .header("X-Agent-Token", token)
                    .header("Content-Type", "application/json");
            if ("GET".equals(method)) {
                b.GET();
            } else if ("DELETE".equals(method)) {
                b.DELETE();
            } else {
                b.POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)));
            }
            HttpResponse<String> resp = client.send(b.build(), HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 400) {
                throw new IllegalStateException("service-agent " + resp.statusCode() + ": " + resp.body());
            }
            return mapper.readTree(resp.body());
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("service-agent 调用失败: " + e.getMessage(), e);
        }
    }

    private String baseUrl() {
        String url = props.getServiceAgent().getUrl();
        if (url == null) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
