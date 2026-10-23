package com.qqbot.emoji;

import com.qqbot.bot.OneBotClient;
import com.qqbot.memory.Emoji;
import com.qqbot.memory.MessageStore;
import com.qqbot.memory.SettingStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 聊天里偶尔补一张表情：每 N 条回复最多一张，且只发标签匹配的。
 */
@Service
public class ChatEmojiReplier {

    private static final Logger log = LoggerFactory.getLogger(ChatEmojiReplier.class);
    private static final int MIN_REPLIES_BETWEEN = 8;

    private final EmojiPicker picker;
    private final EmojiService emojiService;
    private final SettingStore settings;
    private final MessageStore messages;

    public ChatEmojiReplier(EmojiPicker picker, EmojiService emojiService,
                            SettingStore settings, MessageStore messages) {
        this.picker = picker;
        this.emojiService = emojiService;
        this.settings = settings;
        this.messages = messages;
    }

    /** 回复文字发出后调用；条件不满足就什么也不做 */
    public void maybeSend(long userId, String userText, OneBotClient client) {
        try {
            if (client == null || !client.isConnected()) {
                return;
            }
            if (!Boolean.parseBoolean(settings.get("emoji.chatEnabled", "true"))) {
                return;
            }
            int since = parseInt(settings.get("emoji.sinceLast", "0")) + 1;
            if (since < MIN_REPLIES_BETWEEN) {
                settings.set("emoji.sinceLast", String.valueOf(since));
                return;
            }
            Emoji emoji = picker.pick(userText);
            if (emoji == null) {
                settings.set("emoji.sinceLast", String.valueOf(since));
                return;
            }
            byte[] bytes = emojiService.read(emoji);
            client.sendPrivateImage(userId, bytes);
            messages.add(userId, "assistant", "（表情包：" + safe(emoji.emoTags()) + "）", "emoji");
            settings.set("emoji.sinceLast", "0");
            log.info("发出表情 id={} 给 {}", emoji.id(), userId);
        } catch (Exception e) {
            log.warn("发表情失败: {}", e.getMessage());
        }
    }

    private String safe(String s) {
        return s == null || s.isBlank() ? "表情" : s;
    }

    private int parseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return 0;
        }
    }
}
