package com.qqbot.memory;

import com.qqbot.config.BotProperties;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

/** 人设存储：同一时刻只有一个 active */
@Component
public class PersonaStore {

    private final Db db;
    private final BotProperties props;

    public PersonaStore(Db db, BotProperties props) {
        this.db = db;
        this.props = props;
    }

    /** 首次启动时把配置里的人设落库并激活 */
    @PostConstruct
    public void seed() {
        try {
            if (!isEmpty()) {
                return;
            }
            long id = create(props.getPersona().getName(), props.getPersona().getPrompt());
            activate(id);
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(PersonaStore.class)
                    .warn("初始化默认人设失败: {}", e.getMessage());
        }
    }

    public List<Persona> list() {
        List<Persona> list = new ArrayList<>();
        try (Connection c = db.open();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT id, name, content, active FROM personas ORDER BY id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(new Persona(rs.getLong("id"), rs.getString("name"),
                        rs.getString("content"), rs.getInt("active") == 1));
            }
        } catch (Exception ignored) {
            // 返回空列表
        }
        return list;
    }

    public Persona active() {
        try (Connection c = db.open();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT id, name, content, active FROM personas WHERE active=1 ORDER BY id DESC LIMIT 1");
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                return new Persona(rs.getLong("id"), rs.getString("name"),
                        rs.getString("content"), true);
            }
        } catch (Exception ignored) {
            // 无 active 人设
        }
        return null;
    }

    public Persona byId(long id) {
        try (Connection c = db.open();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT id, name, content, active FROM personas WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new Persona(rs.getLong("id"), rs.getString("name"),
                            rs.getString("content"), rs.getInt("active") == 1);
                }
            }
        } catch (Exception ignored) {
            // 不存在
        }
        return null;
    }

    public long create(String name, String content) {
        String sql = "INSERT INTO personas(name, content, active) VALUES(?,?,0)";
        try (Connection c = db.open()) {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, name);
                ps.setString(2, content);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT last_insert_rowid()");
                 ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (Exception e) {
            throw new IllegalStateException("创建人设失败: " + e.getMessage(), e);
        }
    }

    public void update(long id, String name, String content) {
        try (Connection c = db.open();
             PreparedStatement ps = c.prepareStatement("UPDATE personas SET name=?, content=? WHERE id=?")) {
            ps.setString(1, name);
            ps.setString(2, content);
            ps.setLong(3, id);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("更新人设失败: " + e.getMessage(), e);
        }
    }

    public void delete(long id) {
        try (Connection c = db.open();
             PreparedStatement ps = c.prepareStatement("DELETE FROM personas WHERE id=?")) {
            ps.setLong(1, id);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("删除人设失败: " + e.getMessage(), e);
        }
    }

    public void activate(long id) {
        try (Connection c = db.open()) {
            try (PreparedStatement ps = c.prepareStatement("UPDATE personas SET active=0 WHERE active=1")) {
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement("UPDATE personas SET active=1 WHERE id=?")) {
                ps.setLong(1, id);
                ps.executeUpdate();
            }
        } catch (Exception e) {
            throw new IllegalStateException("切换人设失败: " + e.getMessage(), e);
        }
    }

    public boolean isEmpty() {
        return list().isEmpty();
    }
}
