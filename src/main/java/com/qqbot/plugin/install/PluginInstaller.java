package com.qqbot.plugin.install;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qqbot.memory.Db;
import com.qqbot.memory.SharedDb;
import com.qqbot.plugin.PluginProperties;
import com.qqbot.plugin.manifest.ManifestParser;
import com.qqbot.plugin.model.ManifestIssue;
import com.qqbot.plugin.model.PluginManifest;
import com.qqbot.plugin.pkg.PackageVerifier;
import com.qqbot.plugin.registry.PluginRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * 插件安装 / 卸载（实例级）。
 *
 * <p>安装必须先过「结构校验 → 语义校验」两关；解压到临时目录、全部通过后再原子 rename，
 * 失败不会留下半个插件。卸载要遍历所有 bot 库，否则账号 2、3 的状态与记忆永远清不掉。
 */
@Component
public class PluginInstaller {

    private static final Logger log = LoggerFactory.getLogger(PluginInstaller.class);
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final PluginRegistry registry;
    private final PluginProperties props;
    private final SharedDb shared;
    private final Db db;
    private final ObjectMapper mapper;

    public PluginInstaller(PluginRegistry registry, PluginProperties props,
                           SharedDb shared, Db db, ObjectMapper mapper) {
        this.registry = registry;
        this.props = props;
        this.shared = shared;
        this.db = db;
        this.mapper = mapper;
    }

    public record InstallResult(boolean ok, String pluginId, String version,
                                List<ManifestIssue> issues) {
    }

    public record InspectResult(boolean ok, PluginManifest manifest, List<ManifestIssue> issues) {
    }

    /** 只检查、不落盘（安装预览：用户看到的差异必须和实际写入一致） */
    public InspectResult inspect(byte[] zip) {
        List<ManifestIssue> issues = new ArrayList<>();
        PackageVerifier.Result pkg = PackageVerifier.inspect(zip);
        issues.addAll(pkg.issues());
        if (!pkg.ok()) {
            return new InspectResult(false, null, issues);
        }
        ManifestParser.Result parsed = ManifestParser.parse(mapper, pkg.manifestJson());
        issues.addAll(parsed.issues());
        return new InspectResult(parsed.ok(), parsed.manifest(), issues);
    }

