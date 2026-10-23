package com.qqbot.memory;

import com.qqbot.config.BotProperties;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * 全局库（与机器人账号无关）：登录会话、扫码 token、机器人账号列表。
 * 多账号改造的第一步：把「认证/账号」从业务库里拆出来，
 * 这样切换账号不影响登录，登录也不依赖某个账号的库。
 */
@Component
public class GlobalDb {

    private static final Logger log = LoggerFactory.getLogger(GlobalDb.class);

    private static final String[] SCHEMA = {
            """
            CREATE TABLE IF NOT EXISTS auth_sessions (
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              token_hash TEXT NOT NULL UNIQUE,
              created_at TEXT NOT NULL,
              expires_at TEXT NOT NULL
            )
            """,
            "CREATE INDEX IF NOT EXISTS idx_auth_expires ON auth_sessions(expires_at)",
            """
            CREATE TABLE IF NOT EXISTS login_qr (
              token TEXT PRIMARY KEY,
              status TEXT NOT NULL DEFAULT 'pending',
              created_at TEXT NOT NULL,
              expires_at TEXT NOT NULL
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS bot_accounts (
              qq_id INTEGER PRIMARY KEY,
              name TEXT,
              container TEXT NOT NULL,
              ws_port INTEGER NOT NULL,
              ui_port INTEGER NOT NULL,
              created_at TEXT NOT NULL,
              enabled INTEGER NOT NULL DEFAULT 1
            )
            """
    };

    private final Path path;
    private final String url;

    public GlobalDb(BotProperties props) {
        Path base = Path.of(props.getDb().getPath()).toAbsolutePath().getParent();
        this.path = base.resolve("global.db");
        this.url = "jdbc:sqlite:" + path;
    }

    @PostConstruct
    public void init() {
        try {
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
            try (Connection c = open(); Statement s = c.createStatement()) {
                s.execute("PRAGMA journal_mode=WAL");
                s.execute("PRAGMA synchronous=NORMAL");
                for (String ddl : SCHEMA) {
                    s.execute(ddl);
                }
            }
            log.info("全局库就绪: {}", path);
        } catch (Exception e) {
            throw new IllegalStateException("初始化全局库失败: " + e.getMessage(), e);
        }
    }

    public Connection open() throws SQLException {
        return DriverManager.getConnection(url);
    }

    public Path getPath() {
        return path;
    }
}
