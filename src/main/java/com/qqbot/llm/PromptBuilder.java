package com.qqbot.llm;

import com.qqbot.chat.ChatMessage;
import com.qqbot.config.BotProperties;
import com.qqbot.memory.Fact;
import com.qqbot.memory.FactStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 组装 prompt：人设（固定）→ 事实卡画像（固定顺序）→ 最近对话 → 当前消息。
 * 前两段尽量稳定，方便 DeepSeek 前缀缓存命中。
 */
@Component
public class PromptBuilder {

    private static final Logger log = LoggerFactory.getLogger(PromptBuilder.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final int MAX_FACTS = 60;

    private final BotProperties props;
    private final FactStore facts;

    public PromptBuilder(BotProperties props, FactStore facts) {
        this.props = props;
        this.facts = facts;
    }

    public List<Map<String, String>> build(long userId, List<ChatMessage> history, String userText) {
        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", systemPrompt(userId)));

        int maxHistory = Math.max(0, props.getLlm().getHistoryRounds() * 2);
        int from = Math.max(0, history.size() - maxHistory);
        for (ChatMessage m : history.subList(from, history.size())) {
            messages.add(Map.of("role", m.role(), "content", m.content()));
        }
        messages.add(Map.of("role", "user", "content", userText));
        return messages;
    }

    private String systemPrompt(long userId) {
        StringBuilder sb = new StringBuilder(props.getPersona().getPrompt());
        sb.append("\n当前时间：").append(LocalDateTime.now().format(TIME))
                .append("。回答要像真人发微信，不要复述时间。");
        sb.append('\n').append(profileBlock(userId));
        return sb.toString();
    }

    /** 把事实卡拼成画像，按类目分组、顺序稳定 */
    private String profileBlock(long userId) {
        List<Fact> list;
        try {
            list = facts.active(userId);
        } catch (Exception e) {
            log.warn("读取事实卡失败: {}", e.getMessage());
            return "";
        }
        if (list.isEmpty()) {
            return "关于对方：你还没有积累到明确事实，正常聊天、不要编造对方的个人信息。";
        }

        Map<String, List<String>> byCategory = new LinkedHashMap<>();
        int count = 0;
        for (Fact f : list) {
            if (count++ >= MAX_FACTS) {
                break;
            }
            byCategory.computeIfAbsent(f.category(), k -> new ArrayList<>())
                    .add(f.key() + "=" + f.value());
        }

        StringBuilder sb = new StringBuilder("关于对方，你已知的记忆（直接使用，不要逐条复述）：");
        byCategory.forEach((category, entries) ->
                sb.append('\n').append('[').append(category).append("] ")
                        .append(String.join("；", entries)));
        sb.append("\n以上是印象，不要生硬列举，也不要说「根据我的记忆」。");
        return sb.toString();
    }
}
