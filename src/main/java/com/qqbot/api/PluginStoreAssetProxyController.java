package com.qqbot.api;

import com.qqbot.plugin.PluginProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** 后台模型资产的上传/分片代理；浏览器只访问宿主，不直连商店内网。 */
@RestController
@RequestMapping("/api/store/admin/assets/proxy")
public class PluginStoreAssetProxyController {

    private final PluginProperties props;
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public PluginStoreAssetProxyController(PluginProperties props) {
        this.props = props;
    }

    @RequestMapping("/**")
    public ResponseEntity<byte[]> proxy(HttpServletRequest request) throws Exception {
        String uri = request.getRequestURI();
        int idx = uri.indexOf("/proxy");
        String rest = idx >= 0 ? uri.substring(idx + "/proxy".length()) : "";
        if (rest.isEmpty()) {
            rest = "/";
        }
        String query = request.getQueryString();
        String base = props.getStore().getAdminUrl();
        if (base == null || base.isBlank()) {
            base = props.getStore().getUrl();
        }
        String target = base.replaceAll("/+$", "") + "/api/v1/admin/assets" + rest
                + (query == null ? "" : "?" + query);
        byte[] body = request.getInputStream().readAllBytes();
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(target))
                .version(HttpClient.Version.HTTP_1_1)
                .timeout(Duration.ofSeconds(180));
        String token = props.getStore().getAdminToken();
        if (token != null && !token.isBlank()) {
            b.header("X-Admin-Token", token);
        }
        String ct = request.getContentType();
        if (ct != null && !ct.isBlank()) {
            b.header("Content-Type", ct);
        }
        String method = request.getMethod().toUpperCase();
        if ("GET".equals(method) || "HEAD".equals(method)) {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            b.method(method, HttpRequest.BodyPublishers.ofByteArray(body));
        }
        HttpResponse<byte[]> resp = http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
        String respCt = resp.headers().firstValue("Content-Type").orElse("application/json; charset=utf-8");
        return ResponseEntity.status(resp.statusCode())
                .header(HttpHeaders.CONTENT_TYPE, respCt)
                .body(resp.body());
    }
}
