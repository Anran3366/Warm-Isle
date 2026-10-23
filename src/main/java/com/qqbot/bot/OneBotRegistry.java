package com.qqbot.bot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qqbot.config.BotProperties;
import com.qqbot.memory.GlobalDb;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 管理多个机器人账号的 OneBot 连接。
 * 启动时读取 bot_accounts；表为空则用 NAPCAT_WS_URL 播种默认账号，保持单账号行为不变。
 */
@Component
public class OneBotRegistry {

    private static final Logger log = LoggerFactory.getLogger(OneBotRegistry.class);
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final GlobalDb globalDb;
    private final BotProperties props;
    private final org.springframework.beans.factory.ObjectProvider<MessageDispatcher> dispatcherProvider;
    private final ObjectMapper mapper;
    private final Map<Long, OneBotClient> clients = new ConcurrentHashMap<>();

    public OneBotRegistry(GlobalDb globalDb, BotProperties props,
                          org.springframework.beans.factory.ObjectProvider<MessageDispatcher> dispatcherProvider,
                          ObjectMapper mapper) {
        this.globalDb = globalDb;
        this.props = props;
        this.dispatcherProvider = dispatcherProvider;
        this.mapper = mapper;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void startAll() {
        try {
            List<long[]> accounts = loadAccounts();
            if (accounts.isEmpty()) {
                seedDefault();
                accounts = loadAccounts();
            }
            for (long[] a : accounts) {
                long qq = a[0];
                String ws = isDefault(qq) ? props.getNapcat().getWsUrl()
                        : "ws://napcat-" + qq + ":3001";
                start(qq, ws);
            }
            log.info("已启动 {} 个机器人连接", clients.size());
        } catch (Exception e) {
            log.error("启动机器人连接失败", e);
        }
    }

    private boolean isDefault(long qq) {
        return qq == props.getBot().getDefaultId();
    }

    private List<long[]> loadAccounts() throws Exception {
        List<long[]> list = new ArrayList<>();
        try (Connection c = globalDb.open();
             PreparedStatement ps = c.prepareStatement("SELECT qq_id FROM bot_accounts WHERE enabled=1");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(new long[]{rs.getLong(1)});
            }
        }
        return list;
    }

    /** 首次启动：把现有单账号配置登记为默认账号 */
    private void seedDefault() throws Exception {
        long qq = props.getBot().getDefaultId();
        try (Connection c = globalDb.open();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT OR IGNORE INTO bot_accounts(qq_id, name, container, ws_port, ui_port, created_at, enabled)"
                             + " VALUES(?,?,?,?,?,?,1)")) {
            ps.setLong(1, qq);
            ps.setString(2, "默认账号");
            ps.setString(3, "napcat");
            ps.setInt(4, 3001);
            ps.setInt(5, 6099);
            ps.setString(6, LocalDateTime.now().format(TS));
            ps.executeUpdate();
        }
        log.info("已登记默认机器人账号: {}", qq);
    }

    public void start(long botId, String wsUrl) {
        clients.computeIfAbsent(botId, id -> {
            OneBotClient client = new OneBotClient(id, wsUrl,
                    props.getNapcat().getAccessToken(), dispatcherProvider.getObject(), mapper);
            client.start();
            log.info("启动机器人连接 qq={} ws={}", id, wsUrl);
            return client;
        });
    }

    public void stop(long botId) {
        OneBotClient c = clients.remove(botId);
        if (c != null) {
            c.shutdown();
            log.info("已停止机器人连接 qq={}", botId);
        }
    }

    public OneBotClient get(long botId) {
        return clients.get(botId);
    }

    /** 未指定账号时用默认账号（兼容旧的单账号调用） */
    public OneBotClient defaultClient() {
        OneBotClient c = clients.get(props.getBot().getDefaultId());
        if (c != null) {
            return c;
        }
        return clients.values().stream().findFirst().orElse(null);
    }

    public Collection<OneBotClient> all() {
        return clients.values();
    }

    public List<Map<String, Object>> statusAll() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (OneBotClient c : clients.values()) {
            list.add(c.status());
        }
        return list;
    }
}
