package com.qqbot.api;

import com.qqbot.bot.MessageDispatcher;
import com.qqbot.bot.OneBotClient;
import com.qqbot.chat.ChatService;
import com.qqbot.config.BotProperties;
import com.qqbot.memory.MessageStore;
import com.qqbot.memory.UsageStore;
import com.qqbot.memory.FactStore;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * M1/M2 状态接口：机器人、NapCat、记忆库与花费。
 * M3a 会按 docs/api-contract.md 扩展成完整 25 个接口。
 */
@RestController
@RequestMapping("/api")
public class StatusController {

    private final OneBotClient oneBot;
    private final ChatService chatService;
    private final MessageDispatcher dispatcher;
    private final MessageStore messages;
    private final UsageStore usage;
    private final FactStore facts;
    private final BotProperties props;
    private final Instant startedAt = Instant.now();

    public StatusController(OneBotClient oneBot,
                            ChatService chatService,
                            MessageDispatcher dispatcher,
                            MessageStore messages,
                            UsageStore usage,
                            FactStore facts,
                            BotProperties props) {
        this.oneBot = oneBot;
        this.chatService = chatService;
        this.dispatcher = dispatcher;
        this.messages = messages;
        this.usage = usage;
        this.facts = facts;
        this.props = props;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("connected", oneBot.isConnected());
        body.put("selfId", oneBot.getSelfId());
        body.put("todayMessages", dispatcher.getTodayCount());
        body.put("activeUsers", chatService.activeUsers());
        body.put("model", props.getLlm().getModel());
        body.put("persona", props.getPersona().getName());

        Map<String, Object> memory = new LinkedHashMap<>();
        memory.put("messagesTotal", messages.countAll());
        memory.put("messagesToday", messages.countToday());
        memory.put("users", messages.countUsers());
        memory.put("factsActive", facts.countAllActive());
        body.put("memory", memory);

        Map<String, Object> cost = new LinkedHashMap<>();
        cost.put("todayTokens", usage.todayTokens());
        cost.put("todayCostCny", Math.round(usage.todayCost() * 10000.0) / 10000.0);
        body.put("usage", cost);

        body.put("uptimeSeconds", Duration.between(startedAt, Instant.now()).toSeconds());
        return body;
    }

    @GetMapping("/ping")
    public Map<String, Object> ping() {
        return Map.of("pong", true);
    }
}
