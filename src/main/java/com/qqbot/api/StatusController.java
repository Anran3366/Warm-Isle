package com.qqbot.api;

import com.qqbot.bot.MessageDispatcher;
import com.qqbot.bot.OneBotClient;
import com.qqbot.chat.ChatService;
import com.qqbot.config.BotProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * M1 最小状态接口，供后台与排查使用。
 * M3a 会按 docs/api-contract.md 扩展成完整 25 个接口。
 */
@RestController
@RequestMapping("/api")
public class StatusController {

    private final OneBotClient oneBot;
    private final ChatService chatService;
    private final MessageDispatcher dispatcher;
    private final BotProperties props;
    private final Instant startedAt = Instant.now();

    public StatusController(OneBotClient oneBot,
                            ChatService chatService,
                            MessageDispatcher dispatcher,
                            BotProperties props) {
        this.oneBot = oneBot;
        this.chatService = chatService;
        this.dispatcher = dispatcher;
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
        body.put("uptimeSeconds", Duration.between(startedAt, Instant.now()).toSeconds());
        return body;
    }

    @GetMapping("/ping")
    public Map<String, Object> ping() {
        return Map.of("pong", true);
    }
}