    public InstallResult install(byte[] zip, String source) {
        List<ManifestIssue> issues = new ArrayList<>();
        PackageVerifier.Result pkg = PackageVerifier.inspect(zip);
        issues.addAll(pkg.issues());
        if (!pkg.ok()) {
            return new InstallResult(false, null, null, issues);
        }
        ManifestParser.Result parsed = ManifestParser.parse(mapper, pkg.manifestJson());
        issues.addAll(parsed.issues());
        if (!parsed.ok()) {
            return new InstallResult(false, null, null, issues);
        }
        PluginManifest m = parsed.manifest();
        Path root = registry.pluginsRoot();
        Path target = root.resolve(m.id()).resolve(m.version());

        try {
            Files.createDirectories(root);
            Path tmp = root.resolve(".tmp").resolve(UUID.randomUUID().toString());
            PackageVerifier.extract(zip, tmp);
            if (!Files.isRegularFile(tmp.resolve("manifest.json"))) {
                issues.add(ManifestIssue.of("manifest.json", "MANIFEST_MISSING", "解压后找不到 manifest.json"));
                deleteQuietly(tmp);
                return new InstallResult(false, null, null, issues);
            }
            Files.createDirectories(target.getParent());
            if (Files.exists(target)) {
                Path trash = root.resolve(".trash")
                        .resolve(m.id() + "-" + m.version() + "-" + System.currentTimeMillis());
                Files.createDirectories(trash.getParent());
                Files.move(target, trash, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);
            upsertRow(m, sha256(zip), source);
            registry.reload();
            log.info("插件已安装: {} v{}（来源 {}）", m.id(), m.version(), source);
            return new InstallResult(true, m.id(), m.version(), issues);
        } catch (Exception e) {
            log.error("安装插件失败: {}", e.getMessage());
            issues.add(ManifestIssue.of("package", "INSTALL_FAILED", "安装失败: " + e.getMessage()));
            return new InstallResult(false, null, null, issues);
        }
    }

    /** 卸载：停用 → 移目录 → 删记录 → 清每个 bot 库 → 归档记忆（不物理删） */
    public void uninstall(String pluginId) {
        List<Long> botIds = registry.allBotIds();
        for (Long botId : botIds) {
            registry.setEnabled(botId, pluginId, false, null, null);
        }
        registry.reload();

        Path root = registry.pluginsRoot();
        try {
            Path dir = root.resolve(pluginId);
            if (Files.exists(dir)) {
                Path trash = root.resolve(".trash").resolve(pluginId + "-" + System.currentTimeMillis());
                Files.createDirectories(trash.getParent());
                Files.move(dir, trash);
            }
        } catch (Exception e) {
            log.warn("移动插件目录失败: {}", e.getMessage());
        }

        try (Connection c = shared.open();
             PreparedStatement ps = c.prepareStatement("DELETE FROM installed_plugins WHERE plugin_id=?")) {
            ps.setString(1, pluginId);
            ps.executeUpdate();
        } catch (Exception e) {
            log.warn("删除安装记录失败: {}", e.getMessage());
        }

        for (Long botId : botIds) {
            try (Connection c = db.open(botId)) {
                for (String sql : new String[]{
                        "DELETE FROM plugin_state WHERE plugin_id=?",
                        "DELETE FROM plugin_runs WHERE plugin_id=?",
                        "DELETE FROM plugin_proposals WHERE plugin_id=?"}) {
                    try (PreparedStatement ps = c.prepareStatement(sql)) {
                        ps.setString(1, pluginId);
                        ps.executeUpdate();
                    }
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE memories SET status='archived' WHERE source LIKE ? AND status='active'")) {
                    ps.setString(1, "plugin:" + pluginId + "%");
                    ps.executeUpdate();
                }
            } catch (Exception e) {
                log.warn("清理账号 {} 的插件数据失败: {}", botId, e.getMessage());
            }
        }
        registry.reload();
        log.info("插件已卸载: {}（影响 {} 个账号）", pluginId, botIds.size());
    }

    private void upsertRow(PluginManifest m, String sha, String source) throws Exception {
        String existingId = null;
        try (Connection c = shared.open();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT install_id FROM installed_plugins WHERE plugin_id=?")) {
            ps.setString(1, m.id());
            try (var rs = ps.executeQuery()) {
                if (rs.next()) {
                    existingId = rs.getString(1);
                }
            }
        }
        String installId = existingId == null ? UUID.randomUUID().toString() : existingId;
        String now = LocalDateTime.now().format(TS);
        String sql = "INSERT INTO installed_plugins(install_id, plugin_id, version, runtime, source, "
                + "sha256, manifest, status, installed_at, updated_at) VALUES(?,?,?,?,?,?,?,'installed',?,?) "
                + "ON CONFLICT(plugin_id) DO UPDATE SET version=excluded.version, runtime=excluded.runtime, "
                + "source=excluded.source, sha256=excluded.sha256, manifest=excluded.manifest, "
                + "status='installed', updated_at=excluded.updated_at";
        try (Connection c = shared.open(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, installId);
            ps.setString(2, m.id());
            ps.setString(3, m.version());
            ps.setString(4, m.runtime());
            ps.setString(5, source);
            ps.setString(6, sha);
            ps.setString(7, mapper.writeValueAsString(m));
            ps.setString(8, now);
            ps.setString(9, now);
            ps.executeUpdate();
        }
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (Exception e) {
            return "";
        }
    }

    private void deleteQuietly(Path dir) {
        try (var walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (Exception ignored) {
                    // 清理失败不影响主流程
                }
            });
        } catch (Exception ignored) {
            // 同上
        }
    }
}
