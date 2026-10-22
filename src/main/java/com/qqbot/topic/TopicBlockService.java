package com.qqbot.topic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qqbot.memory.SettingStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.util.Locale;

/**
 * 话题屏蔽：命中配置里的关键词后，按 action 处理。
 * 配置存在 settings 表的 topicBlock.config（JSON，前端页面写入）。
 */
@Service
public class TopicBlockService {

    private static final Logger log = LoggerFactory.getLogger(TopicBlockService.class);
    private static final String KEY = "topicBlock.config";

    public record Match(String topic, String keyword, String action, String reply) {
    }

    private final SettingStore settings;
    private final ObjectMapper mapper;

    public TopicBlockService(SettingStore settings, ObjectMapper mapper) {
        this.settings = settings;
        this.mapper = mapper;
    }

    /** 命中返回 Match，否则 null */
    public Match check(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        JsonNode cfg = config();
        if (cfg == null || !cfg.path("enabled").asBoolean(false)) {
            return null;
        }
        String normalized = normalize(text);

        for (JsonNode preset : cfg.path("presets")) {
            if (!preset.path("enabled").asBoolean(true)) {
                continue;
            }
            String label = preset.path("label").asText(preset.path("id").asText("话题"));
            for (JsonNode kw : preset.path("keywords")) {
                String keyword = kw.asText("").trim();
                if (!keyword.isEmpty() && normalized.contains(normalize(keyword))) {
                    return build(label, keyword, cfg);
                }
            }
        }

        for (JsonNode topic : cfg.path("customTopics")) {
            String word = topic.asText("").trim();
            if (!word.isEmpty() && normalized.contains(normalize(word))) {
                return build(word, word, cfg);
            }
        }
        return null;
    }

    /** 按 action 生成回复；silent 返回 null（不回复） */
    public String reply(Match match) {
        if (match == null) {
            return null;
        }
        if ("silent".equals(match.action())) {
            return null;
        }
        String template = match.reply();
        if (template == null || template.isBlank()) {
            template = "这个我不太想聊，换个话题吧";
        }
        return template.replace("{topic}", match.topic());
    }

    private Match build(String topic, String keyword, JsonNode cfg) {
        String action = cfg.path("action").asText("refuse");
        String reply = cfg.path("replyTemplate").asText("这个我不太想聊，换个话题吧");
        log.info("命中话题屏蔽 topic={} keyword={} action={}", topic, keyword, action);
        return new Match(topic, keyword, action, reply);
    }

    private JsonNode config() {
        String raw = settings.get(KEY, null);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return mapper.readTree(raw);
        } catch (Exception e) {
            log.warn("话题屏蔽配置解析失败: {}", e.getMessage());
            return null;
        }
    }

    /** 去空白 + NFKC + 小写，避免「裸 照」「ＮＵＤＥ」绕过 */
    private String normalize(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return n.replaceAll("\\s+", "");
    }
}
