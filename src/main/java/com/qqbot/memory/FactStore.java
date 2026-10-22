package com.qqbot.memory;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 事实卡：关于用户的长期记忆（称呼、城市、职业、偏好、日程…）。
 * 同一 (qq_id, category, key) 只保留一条 active，冲突时更新 value。
 */
@Component
public class FactStore {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** 每个用户的事实卡上限，超出后淘汰置信度最低的 */
    private static final int MAX_PER_USER = 200;

    private static final Logger log = LoggerFactory.getLogger(FactStore.class);

    private final Db db;

    public FactStore(Db db) {
        this.db = db;
    }

    public List<Fact> active(long qqId) {
        String sql = "SELECT id, qq_id, category, key, value, confidence, status, last_confirmed "
                + "FROM facts WHERE qq_id=? AND status='active' ORDER BY category, confidence DESC";
        return query(sql, qqId);
    }

    public List<Fact> pending(long qqId) {
        String sql = "SELECT id, qq_id, category, key, value, confidence, status, last_confirmed "
                + "FROM facts WHERE qq_id=? AND status='pending' ORDER BY id DESC";
        return query(sql, qqId);
    }

    public List<Fact> all(long qqId) {
        String sql = "SELECT id, qq_id, category, key, value, confidence, status, last_confirmed "
                + "FROM facts WHERE qq_id=? ORDER BY category, id DESC";
        return query(sql, qqId);
    }

    public long countActive(long qqId) {
        try (Connection c = db.open();
             PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM facts WHERE qq_id=? AND status='active'")) {
            ps.setLong(1, qqId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (Exception e) {
            return 0;
        }
    }

    /** 全部用户的有效事实总数（状态接口用） */
    public long countAllActive() {
        try (Connection c = db.open();
             PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM facts WHERE status='active'");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * 写入或更新一条事实。置信度低于阈值的落为 pending，不注入 prompt。
     *
     * @return true 表示新增，false 表示更新了已有条目
     */
    public boolean upsert(long qqId, String category, String key, String value, double confidence) {
        String now = LocalDateTime.now().format(TS);
        String status = confidence >= 0.7 ? "active" : "pending";

        Fact existing = find(qqId, category, key);
        if (existing != null) {
            // 已有的高置信活跃事实，不被低置信度结果覆盖（只刷新确认时间）
            boolean keep = "active".equals(existing.status()) && confidence + 0.15 < existing.confidence();
            if (keep) {
                try (Connection c = db.open();
                     PreparedStatement ps = c.prepareStatement("UPDATE facts SET last_confirmed=? WHERE id=?")) {
                    ps.setString(1, now);
                    ps.setLong(2, existing.id());
                    ps.executeUpdate();
                } catch (Exception e) {
                    log.warn("刷新事实时间失败: {}", e.getMessage());
                }
                return false;
            }
            String sql = "UPDATE facts SET value=?, confidence=?, status=?, last_confirmed=? WHERE id=?";
            try (Connection c = db.open(); PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, value);
                ps.setDouble(2, confidence);
                ps.setString(3, status);
                ps.setString(4, now);
                ps.setLong(5, existing.id());
                ps.executeUpdate();
            } catch (Exception e) {
                throw new IllegalStateException("更新事实失败: " + e.getMessage(), e);
            }
            return false;
        }

        String sql = "INSERT INTO facts(qq_id, category, key, value, confidence, status, first_seen, last_confirmed) "
                + "VALUES(?,?,?,?,?,?,?,?)";
        try (Connection c = db.open(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, qqId);
            ps.setString(2, category);
            ps.setString(3, key);
            ps.setString(4, value);
            ps.setDouble(5, confidence);
            ps.setString(6, status);
            ps.setString(7, now);
            ps.setString(8, now);
            ps.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException("写入事实失败: " + e.getMessage(), e);
        }
        trim(qqId);
        return true;
    }

    private Fact find(long qqId, String category, String key) {
        String sql = "SELECT id, qq_id, category, key, value, confidence, status, last_confirmed "
                + "FROM facts WHERE qq_id=? AND category=? AND key=?";
        List<Fact> list = query(sql, qqId, category, key);
        return list.isEmpty() ? null : list.get(0);
    }

    /** 超过上限时把置信度最低的标为 outdated */
    private void trim(long qqId) {
        if (countActive(qqId) <= MAX_PER_USER) {
            return;
        }
        String sql = "UPDATE facts SET status='outdated' WHERE id IN ("
                + "SELECT id FROM facts WHERE qq_id=? AND status='active' "
                + "ORDER BY confidence ASC, last_confirmed ASC LIMIT ?)";
        try (Connection c = db.open(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, qqId);
            ps.setInt(2, 10);
            ps.executeUpdate();
        } catch (Exception ignored) {
            // 淘汰失败不影响主流程
        }
    }

    private List<Fact> query(String sql, Object... args) {
        List<Fact> list = new ArrayList<>();
        try (Connection c = db.open(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new Fact(
                            rs.getLong("id"),
                            rs.getLong("qq_id"),
                            rs.getString("category"),
                            rs.getString("key"),
                            rs.getString("value"),
                            rs.getDouble("confidence"),
                            rs.getString("status"),
                            rs.getString("last_confirmed")));
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("查询事实失败: " + e.getMessage(), e);
        }
        return list;
    }
}
