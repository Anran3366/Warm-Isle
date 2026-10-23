package com.qqbot.memory;

import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 表情包素材库 */
@Component
public class EmojiStore {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final SharedDb db;

    public EmojiStore(SharedDb db) {
        this.db = db;
    }

    public record Page(List<Emoji> items, long total) {
    }

    public Page page(String q, Boolean enabled, int offset, int limit) {
        List<Object> args = new ArrayList<>();
        String where = where(q, enabled, args);
        List<Emoji> items = new ArrayList<>();
        String sql = "SELECT id, path, emo_tags, scene_tags, description, enabled, created_at FROM emoji WHERE " + where
                + " ORDER BY id DESC LIMIT ? OFFSET ?";
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(limit);
        pageArgs.add(offset);
        try (Connection c = db.open(); PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, pageArgs);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(map(rs));
                }
            }
        } catch (Exception ignored) {
            // 返回空页
        }
        return new Page(items, count(q, enabled));
    }

    public long count(String q, Boolean enabled) {
        List<Object> args = new ArrayList<>();
        String where = where(q, enabled, args);
        try (Connection c = db.open();
             PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM emoji WHERE " + where)) {
            bind(ps, args);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (Exception e) {
            return 0;
        }
    }

    public long insert(String path, String emoTags, String sceneTags, String description, boolean enabled) {
        String sql = "INSERT INTO emoji(path, emo_tags, scene_tags, description, enabled, created_at) VALUES(?,?,?,?,?,?)";
        try (Connection c = db.open()) {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, path);
                ps.setString(2, emoTags);
                ps.setString(3, sceneTags);
                ps.setString(4, description);
                ps.setInt(5, enabled ? 1 : 0);
                ps.setString(6, LocalDateTime.now().format(TS));
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT last_insert_rowid()");
                 ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (Exception e) {
            throw new IllegalStateException("保存表情失败: " + e.getMessage(), e);
        }
    }

    public Emoji byId(long id) {
        try (Connection c = db.open();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT id, path, emo_tags, scene_tags, description, enabled, created_at FROM emoji WHERE id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    public void update(long id, String emoTags, String sceneTags, String description, Boolean enabled) {
        StringBuilder sql = new StringBuilder("UPDATE emoji SET ");
        List<Object> args = new ArrayList<>();
        if (emoTags != null) {
            sql.append("emo_tags=?, ");
            args.add(emoTags);
        }
        if (sceneTags != null) {
            sql.append("scene_tags=?, ");
            args.add(sceneTags);
        }
        if (description != null) {
            sql.append("description=?, ");
            args.add(description);
        }
        if (enabled != null) {
            sql.append("enabled=?, ");
            args.add(enabled ? 1 : 0);
        }
        if (args.isEmpty()) {
            return;
        }
        sql.setLength(sql.length() - 2);
        sql.append(" WHERE id=?");
        args.add(id);
        try (Connection c = db.open(); PreparedStatement ps = c.prepareStatement(sql.toString())) {
            bind(ps, args);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("更新表情失败: " + e.getMessage(), e);
        }
    }

    public void delete(long id) {
        try (Connection c = db.open();
             PreparedStatement ps = c.prepareStatement("DELETE FROM emoji WHERE id=?")) {
            ps.setLong(1, id);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("删除表情失败: " + e.getMessage(), e);
        }
    }

    /** 各标签数量，供前端筛选器展示 */
    public Map<String, Integer> tagStats() {
        Map<String, Integer> stats = new LinkedHashMap<>();
        try (Connection c = db.open();
             PreparedStatement ps = c.prepareStatement("SELECT emo_tags FROM emoji WHERE emo_tags IS NOT NULL");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                for (String tag : rs.getString(1).split("[,，\\s]+")) {
                    if (!tag.isBlank()) {
                        stats.merge(tag, 1, Integer::sum);
                    }
                }
            }
        } catch (Exception ignored) {
            // 返回空统计
        }
        return stats;
    }

    private String where(String q, Boolean enabled, List<Object> args) {
        StringBuilder sb = new StringBuilder("1=1");
        if (q != null && !q.isBlank()) {
            sb.append(" AND (emo_tags LIKE ? OR scene_tags LIKE ? OR path LIKE ?)");
            args.add("%" + q + "%");
            args.add("%" + q + "%");
            args.add("%" + q + "%");
        }
        if (enabled != null) {
            sb.append(" AND enabled=?");
            args.add(enabled ? 1 : 0);
        }
        return sb.toString();
    }

    private Emoji map(ResultSet rs) throws java.sql.SQLException {
        return new Emoji(rs.getLong("id"), rs.getString("path"), rs.getString("emo_tags"),
                rs.getString("scene_tags"), rs.getString("description"),
                rs.getInt("enabled") == 1, rs.getString("created_at"));
    }

    private void bind(PreparedStatement ps, List<Object> args) throws java.sql.SQLException {
        for (int i = 0; i < args.size(); i++) {
            ps.setObject(i + 1, args.get(i));
        }
    }
}
