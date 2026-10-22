package com.qqbot.voice;

import com.qqbot.bot.OneBotClient;
import com.qqbot.config.BotProperties;
import com.qqbot.memory.MessageStore;
import com.qqbot.memory.SettingStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 聊天里偶尔用语音回：你明确要语音时一定发；夜间按可配置概率发；其余发文字。
 * 频控：两次语音至少 4 小时，每天最多 3 条。
 */
@Service
public class ChatVoiceReplier {

    private static final Logger log = LoggerFactory.getLogger(ChatVoiceReplier.class);
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String[] ASK_WORDS = {"语音", "声音", "说句话", "念一下", "读一下", "发条语音"};

    private final VoiceService voice;
    private final SettingStore settings;
    private final MessageStore messages;
    private final BotProperties props;

    public ChatVoiceReplier(VoiceService voice, SettingStore settings, MessageStore messages,
                            BotProperties props) {
        this.voice = voice;
        this.settings = settings;
        this.messages = messages;
        this.props = props;
    }

    /**
     * @return true 表示已经用语音发出（调用方就不要再发文字）
     */
    public boolean maybeSend(long userId, String userText, String reply, OneBotClient client) {
        try {
            if (client == null || !client.isConnected() || !voice.configured()) {
                return false;
            }
            if (!Boolean.parseBoolean(settings.get("voice.chatEnabled", "true"))) {
                return false;
            }
            boolean asked = asked(userText);
            if (!asked && !rollChance()) {
                return false;
            }
            if (!asked && !withinLimits()) {
                return false;
            }

            String text = reply;
            if (text.length() > 120) {
                text = text.substring(0, 120);
            }
            byte[] wav = voice.synthesize(text);
            client.sendPrivateRecord(userId, wav);
            markUsed();
            messages.markLastAsVoice(userId);
            log.info("聊天中发送语音 userId={} 字数={} 主动要求={}", userId, text.length(), asked);
            return true;
        } catch (Exception e) {
            log.warn("聊天语音发送失败，回退文字: {}", e.getMessage());
            return false;
        }
    }

    private boolean asked(String userText) {
        if (userText == null) {
            return false;
        }
        for (String w : ASK_WORDS) {
            if (userText.contains(w)) {
                return true;
            }
        }
        return false;
    }

    /** 夜间按配置概率用语音（0 表示从不主动用语音） */
    private boolean rollChance() {
        int hour = LocalDateTime.now().getHour();
        if (hour < props.getVoice().getNightFromHour()) {
            return false;
        }
        double probability = props.getVoice().getChatProbability();
        if (probability <= 0) {
            return false;
        }
        return ThreadLocalRandom.current().nextDouble() < probability;
    }

    private boolean withinLimits() {
        if (dailyCount() >= 3) {
            return false;
        }
        String last = settings.get("voice.lastChatAt", null);
        if (last == null || last.isBlank()) {
            return true;
        }
        try {
            LocalDateTime t = LocalDateTime.parse(last, TS);
            return Duration.between(t, LocalDateTime.now()).toHours() >= 4;
        } catch (Exception e) {
            return true;
        }
    }

    private int dailyCount() {
        String date = settings.get("voice.countDate", "");
        if (!LocalDate.now().toString().equals(date)) {
            return 0;
        }
        try {
            return Integer.parseInt(settings.get("voice.count", "0"));
        } catch (Exception e) {
            return 0;
        }
    }

    private void markUsed() {
        settings.set("voice.lastChatAt", LocalDateTime.now().format(TS));
        String today = LocalDate.now().toString();
        int count = settings.get("voice.countDate", "").equals(today) ? dailyCount() + 1 : 1;
        settings.set("voice.countDate", today);
        settings.set("voice.count", String.valueOf(count));
    }
}
