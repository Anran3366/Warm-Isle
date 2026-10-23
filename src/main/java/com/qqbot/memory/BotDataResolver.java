package com.qqbot.memory;

import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.HashMap;
import java.util.Map;

/**
 * 机器人账号 -> 实际使用哪个数据库。
 * 多个账号可以选择「共用同一份数据」：新账号的 data_owner 指向旧账号，
 * 读写都落到旧账号的 bots/<owner>.db。
 */
@Component
public class BotDataResolver {

    private final GlobalDb globalDb;
    private volatile Map<Long, Long> owners = Map.of();
    private volatile long loadedAt = 0;

    public BotDataResolver(GlobalDb globalDb) {
        this.globalDb = globalDb;
    }

    public long resolve(long botId) {
        ensure();
        Long owner = owners.get(botId);
        return owner == null || owner <= 0 ? botId : owner;
    }

    public boolean sharedByOthers(long botId) {
        ensure();
        return owners.containsValue(botId);
    }

    public void reload() {
        Map<Long, Long> map = new HashMap<>();
        try (Connection c = globalDb.open();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT id, data_owner FROM bot_accounts WHERE data_owner IS NOT NULL AND data_owner > 0");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                map.put(rs.getLong("id"), rs.getLong("data_owner"));
            }
        } catch (Exception ignored) {
            // 表还没建好时忽略
        }
        owners = map;
        loadedAt = System.currentTimeMillis();
    }

    private void ensure() {
        if (System.currentTimeMillis() - loadedAt < 3000) {
            return;
        }
        synchronized (this) {
            if (System.currentTimeMillis() - loadedAt >= 3000) {
                reload();
            }
        }
    }
}
