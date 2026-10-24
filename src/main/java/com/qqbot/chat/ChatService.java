package com.qqbot.chat;

import com.qqbot.config.BotProperties;
import com.qqbot.llm.DeepSeekClient;
import com.qqbot.llm.LlmResult;
import com.qqbot.llm.PromptBuilder;
import com.qqbot.memory.MessageStore;
import com.qqbot.memory.UsageStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 对话主流程：从 SQLite 取最近上下文 → 组 prompt → 调模型 → 落库。
 * 重启后历史仍在，不会失忆。
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final MessageStore messages;
    private final UsageStore usage;
    private final PromptBuilder promptBuilder;
    private final DeepSeekClient llm;
    private final BotProperties props;
    private final com.qqbot.llm.TimeGuard timeGuard;

    public ChatService(MessageStore messages,
                       UsageStore usage,
                       PromptBuilder promptBuilder,
                       DeepSeekClient llm,
                       BotProperties props,
                       com.qqbot.llm.TimeGuard timeGuard) {
        this.messages = messages;
        this.usage = usage;
        this.promptBuilder = promptBuilder;
        this.llm = llm;
        this.props = props;
        this.timeGuard = timeGuard;
    }

    /**
     * 生成一条回复；失败返回 null（调用方决定是否发兜底话术）。
     */
    public String reply(long userId, String userText) {
        return reply(userId, userText, null, "text");
    }

    /**
     * @param suffix 追加在回复末尾的一句话（例如被冷落后的抱怨），没有则传 null
     */
    public String reply(long userId, String userText, String suffix) {
        return reply(userId, userText, suffix, "text");
    }

    /**
     * @param userKind 用户消息类型：text / image
     */
    public String reply(long userId, String userText, String suffix, String userKind) {
        int limit = Math.max(1, props.getLlm().getHistoryRounds() * 2);
        List<ChatMessage> history;
        try {
            history = messages.recent(userId, limit);
        } catch (Exception e) {
            log.warn("读取历史失败，按空上下文处理: {}", e.getMessage());
            history = List.of();
        }

        List<Map<String, String>> prompt = promptBuilder.build(userId, history, userText);
        LlmResult result;
        try {
            result = llm.chat(prompt);
        } catch (com.qqbot.llm.BudgetExceededException e) {
            log.warn("今日预算用尽，跳过模型调用");
            String fallback = "今天聊得有点多啦，先歇会儿，明天再找你～";
            try {
                messages.add(userId, "user", userText, userKind == null ? "text" : userKind);
                messages.add(userId, "assistant", fallback, "budget");
            } catch (Exception ignored) {
                // 记录失败不影响兜底回复
            }
            return fallback;
        } catch (IllegalStateException e) {
            log.warn("跳过回复：{}", e.getMessage());
            return null;
        } catch (Exception e) {
            log.error("生成回复失败", e);
            return "我这会儿有点卡，等下再回你哈";
        }

        if (result.content() == null || result.content().isBlank()) {
            return null;
        }
        String replyText = result.content();
        if (suffix != null && !suffix.isBlank()) {
            replyText = replyText + "\n" + suffix;
        }

        // 时间感兜底：白天出现夜间用语时改写（表情标记不算正文）
        try {
            java.util.regex.Matcher markerMatcher = java.util.regex.Pattern
                    .compile("\\[\\[表情[:：][^\\]]{0,30}\\]\\]").matcher(replyText);
            String marker = markerMatcher.find() ? markerMatcher.group() : "";
            String body = markerMatcher.replaceAll("").trim();
            String fixed = timeGuard.fix(body, java.time.LocalDateTime.now());
            replyText = (fixed == null || fixed.isBlank() ? body : fixed) + marker;
        } catch (Exception e) {
            log.warn("时间感处理失败: {}", e.getMessage());
        }

        try {
            // 历史里不保留 [[表情:…]] 标记，避免模型模仿这种格式
            String stored = replyText.replaceAll("\\[\\[表情[:：][^\\]]{0,30}\\]\\]", "").trim();
            messages.add(userId, "user", userText, userKind == null ? "text" : userKind);
            messages.add(userId, "assistant", stored, "text");
            usage.add(props.getLlm().getModel(), result.promptTokens(), result.completionTokens(),
                    llm.cost(result.promptTokens(), result.completionTokens()));
        } catch (Exception e) {
            log.warn("落库失败（不影响回复）: {}", e.getMessage());
        }
        return replyText;
    }

    /** 记录一轮对话（话题拦截等不走模型时用） */
    public void recordExchange(long userId, String userText, String reply, String kind) {
        recordExchange(userId, userText, reply, kind, "text");
    }

    public void recordExchange(long userId, String userText, String reply, String kind, String userKind) {
        try {
            messages.add(userId, "user", userText, userKind == null ? "text" : userKind);
            messages.add(userId, "assistant", reply, kind);
        } catch (Exception e) {
            log.warn("记录对话失败: {}", e.getMessage());
        }
    }

    /** 只记录用户消息（静默拦截时用） */
    public void recordUserOnly(long userId, String userText) {
        recordUserOnly(userId, userText, "text");
    }

    public void recordUserOnly(long userId, String userText, String userKind) {
        try {
            messages.add(userId, "user", userText, userKind == null ? "text" : userKind);
        } catch (Exception e) {
            log.warn("记录消息失败: {}", e.getMessage());
        }
    }

    public long activeUsers() {
        return messages.countUsers();
    }
}
