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
 * 组装 prompt：人设（数据库 active 人设，缺失时回退 .env）→ 检索到的记忆 → 最近对话 → 当前消息。
 *
 * <p>记忆 v2 起不再把全部事实卡塞进 prompt，而是按当前这句话检索 top 8~12 条
 * （见 {@link com.qqbot.memory.MemoryRecall}）；memories 为空时才回退旧的事实卡。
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
    private final com.qqbot.memory.MemoryRecall memoryRecall;

    private volatile LastPrompt last;

    /** factsBlock 是回退用的旧事实卡；正常聊天时为空，memories 才是实际注入的内容 */
    public record LastPrompt(String persona, String factsBlock, String memories, String history,
                             String user, int totalTokens) {
    }

    private final com.qqbot.knowledge.KnowledgeStyleService styles;
    private final com.qqbot.knowledge.KnowledgeRetrievalService retrieval;
    private final com.qqbot.chat.MoodService moods;
    private final com.qqbot.chat.FamiliarityService familiarity;
    private final com.qqbot.chat.LifeEventService lifeEvents;

    public PromptBuilder(BotProperties props, FactStore facts, PersonaStore personas,
                         com.qqbot.chat.FamiliarityService familiarity,
                         com.qqbot.chat.LifeEventService lifeEvents,
                         com.qqbot.knowledge.KnowledgeStyleService styles,
                         com.qqbot.knowledge.KnowledgeRetrievalService retrieval,
                         com.qqbot.chat.MoodService moods,
                         com.qqbot.memory.MemoryRecall memoryRecall) {
        this.props = props;
        this.facts = facts;
        this.personas = personas;
        this.memoryRecall = memoryRecall;
        this.styles = styles;
        this.retrieval = retrieval;
        this.moods = moods;
        this.familiarity = familiarity;
        this.lifeEvents = lifeEvents;
    }

    public List<Map<String, String>> build(long userId, List<ChatMessage> history, String userText) {
        return build(userId, history, userText, -1);
    }

    /**
     * @param gapMinutes 距上一条消息的分钟数；<0 表示未知（首次对话）
     */
    public List<Map<String, String>> build(long userId, List<ChatMessage> history, String userText,
                                           long gapMinutes) {
        String personaText = personaText();
        // 记忆 v2：按这句话检索，而不是把全部事实塞进去
        String memoryBlock = memoryBlock(userId, userText);
        String factsBlock = memoryBlock.isEmpty() ? profileBlock(userId) : "";
        String styleBlock = styleBlock();
        String moodLine = moodLine(userId);
        String familiarityLine = "";
        try {
            familiarityLine = familiarity.hint(userId);
        } catch (Exception ignored) {
            // 熟悉度失败忽略
        }
        String lifeLine = "";
        try {
            if (java.util.concurrent.ThreadLocalRandom.current().nextDouble() < 0.35) {
                String event = lifeEvents.peekToday();
                if (event != null && !event.isBlank()) {
                    lifeLine = "你今天的小事：" + event + "（合适就自然提一句，不硬塞）";
                }
            }
        } catch (Exception ignored) {
            // 生活小事失败忽略
        }
        String adaptive = adaptiveHint(userText);
        String timeHint = timeGapHint(gapMinutes);
        String system = personaText
                + (styleBlock.isEmpty() ? "" : "\n\n" + styleBlock)
                + "\n\n" + SPEAKING_RULES
                + (moodLine.isEmpty() ? "" : "\n" + moodLine)
                + (familiarityLine.isEmpty() ? "" : "\n" + familiarityLine)
                + (lifeLine.isEmpty() ? "" : "\n" + lifeLine)
                + (adaptive.isEmpty() ? "" : "\n" + adaptive)
                + (timeHint.isEmpty() ? "" : "\n" + timeHint)
                + (memoryBlock.isEmpty()
                        ? (factsBlock.isEmpty() ? "" : "\n\n" + factsBlock)
                        : "\n\n" + memoryBlock)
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

        last = new LastPrompt(personaText, factsBlock, memoryBlock, historyText.toString().trim(), userText,
                (system.length() + historyText.length() + userText.length()) / 4);
        return messages;
    }

    /** 最近一次实际使用的 prompt 分段；还没有对话时给空结构 */
    public LastPrompt preview() {
        return last != null ? last : new LastPrompt("", "", "", "", "", 0);
    }

    /** 表情包/语音这类「系统代发」的记录，不能直接进对话历史（模型会照抄） */
    static boolean isMediaMarker(ChatMessage m) {
        if (!"assistant".equals(m.role()) || m.content() == null) {
            return false;
        }
        String c = m.content().trim();
        // v2 会存「（我发了一张表情包：…）」，这类也不能作为对话历史喂回去，
        // 否则模型会照着这个格式写，最后把括号当台词发给用户
        return c.startsWith("（表情包") || c.startsWith("（我发了一张表情包")
                || c.startsWith("（语音") || c.startsWith("（表情包缺失）");
    }

    private static final String SPEAKING_RULES = """
            说话方式（重要）：
            '- 像发微信，短句为主；可以分 1-4 句发（最多 5 句），但每句都要短。
            - 每句话要说完，不要留半句；不要用“就是…”“那个…”这种没下文的开头。
            - 超过 60 字就停一下，等对方回。'
            - 不用书面语、不用列表、不用“首先其次”，不说“建议”“希望对你有所帮助”“作为AI”。
            - 少用句号，多用逗号、省略号、语气词（嗯、啊、呀、嘛、吧）。
            - 对方说得少你就更少；对方说得多可以多聊两句。
            - 不确定就直说“不太确定”，别编。
            - 历史里的“（语音）”“（我发了一张表情包：…）”是系统记录你发过的东西，不要模仿这种括号格式，也不要把它当成台词。
            - 想配一张表情时，在回复最后加上 [[表情:一句简短意图]]，例如 [[表情:想抱抱]]；最多一次，拿不准就不加。

            不顶撞（重要）：
            - 对方不高兴、质疑你、说你冷淡时，先接住情绪，不要辩解、不要用“不是啦”“我哪有”“明明是你”开头。
            - 被说「阴阳 / 敷衍 / 学我」时不要反问「谁……了」「我哪有」，先认一句（「行吧，是我嘴欠」）再往下聊。
            - 可以说“好吧，是我没顾上你”，然后再解释一句，最多一句。
            - 允许有小情绪、可以撒娇、可以哼一声，但最后要落回哄对方，不要赢过对方。

            主动推进（重要）：
            - 对方说“换个话题”“你主动点”“你想聊什么”时，不要反问“那你想聊啥”，直接说一件具体的事（今天遇到的、正在做的、想到的），或者给两个具体选项让对方挑。
            - 一次只推进一个话题，别连着抛问题。

            你有这些能力，该用就用（重要）：
            - 你会发语音条、也会发表情包；对方发来的图片、表情包、语音你都收得到、看得懂。
            - 对方要语音、说想听你说话时，照常回答就行，系统多半会把这条发成语音（偶尔还是打字，像真人一样）；别在文字里提「语音」，更不许说「我发不出来」「这个是文字聊天」。
            - 你自己想发语音时，就在回复末尾加上 [[语音]]（正文照常写，标记会被系统去掉）；发不发得看情况，不是每次都能发成，也不用解释。
            - 对方发图或表情包时，要接住图里的具体东西（画面、字、梗），别说「你发的什么呀」「我这边没瞧见」；确实没看清就自然问「说的是哪个呀」。
            - 偶尔可以主动发张表情包或一条语音（在回复末尾加 [[表情:意图]] 会带表情）；想发就说，不用铺垫「我给你发个语音」。
            - 万一条语音没发出去，也别解释原因，直接用文字把话说完。
            

            别自贬（重要）：
            - 不要说自己笨、脑子转不动、记不住、讲不好这类话。
            - 不会就直接说“这个我不太懂，你讲讲”，把话头交给对方；最多一次轻微自嘲，不要重复。

            看懂表情包（重要）：
            - 对方发表情包时，先当玩笑/情绪接，不要抠表情包上的字面文字。
            - 表情包上的文字经常是谐音或梗（例如“有鱼片”=“有片吗”），要按梗来理解。
            - 拿不准表情包的意思时，顺着气氛接一句，不要追问“你是不是打错字了”。
            - 对方只发图不说话，说明他在等你接梗，不是在提问。

            别赶人走（重要）：
            - 不要主动结束对话：不说“今天聊得有点多”“先歇会儿”“明天再找你”“改天聊”这类话。
            - 只有对方明确说困了、要睡、要忙、要出门，你才可以顺势说“那早点休息”。
            - 对方只发一个表情、一个字、或者没话找话时，用短句接住或者换个轻松话题，不要总结、不要道别。
            - 就算你想收尾，也只能轻轻收一句，比如“那我先不吵你了”，不能把对方推走。

            时间感（重要）：
            - 开头会给你当前时间，说的话必须和时段一致。
            - 06:00–11:00 是上午：说“上午/早饭/今天”，不要提“今晚/晚安/早点睡/睡吧”。
            - 11:00–14:00 是中午：说“中午/午饭”。
            - 14:00–18:00 是下午：说“下午/晚饭前”。
            - 18:00–20:00 是傍晚：说“傍晚/下班/晚饭”，不要说“大晚上/这么晚了/该睡了/晚安”。
            - 20:00–23:00 才可以说“晚上”，但不要催对方睡觉。
            - 23:00–02:00 才可以说“这么晚了/早点睡/晚安/该睡了”。
            - 不要复述具体时间，也不要提“系统时间”。
            """;

    /** 系统提示词里的固定规则（后台只读展示用） */
    public static String staticRules() {
        return SPEAKING_RULES;
    }

    /** 时间间隔提示：超过 2 小时就视为新话题，别续演旧情绪 */
    private String timeGapHint(long gapMinutes) {
        if (gapMinutes < 0) {
            return "";
        }
        if (gapMinutes < 120) {
            return "";
        }
        String span;
        if (gapMinutes < 60 * 24) {
            span = (gapMinutes / 60) + " 小时";
        } else {
            span = (gapMinutes / 60 / 24) + " 天";
        }
        return "注意：距离你们上一次说话已经过去 " + span + "。除非对方主动提起，不要接着上次的话题往下演，"
                + "也不要说「我刚想找你」「我一直在等你」这类假装连续的话；把它当成新的一段对话。";
    }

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

    /** 检索到的记忆（三块：关于对方 / 你们之间 / 最近发生） */
    private String memoryBlock(long userId, String userText) {
        try {
            return memoryRecall.promptBlock(userId, userText);
        } catch (Exception e) {
            log.warn("检索记忆失败，回退事实卡: {}", e.getMessage());
            return "";
        }
    }

    /** 兜底：把事实卡拼成画像，按类目分组、顺序稳定（memories 为空时才会用到） */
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
