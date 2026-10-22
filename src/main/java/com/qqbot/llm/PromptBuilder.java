package com.qqbot.llm;

import com.qqbot.chat.ChatMessage;
import com.qqbot.config.BotProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 组装 prompt：人设（固定）→ 最近对话 → 当前消息。
 * 顺序固定，方便后续接入 DeepSeek 前缀缓存。
 */
@Component
public class PromptBuilder {

    private final BotProperties props;

    public PromptBuilder(BotProperties props) {
        this.props = props;
    }

    public List<Map<String, String>> build(List<ChatMessage> history, String userText) {
        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", systemPrompt()));

        int maxHistory = Math.max(0, props.getLlm().getHistoryRounds() * 2);
        int from = Math.max(0, history.size() - maxHistory);
        for (ChatMessage m : history.subList(from, history.size())) {
            messages.add(Map.of("role", m.role(), "content", m.content()));
        }
        messages.add(Map.of("role", "user", "content", userText));
        return messages;
    }

    private String systemPrompt() {
        return props.getPersona().getPrompt()
                + "\n当前时间：" + java.time.LocalDateTime.now().format(
                java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                + "。回答要像真人发微信，不要复述时间。";
    }
}
