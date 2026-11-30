package com.qqbot.proactive;

import com.qqbot.bot.BotContext;
import com.qqbot.chat.ChatMessage;
import com.qqbot.memory.MessageStore;
import com.qqbot.memory.SettingStore;
import com.qqbot.plugin.PluginGateway;
import com.qqbot.plugin.PluginProperties;
import com.qqbot.plugin.model.PluginManifest;
import com.qqbot.plugin.registry.InstalledPlugin;
import com.qqbot.plugin.registry.PluginRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 主动消息的「插件媒体」通道。
 *
 * <p>任何插件只要在 manifest 里声明 {@code proactive.action}，就自动进入这条通道；
 * 宿主按 {@code proactive.cooldownHours}（默认 72h）和每人每天 1 次调用它。
 * 唱歌、塔罗牌、每日一图都是同一个入口，不需要再改宿主。
 */
@Service
public class ProactivePluginService {

    private static final Logger log = LoggerFactory.getLogger(ProactivePluginService.class);
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final PluginProperties props;
    private final PluginRegistry plugins;
    private final PluginGateway gateway;
    private final SettingStore settings;
    private final MessageStore messages;
    private final ProactiveComposer composer;

    @Value("${qqbot.proactive.plugin-media-enabled:true}")
    private boolean enabled;

    public ProactivePluginService(PluginProperties props, PluginRegistry plugins,
                                  PluginGateway gateway, SettingStore settings,
                                  MessageStore messages, ProactiveComposer composer) {
        this.props = props;
        this.plugins = plugins;
        this.gateway = gateway;
        this.settings = settings;
        this.messages = messages;
        this.composer = composer;
    }

    /**
     * 在主动消息 tick 里尝试发一次插件媒体。
     *
     * @return true = 已经交给插件处理（含 ack + 异步结果），本轮不再发普通文本
     */
    public boolean maybeSend(long qqId, ProactiveState st, LocalDateTime now) {
        if (!enabled || !props.isEnabled()) {
            return false;
        }
        if (st.suspended() || !activeWithin(st.lastUserAt(), now)) {
            return false;
        }
        ProactiveMode mode = st.modeOr(ProactiveMode.CALM);
        if (mode == ProactiveMode.DND || mode == ProactiveMode.BACKOFF) {
            return false;
        }
        String dayKey = "plugin.proactive.day:" + qqId;
        if (!dailyAllowed(dayKey, now)) {
            return false;
        }
        long botId = BotContext.get();
        if (botId <= 0) {
            return false;
        }
        for (InstalledPlugin p : plugins.activeFor(botId)) {
            try {
                if (p.manifest() == null || !p.manifest().supportsProactive()) {
                    continue;
                }
                PluginManifest.ProactiveSpec spec = p.manifest().proactive();
                long cooldownMs = Math.max(1, spec.cooldownHours() == null ? 72 : spec.cooldownHours())
                        * 3600_000L;
                String key = "plugin.proactive:" + p.pluginId() + ":" + qqId;
                long last = parseLong(settings.get(key, "0"));
                if (last > 0 && System.currentTimeMillis() - last < cooldownMs) {
                    continue;
                }
                String occasion = detectOccasion(qqId, st);
                String lead = composer.composeSongIntro(qqId, occasion);
                Map<String, String> params = new LinkedHashMap<>();
                params.put("lead", lead);
                params.put("occasion", occasion);
                if ("birthday".equals(occasion)) {
                    params.put("song_hint", "生日快乐");
                }
                boolean sent = gateway.invokeProactive(botId, qqId, p, spec.action(), params);
                if (sent) {
                    settings.set(key, String.valueOf(System.currentTimeMillis()));
                    markDaily(dayKey, now);
                    log.info("主动插件媒体已触发 qqId={} plugin={} action={}", qqId, p.pluginId(), spec.action());
                    return true;
                }
            } catch (Exception e) {
                log.warn("主动插件媒体失败 {}: {}", p.pluginId(), e.getMessage());
            }
        }
        return false;
    }

    /** 从最近用户消息里判断场合；宁可判成 random，也不要硬编故事 */
    private String detectOccasion(long qqId, ProactiveState st) {
        StringBuilder sb = new StringBuilder();
        for (ChatMessage m : messages.recent(qqId, 10)) {
            if ("user".equals(m.role()) && m.content() != null) {
                sb.append(m.content()).append(' ');
            }
        }
        String text = sb.toString();
        if (text.contains("生日")) {
            return "birthday";
        }
        for (String w : new String[]{"难过", "伤心", "不开心", "哭", "累了", "好累", "烦", "崩溃", "失落", "孤独"}) {
            if (text.contains(w)) {
                return "sad";
            }
        }
        String mood = st.mood();
        if (mood != null && (mood.contains("低") || mood.contains("难过") || mood.contains("sad"))) {
            return "sad";
        }
        return "random";
    }

    private boolean activeWithin(String lastUserAt, LocalDateTime now) {
        if (lastUserAt == null || lastUserAt.isBlank()) {
            return true;
        }
        try {
            return LocalDateTime.parse(lastUserAt, TS).isAfter(now.minusDays(7));
        } catch (Exception e) {
            return true;
        }
    }

    private boolean dailyAllowed(String key, LocalDateTime now) {
        String raw = settings.get(key, "");
        String today = now.toLocalDate().toString();
        if (!raw.startsWith(today + ":")) {
            return true;
        }
        return parseLong(raw.substring(today.length() + 1)) < 1;
    }

    private void markDaily(String key, LocalDateTime now) {
        String raw = settings.get(key, "");
        String today = now.toLocalDate().toString();
        long used = raw.startsWith(today + ":") ? parseLong(raw.substring(today.length() + 1)) : 0;
        settings.set(key, today + ":" + (used + 1));
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }
}
