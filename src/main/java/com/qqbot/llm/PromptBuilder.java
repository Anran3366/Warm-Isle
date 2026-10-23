package com.qqbot.llm;

import com.qqbot.chat.ChatMessage;
import com.qqbot.config.BotProperties;
import com.qqbot.memory.Fact;
import com.qqbot.memory.FactStore;
import com.qqbot.memory.Persona;
import com.qqbot.memory.PersonaStore;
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
 * 组装 prompt：人设（数据库 active 人设，缺失时回退 .env）→ 事实卡画像 → 最近对话 → 当前消息。
 * 同时记录最近一次实际使用的各段内容，供 /api/prompt/preview 展示。
 */
@Component
public class PromptBuilder {

    private static final Logger log = LoggerFactory.getLogger(PromptBuilder.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final int MAX_FACTS = 60;

    private final BotProperties props;
    private final FactStore facts;
    private final PersonaStore personas;

    private volatile LastPrompt last;

    public record LastPrompt(String persona, String factsBlock, String history,
                             String user, int totalTokens) {
    }

    private final com.qqbot.knowledge.KnowledgeStyleService styles;
    private final com.qqbot.knowledge.KnowledgeRetrievalService retrieval;
    private final com.qqbot.chat.MoodService moods;

    public PromptBuilder(BotProperties props, FactStore facts, PersonaStore personas,
                         com.qqbot.knowledge.KnowledgeStyleService styles,
                         com.qqbot.knowledge.KnowledgeRetrievalService retrieval,
                         com.qqbot.chat.MoodService moods) {
        this.props = props;
        this.facts = facts;
        this.personas = personas;
        this.styles = styles;
        this.retrieval = retrieval;
        this.moods = moods;
    }

    public List<Map<String, String>> build(long userId, List<ChatMessage> history, String userText) {
        String personaText = personaText();
        String factsBlock = profileBlock(userId);
        String styleBlock = styleBlock();
        String moodLine = moodLine(userId);
        String adaptive = adaptiveHint(userText);
        String system = personaText
                + (styleBlock.isEmpty() ? "" : "\n\n" + styleBlock)
                + "\n\n" + SPEAKING_RULES
                + (moodLine.isEmpty() ? "" : "\n" + moodLine)
                + (adaptive.isEmpty() ? "" : "\n" + adaptive)
                + (factsBlock.isEmpty() ? "" : "\n\n" + factsBlock)
                + "\n当前时间：" + LocalDateTime.now().format(TIME) + "，不要复述时间。";

        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", system));

        int maxHistory = Math.max(0, props.getLlm().getHistoryRounds() * 2);
        int from = Math.max(0, history.size() - maxHistory);
        StringBuilder historyText = new StringBuilder();
        StringBuilder mediaNotes = new StringBuilder();
        for (ChatMessage m : history.subList(from, history.size())) {
            if (isMediaMarker(m)) {
                continue;
            }
            historyText.append("user".equals(m.role()) ? "对方：" : "我：")
                    .append(m.content()).append('\n');
        }
        for (ChatMessage m : history.subList(from, history.size())) {
            if (isMediaMarker(m)) {
                if (mediaNotes.length() > 0) {
                    mediaNotes.append('、');
                }
                mediaNotes.append(m.content().length() > 24 ? m.content().substring(0, 24) : m.content());
                continue;
            }
            messages.add(Map.of("role", m.role(), "content", m.content()));
        }
        // 表情包/语音的记录只作为「我发过什么」的提示，不能当成可以照抄的回复
        if (mediaNotes.length() > 0) {
            messages.add(Map.of("role", "system",
                    "content", "系统记录：你最近发过这些内容（原样已隐藏，不要复述、不要输出括号标记）：" + mediaNotes));
        }
        String knowledge = retrieval.contextFor(userText);
        if (!knowledge.isBlank()) {
            messages.add(Map.of("role", "system", "content", knowledge));
        }
        messages.add(Map.of("role", "user", "content", userText));

        last = new LastPrompt(personaText, factsBlock, historyText.toString().trim(), userText,
                (system.length() + historyText.length() + userText.length()) / 4);
        return messages;
    }

    /** 最近一次实际使用的 prompt 分段；还没有对话时给空结构 */
    public LastPrompt preview() {
        return last != null ? last : new LastPrompt("", "", "", "", 0);
    }

    /** 表情包/语音这类「系统代发」的记录，不能直接进对话历史（模型会照抄） */
    private boolean isMediaMarker(ChatMessage m) {
        if (!"assistant".equals(m.role()) || m.content() == null) {
            return false;
        }
        String c = m.content().trim();
        return c.startsWith("（表情包") || c.startsWith("（语音");
    }

    private static final String SPEAKING_RULES = """
            说话方式（重要）：
            - 像发微信，短句为主，一次最多两句；超过 50 字就停一下，等对方回。
            - 不用书面语、不用列表、不用“首先其次”，不说“建议”“希望对你有所帮助”“作为AI”。
            - 少用句号，多用逗号、省略号、语气词（嗯、啊、呀、嘛、吧）。
            - 对方说得少你就更少；对方说得多可以多聊两句。
            - 不确定就直说“不太确定”，别编。
            - 历史里的“（语音）”“（表情包：…）”是系统替你发的，你不用输出这种标记，也不要模仿。
'            - 任何情况下都不要以（表情包）（语音）这类括号标记开头回复，直接说人话。
            - 想配一张表情时，在回复最后加上 [[表情:一句简短意图]]，例如 [[表情:想抱抱]]；最多一次，拿不准就不加。'
            """;

    /** 当前心情（无情绪状态时为空） */
    private String moodLine(long userId) {
        try {
            return moods.describe(userId);
        } catch (Exception e) {
            return "";
        }
    }

    /** 按对方消息长短给出回复长度提示 */
    private String adaptiveHint(String userText) {
        if (!props.getReply().isAdaptive() || userText == null) {
            return "";
        }
        int n = userText.length();
        if (n <= 6) {
            return "对方这句很短，你最多回一句，越短越好。";
        }
        if (n <= 30) {
            return "正常聊，一两句就行。";
        }
        return "对方说了挺多，你可以多聊两句，但别超过三句。";
    }

    /** 从知识库轮换出来的说话风格样本 */
    private String styleBlock() {
        try {
            String sample = styles.current();
            if (sample == null || sample.isBlank()) {
                return "";
            }
            return "参考下面的说话方式（只学语气、节奏和用词，绝对不要照抄内容，也不要提到这些句子）：\n"
                    + sample;
        } catch (Exception e) {
            return "";
        }
    }

    private String personaText() {
        try {
            Persona active = personas.active();
            if (active != null && active.content() != null && !active.content().isBlank()) {
                return active.content();
            }
        } catch (Exception e) {
            log.warn("读取 active 人设失败，回退配置: {}", e.getMessage());
        }
        return props.getPersona().getPrompt();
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
