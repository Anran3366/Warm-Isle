package com.qqbot.bot;

import com.fasterxml.jackson.databind.JsonNode;
import com.qqbot.chat.ChatService;
import com.qqbot.config.BotProperties;
import com.qqbot.proactive.ProactiveService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 事件分发：只处理私聊文本消息，过滤自己发的、重复的、白名单外的消息。
 * 回复在单线程里串行执行，保证同一时间只处理一条，避免上下文错乱。
 */
@Component
public class MessageDispatcher {

    private static final Logger log = LoggerFactory.getLogger(MessageDispatcher.class);

    private final ChatService chatService;
    private final ObjectProvider<OneBotClient> clientProvider;
    private final ProactiveService proactive;
    private final BotProperties props;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "bot-reply");
        t.setDaemon(true);
        return t;
    });

    /** 已处理的消息 id → 处理时间，用于去重 */
    private final Map<Long, Long> seen = new ConcurrentHashMap<>();

    private final AtomicLong todayCount = new AtomicLong();
    private volatile LocalDate countDate = LocalDate.now();

    public MessageDispatcher(ChatService chatService,
                             ObjectProvider<OneBotClient> clientProvider,
                             ProactiveService proactive,
                             BotProperties props) {
        this.chatService = chatService;
        this.clientProvider = clientProvider;
        this.proactive = proactive;
        this.props = props;
    }

    public void onEvent(JsonNode event) {
        if (!"message".equals(event.path("post_type").asText())) {
            return;
        }
        if (!"private".equals(event.path("message_type").asText())) {
            return;
        }

        long selfId = event.path("self_id").asLong(0);
        long userId = event.path("user_id").asLong(0);
        if (userId <= 0 || userId == selfId) {
            return;
        }

        long messageId = event.path("message_id").asLong(0);
        if (messageId > 0 && seen.putIfAbsent(messageId, System.currentTimeMillis()) != null) {
            return;
        }
        if (seen.size() > 1000) {
            seen.clear();
        }

        if (!allowed(userId)) {
            log.info("忽略非白名单用户: {}", userId);
            return;
        }

        String text = extractText(event);
        if (text.isBlank()) {
            return;
        }

        bumpCounter();
        worker.submit(() -> {
            try {
                String suffix = proactive.onUserMessage(userId);
                proactive.maybeCreateFollowup(userId, text);
                String reply = chatService.reply(userId, text, suffix);
                if (reply != null && !reply.isBlank()) {
                    OneBotClient client = clientProvider.getIfAvailable();
                    if (client != null) {
                        client.sendPrivate(userId, reply);
                    }
                }
            } catch (Exception e) {
                log.error("处理消息失败 user={}", userId, e);
            }
        });
    }

    private boolean allowed(long userId) {
        var whitelist = props.getWhitelist();
        return whitelist == null || whitelist.isEmpty() || whitelist.contains(userId);
    }

    /** 从 OneBot 消息段数组里取纯文本；图片等非文本段用占位符表示 */
    private String extractText(JsonNode event) {
        JsonNode message = event.path("message");
        StringBuilder sb = new StringBuilder();
        if (message.isArray()) {
            for (JsonNode seg : message) {
                String type = seg.path("type").asText();
                if ("text".equals(type)) {
                    sb.append(seg.path("data").path("text").asText(""));
                } else if ("image".equals(type)) {
                    sb.append("[图片]");
                } else if ("face".equals(type)) {
                    sb.append("[表情]");
                }
            }
        } else if (message.isTextual()) {
            sb.append(message.asText());
        }
        return sb.toString().trim();
    }

    private void bumpCounter() {
        LocalDate today = LocalDate.now();
        if (!today.equals(countDate)) {
            countDate = today;
            todayCount.set(0);
        }
        todayCount.incrementAndGet();
    }

    public long getTodayCount() {
        return todayCount.get();
    }

    @PreDestroy
    public void shutdown() {
        worker.shutdownNow();
    }
}
