package com.qqbot.api;

import com.qqbot.plugin.registry.InstalledPlugin;
import com.qqbot.plugin.registry.PluginRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

/**
 * 给 service 插件的服务页/上传接口做宿主侧代理。
 *
 * <p>service 端只绑在 172.17.0.1 的随机端口，远程后台打不开；这里用已登录的
 * 宿主会话转发，并把 HTML 里的绝对 /v1/* 改写成 /api/plugins/{id}/service/v1/*。
 * 不把服务端口暴露公网。
 */
@RestController
@RequestMapping("/api/plugins")
public class PluginServiceProxyController {

    private final PluginRegistry registry;
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public PluginServiceProxyController(PluginRegistry registry) {
        this.registry = registry;
    }

    @RequestMapping("/{id}/service/**")
    public ResponseEntity<byte[]> proxy(@PathVariable String id, HttpServletRequest request) throws Exception {
        InstalledPlugin p = registry.find(id);
        if (p == null || p.manifest() == null || !p.manifest().usesService()) {
            return json(HttpStatus.NOT_FOUND, "{\"ok\":false,\"message\":\"不是 service 插件\"}");
        }
        String endpoint = p.endpoint();
        if (endpoint == null || endpoint.isBlank()) {
            return json(HttpStatus.SERVICE_UNAVAILABLE, "{\"ok\":false,\"message\":\"服务还没启动\"}");
        }
        String uri = request.getRequestURI();
        int idx = uri.indexOf("/service");
        String path = idx >= 0 ? uri.substring(idx + "/service".length()) : "/";
        if (path.isEmpty()) {
            path = "/";
        }
        String query = request.getQueryString();
        String target = endpoint.replaceAll("/+$", "") + path + (query == null ? "" : "?" + query);

        byte[] body = request.getInputStream().readAllBytes();
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(target))
                .version(HttpClient.Version.HTTP_1_1)
                .timeout(Duration.ofSeconds(120));
        String ct = request.getContentType();
        if (ct != null && !ct.isBlank()) {
            b.header("Content-Type", ct);
        }
        String accept = request.getHeader("Accept");
        if (accept != null && !accept.isBlank()) {
            b.header("Accept", accept);
        }
        String method = request.getMethod().toUpperCase(Locale.ROOT);
        if ("GET".equals(method) || "HEAD".equals(method)) {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            b.method(method, HttpRequest.BodyPublishers.ofByteArray(body));
        }

        HttpResponse<byte[]> resp = http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
        String respCt = resp.headers().firstValue("Content-Type").orElse("application/octet-stream");
        byte[] out = resp.body();
        if (respCt.startsWith(MediaType.TEXT_HTML_VALUE)) {
            String html = new String(out, StandardCharsets.UTF_8);
            String prefix = "/api/plugins/" + id + "/service";
            html = html.replace("=\"/", "=\"" + prefix + "/")
                    .replace("='/", "'" + prefix + "/")
                    .replace("fetch('/", "fetch('" + prefix + "/");
            out = html.getBytes(StandardCharsets.UTF_8);
        }
        ResponseEntity.BodyBuilder rb = ResponseEntity.status(resp.statusCode())
                .header(HttpHeaders.CONTENT_TYPE, respCt);
        String loc = resp.headers().firstValue("Location").orElse(null);
        if (loc != null && loc.startsWith("/")) {
            rb.header(HttpHeaders.LOCATION, "/api/plugins/" + id + "/service" + loc);
        }
        return rb.body(out);
    }

    private ResponseEntity<byte[]> json(HttpStatus status, String body) {
        return ResponseEntity.status(status)
                .header(HttpHeaders.CONTENT_TYPE, "application/json; charset=utf-8")
                .body(body.getBytes(StandardCharsets.UTF_8));
    }
}
