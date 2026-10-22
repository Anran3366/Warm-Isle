package com.qqbot.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qqbot.memory.SettingStore;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 话题屏蔽配置的持久化（前端页面已存在，后端先保证存取不丢）。
 * 实际拦截逻辑尚未接入聊天链路。
 */
@RestController
@RequestMapping("/api")
public class TopicBlockController {

    private static final String KEY = "topicBlock.config";

    private static final String DEFAULT_JSON = """
            {"enabled":false,"presets":[],"customTopics":[],
             "action":"refuse","replyTemplate":"这个我不太想聊，换个话题吧"}
            """;

    private final SettingStore settings;
    private final ObjectMapper mapper;

    public TopicBlockController(SettingStore settings, ObjectMapper mapper) {
        this.settings = settings;
        this.mapper = mapper;
    }

    @GetMapping("/topic-block")
    public JsonNode get() {
        String raw = settings.get(KEY, DEFAULT_JSON);
        try {
            return mapper.readTree(raw);
        } catch (Exception e) {
            return mapper.createObjectNode();
        }
    }

    @PutMapping("/topic-block")
    public JsonNode put(@RequestBody JsonNode body) {
        try {
            settings.set(KEY, mapper.writeValueAsString(body));
            return body;
        } catch (Exception e) {
            return mapper.createObjectNode().put("code", "SAVE_FAILED").put("message", e.getMessage());
        }
    }
}
