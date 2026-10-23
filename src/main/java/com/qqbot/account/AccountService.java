package com.qqbot.account;

import com.qqbot.bot.OneBotClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 机器人账号管理：通过 Docker Socket 控制 NapCat 容器（登录/下线）。
 * 二维码由 NapCat 写入 cache 目录，qqbot 以只读方式读取后展示。
 */
@Service
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);
    private static final String SOCKET = "/var/run/docker.sock";
    private static final String CONTAINER = "napcat";
    private static final Path QR = Path.of("/app/napcat-cache/qrcode.png");
    private static final Path PAUSE_FLAG = Path.of("/app/data/watchdog.pause");

    private final ObjectProvider<OneBotClient> clientProvider;

    public AccountService(ObjectProvider<OneBotClient> clientProvider) {
        this.clientProvider = clientProvider;
    }

    public Map<String, Object> status() {
        Map<String, Object> body = new LinkedHashMap<>();
        OneBotClient c = clientProvider.getIfAvailable();
        boolean connected = c != null && c.isConnected();
        body.put("online", connected);
        body.put("selfId", c == null ? 0 : c.getSelfId());
        body.put("connectedAt", c == null ? null : c.getConnectedAt());
        body.put("container", containerState());
        body.put("qrcodeAvailable", qrFresh());
        body.put("qrcodeAt", qrTime());
        return body;
    }

    /** 开始登录：停掉旧实例再启动，NapCat 会生成新的二维码 */
    public Map<String, Object> startLogin() {
        clearPause();
        boolean ok = true;
        String message = "";
        try {
            docker("stop", CONTAINER);
            Thread.sleep(1500);
            docker("start", CONTAINER);
            log.info("NapCat 已重启，等待扫码");
        } catch (Exception e) {
            ok = false;
            message = String.valueOf(e.getMessage());
            log.warn("重启 NapCat 失败: {}", message);
        }
        return Map.of("ok", ok, "message", message);
    }

    /** 下线：停止容器，并暂停看门狗，避免它自动拉起 */
    public Map<String, Object> logout() {
        try {
            markPause();
            docker("stop", CONTAINER);
            log.info("NapCat 已下线（看门狗暂停）");
            return Map.of("ok", true);
        } catch (Exception e) {
            return Map.of("ok", false, "message", String.valueOf(e.getMessage()));
        }
    }

    public byte[] qrcode() throws IOException {
        if (!Files.exists(QR)) {
            return null;
        }
        return Files.readAllBytes(QR);
    }

    public boolean qrFresh() {
        try {
            if (!Files.exists(QR)) {
                return false;
            }
            FileTime t = Files.getLastModifiedTime(QR);
            return t.toInstant().isAfter(Instant.now().minusSeconds(180));
        } catch (Exception e) {
            return false;
        }
    }

    public String qrTime() {
        try {
            FileTime t = Files.getLastModifiedTime(QR);
            return LocalDateTime.ofInstant(t.toInstant(), ZoneId.systemDefault()).toString();
        } catch (Exception e) {
            return null;
        }
    }

    private String containerState() {
        try {
            String json = dockerGet("/containers/" + CONTAINER + "/json");
            int i = json.indexOf("\"Status\"");
            if (i < 0) {
                return "unknown";
            }
            int start = json.indexOf('"', i + 8) + 1;
            int end = json.indexOf('"', start);
            return start > 0 && end > start ? json.substring(start, end) : "unknown";
        } catch (Exception e) {
            return "unknown";
        }
    }

    private String dockerGet(String path) throws Exception {
        return exec("curl", "-s", "--unix-socket", SOCKET, "http://localhost" + path);
    }

    /** 通过 docker.sock 调 Engine API（不依赖 docker CLI） */
    private String docker(String action, String container) throws Exception {
        String url = "http://localhost/containers/" + container + "/" + action;
        return exec("curl", "-s", "-X", "POST", "--unix-socket", SOCKET, url);
    }

    private String exec(String... cmd) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        Process p = pb.start();
        String out = new String(p.getInputStream().readAllBytes());
        if (!p.waitFor(30, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new IllegalStateException("docker 调用超时");
        }
        if (p.exitValue() != 0) {
            throw new IllegalStateException("docker 调用失败: " + out.trim());
        }
        return out;
    }

    private void markPause() throws IOException {
        Files.createDirectories(PAUSE_FLAG.getParent());
        Files.writeString(PAUSE_FLAG, LocalDateTime.now().toString());
    }

    private void clearPause() {
        try {
            Files.deleteIfExists(PAUSE_FLAG);
        } catch (Exception ignored) {
            // 删除失败不影响登录
        }
    }
}
