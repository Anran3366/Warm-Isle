package com.qqbot.chat;

import com.qqbot.llm.DeepSeekClient;
import com.qqbot.llm.PromptBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 对话主流程：取短期记忆 → 组 prompt → 调模型 → 写回记忆。
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final ShortTermMemory memory;
    private final PromptBuilder promptBuilder;
    private final DeepSeekClient llm;

    public ChatService(ShortTermMemory memory, PromptBuilder promptBuilder, DeepSeekClient llm) {
        this.memory = memory;
        this.promptBuilder = promptBuilder;
        this.llm = llm;
    }

    /**
     * 生成一条回复；失败返回 null（由调用方决定是否发兜底话术）。
     */
    public String reply(long userId, String userText) {
        List<ChatMessage> history = memory.history(userId);
        List<Map<String, String>> messages = promptBuilder.build(history, userText);

        String answer;
        try {
            answer = llm.chat(messages);
        } catch (IllegalStateException e) {
            log.warn("跳过回复：{}", e.getMessage());
            return null;
        } catch (Exception e) {
            log.error("生成回复失败", e);
            return "我这会儿有点卡，等下再回你哈";
        }

        if (answer == null || answer.isBlank()) {
            return null;
        }
        memory.add(userId, "user", userText);
        memory.add(userId, "assistant", answer);
        return answer;
    }

    public int activeUsers() {
        return memory.users();
    }
}
