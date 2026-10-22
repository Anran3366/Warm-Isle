package com.qqbot.api;

import com.qqbot.bot.OneBotClient;
import com.qqbot.voice.VoiceService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** 语音：配置与试听 */
@RestController
@RequestMapping("/api/voice")
public class VoiceController {

    private final VoiceService voice;
    private final OneBotClient oneBot;
    private final UserResolver users;

    public VoiceController(VoiceService voice, OneBotClient oneBot, UserResolver users) {
        this.voice = voice;
        this.oneBot = oneBot;
        this.users = users;
    }

    @GetMapping("/config")
    public Map<String, Object> config() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("configured", voice.configured());
        body.put("enabled", voice.enabled());
        body.put("voice", voice.voice());
        body.put("model", voice.model());
        body.put("format", "wav");
        body.put("voices", java.util.List.of("mimo_default", "冰糖", "茉莉", "苏打", "白桦",
                "Mia", "Chloe", "Milo", "Dean"));
        return body;
    }

    @PutMapping("/config")
    public Map<String, Object> update(@RequestBody Map<String, Object> body) {
        voice.update(body);
        return config();
    }

    /** 合成一段并真的发到用户 QQ（record 消息段） */
    @PostMapping("/test")
    public Map<String, Object> test(@RequestBody(required = false) Map<String, Object> body) {
        String text = body != null && body.get("text") != null
                ? String.valueOf(body.get("text"))
                : "你好呀，这是一条语音测试，能听清吗？";
        if (!voice.configured()) {
            return Map.of("code", "TTS_NOT_CONFIGURED", "message", "未配置 MIMO_API_KEY");
        }
        if (!oneBot.isConnected()) {
            return Map.of("code", "NAPCAT_OFFLINE", "message", "NapCat 未连接");
        }
        try {
            byte[] wav = voice.synthesize(text);
            long uid = users.resolve(null);
            oneBot.sendPrivateRecord(uid, wav);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true);
            result.put("bytes", wav.length);
            result.put("sentTo", uid);
            result.put("text", text);
            return result;
        } catch (IllegalStateException e) {
            return Map.of("code", "TTS_FAILED", "message", e.getMessage());
        } catch (Exception e) {
            return Map.of("code", "TTS_FAILED", "message", String.valueOf(e.getMessage()));
        }
    }
}
