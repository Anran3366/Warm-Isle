package com.qqbot.memory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qqbot.llm.DeepSeekClient;
import com.qqbot.llm.LlmResult;
import com.qqbot.config.BotProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 事实抽取：把一段对话交给模型，抽成结构化事实卡写入 SQLite。
 *
 * 触发方式：
 * 1. 每天 12:00:05 定时跑（谷价起点）
 * 2. 启动时补跑：如果上次抽取超过 36 小时
 * 3. 手动：POST /api/memory/extract?qqId=...
 *
 * 水位线存在 settings.last_extracted_at:<qqId>，失败不推进。
 */
@Service
public class MemoryExtractor {

    private static final Logger log = LoggerFactory.getLogger(MemoryExtractor.class);
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String WATERMARK_PREFIX = "last_extracted_at:";

    private final MessageStore messages;
    private final FactStore facts;
    private final SettingStore settings;
    private final DeepSeekClient llm;
    private final UsageStore usage;
    private final ObjectMapper mapper;
    private final BotProperties props;

    public MemoryExtractor(MessageStore messages, FactStore facts, SettingStore settings,
                           DeepSeekClient llm, UsageStore usage, ObjectMapper mapper, BotProperties props) {
        this.messages = messages;
        this.facts = facts;
        this.settings = settings;
        this.llm = llm;
        this.usage = usage;
        this.mapper = mapper;
        this.props = props;
    }

    @Scheduled(cron = "5 0 12 * * *")
    public void dailyExtract() {
        LocalDateTime now = LocalDateTime.now();
        log.info("每日事实抽取开始");
        for (Long qqId : messages.users()) {
            try {
                extract(qqId, now);
            } catch (Exception e) {
                log.error("抽取失败 qqId={}", qqId, e);
            }
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void catchUp() {
        LocalDateTime now = LocalDateTime.now();
        for (Long qqId : messages.users()) {
            String wm = settings.get(WATERMARK_PREFIX + qqId, null);
            if (wm == null) {
                continue;
            }
            try {
                LocalDateTime last = LocalDateTime.parse(wm, TS);
                if (Duration.between(last, now).toHours() >= 36) {
                    log.info("补跑抽取 qqId={} 上次={}", qqId, wm);
                    extract(qqId, now);
                }
            } catch (Exception e) {
                log.warn("补跑判断失败 qqId={}: {}", qqId, e.getMessage());
            }
        }
    }

    /**
     * 抽取某用户自水位线以来的新消息。
     *
     * @return 本次写入/更新的事实条数
     */
    public synchronized int extract(long qqId, LocalDateTime now) {
        String key = WATERMARK_PREFIX + qqId;
        String wmRaw = settings.get(key, null);
        LocalDateTime from = wmRaw == null ? now.minusHours(24) : LocalDateTime.parse(wmRaw, TS);

        List<MessageRow> rows = messages.between(qqId, from.format(TS), now.format(TS));
        if (rows.size() < 2) {
            log.debug("qqId={} 窗口内消息不足，跳过抽取", qqId);
            return 0;
        }

        String transcript = buildTranscript(rows);
        List<Map<String, String>> prompt = List.of(
                Map.of("role", "system", "content", SYSTEM_PROMPT),
                Map.of("role", "user", "content", transcript));

        LlmResult result;
        try {
            result = llm.chat(prompt, 0.2, 800);
        } catch (Exception e) {
            log.error("抽取调用失败 qqId={}: {}", qqId, e.getMessage());
            return 0;
        }

        List<JsonNode> items = parseFacts(result.content());
        int count = 0;
        for (JsonNode item : items) {
            String category = item.path("category").asText("其他").trim();
            String factKey = item.path("key").asText("").trim();
            String value = item.path("value").asText("").trim();
            double confidence = item.path("confidence").asDouble(0.8);
            if (factKey.isEmpty() || value.isEmpty()) {
                continue;
            }
            try {
                facts.upsert(qqId, category, factKey, value, confidence);
                count++;
            } catch (Exception e) {
                log.warn("写入事实失败: {}", e.getMessage());
            }
        }

        // 抽取成功才推进水位线
        settings.set(key, now.format(TS));
        usage.add(props.getLlm().getModel(), result.promptTokens(), result.completionTokens(),
                llm.cost(result.promptTokens(), result.completionTokens()));

        log.info("抽取完成 qqId={} 消息数={} 事实数={}", qqId, rows.size(), count);
        return count;
    }

    private String buildTranscript(List<MessageRow> rows) {
        StringBuilder sb = new StringBuilder("以下是最近一段 QQ 私聊记录：\n");
        for (MessageRow r : rows) {
            String who = "user".equals(r.role()) ? "用户" : "我";
            sb.append('[').append(r.createdAt()).append("] ").append(who).append("：")
                    .append(r.content()).append('\n');
        }
        sb.append("\n请抽取关于「用户」的稳定事实。");
        return sb.toString();
    }

    /** 容错解析：去掉 ```json 围栏，取第一个 [ 到最后一个 ] */
    private List<JsonNode> parseFacts(String content) {
        List<JsonNode> list = new ArrayList<>();
        if (content == null) {
            return list;
        }
        String text = content.trim();
        int start = text.indexOf('[');
        int end = text.lastIndexOf(']');
        if (start < 0 || end <= start) {
            log.warn("抽取结果不是 JSON 数组: {}", text.length() > 200 ? text.substring(0, 200) : text);
            return list;
        }
        try {
            JsonNode arr = mapper.readTree(text.substring(start, end + 1));
            if (arr.isArray()) {
                arr.forEach(list::add);
            }
        } catch (Exception e) {
            log.warn("解析事实 JSON 失败: {}", e.getMessage());
        }
        return list;
    }

    private static final String SYSTEM_PROMPT = """
            你是一个记忆抽取器。从对话记录中抽取关于「用户」的稳定事实。

            输出要求：只输出 JSON 数组，不要任何解释文字，不要 markdown 代码块。
            每项格式：{"category":"分类","key":"键","value":"值","confidence":0.0~1.0}
            category 只能是：基本信息、偏好、关系、日程、健康、工作学习、其他。
            key 要简短稳定，例如：称呼、城市、职业、生日、爱好、忌口、作息、宠物名。
            value 用简洁中文，不带主语，例如 key=城市 value=杭州。
            只抽取用户明确说过的事实，不要推测；一条事实一条记录；没有可抽取的内容就输出 []。
            同一个 key 只输出一次，取最新最确定的说法。
            confidence：明确陈述 0.9，从上下文推断 0.6，含糊 0.4。
            """;
}
