package com.qqbot.api;

import com.qqbot.bot.OneBotClient;
import com.qqbot.memory.MessageStore;
import com.qqbot.voice.VoiceCloneService;
import com.qqbot.voice.VoiceService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** 语音：配置、试听（合成后返回可直接播放的 URL，同时发到 QQ） */
@RestController
@RequestMapping("/api/voice")
public class VoiceController {

    private static final java.util.List<String> VOICES = java.util.List.of(
            "mimo_default", "冰糖", "茉莉", "苏打", "白桦", "Mia", "Chloe", "Milo", "Dean");

    private final VoiceService voice;
    private final OneBotClient oneBot;
    private final UserResolver users;
    private final MessageStore messages;
    private final VoiceCloneService clone;
    private final com.qqbot.config.BotProperties props;
    private final com.qqbot.memory.SettingStore settingsRef;

    public VoiceController(VoiceService voice, OneBotClient oneBot, UserResolver users,
                           MessageStore messages, VoiceCloneService clone,
                           com.qqbot.config.BotProperties props,
                           com.qqbot.memory.SettingStore settingsRef) {
        this.voice = voice;
        this.oneBot = oneBot;
        this.users = users;
        this.messages = messages;
        this.clone = clone;
        this.props = props;
        this.settingsRef = settingsRef;
    }

    @GetMapping("/config")
    public Map<String, Object> config() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("provider", "mimo");
        body.put("configured", voice.configured());
        body.put("enabled", voice.enabled());
        body.put("voice", voice.voice());
        body.put("speed", voice.speed());
        body.put("model", voice.model());
        body.put("format", "wav");
        body.put("voices", VOICES);
        body.put("chatProbability", props.getVoice().getChatProbability());
        body.put("dailyLimit", props.getVoice().getDailyLimit());

        Map<String, Object> cloneInfo = new LinkedHashMap<>();
        cloneInfo.put("enabled", clone.enabled());
        cloneInfo.put("hasRef", clone.hasRef());
        cloneInfo.put("name", clone.name());
        body.put("clone", cloneInfo);
        return body;
    }

    @PutMapping("/config")
    public Map<String, Object> update(@RequestBody Map<String, Object> body) {
        voice.update(body);
        if (body.get("cloneEnabled") instanceof Boolean b) {
            clone.setEnabled(b);
        }
        if (body.get("dailyLimit") instanceof Number n) {
            int limit = Math.max(0, Math.min(50, n.intValue()));
            props.getVoice().setDailyLimit(limit);
            settingsRef.set("voice.dailyLimit", String.valueOf(limit));
        }
        if (body.get("chatProbability") instanceof Number n) {
            double p = Math.max(0, Math.min(1, n.doubleValue()));
            props.getVoice().setChatProbability(p);
            settingsRef.set("voice.chatProbability", String.valueOf(p));
        }
        return config();
    }

    /** 合成 → 返回 fileUrl 供页面播放 → 同时发一条语音到你 QQ */
    @PostMapping("/test")
    public Map<String, Object> test(@RequestBody(required = false) Map<String, Object> body) {
        String text = body != null && body.get("text") != null
                ? String.valueOf(body.get("text"))
                : "你好呀，这是一条语音测试，能听清吗？";
        if (!voice.configured()) {
            return Map.of("code", "TTS_NOT_CONFIGURED", "message", "未配置 MIMO_API_KEY");
        }
        try {
            byte[] wav = voice.synthesize(text);
            String file = voice.saveAudio(wav);
            boolean sent = false;
            long uid = users.resolve(null);
            if (oneBot.isConnected()) {
                oneBot.sendPrivateRecord(uid, wav);
                sent = true;
                messages.add(uid, "assistant", "（语音）" + text, "voice");
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true);
            result.put("fileUrl", "/api/voice/audio/" + file);
            result.put("bytes", wav.length);
            result.put("text", text);
            result.put("sentTo", sent ? uid : null);
            return result;
        } catch (IllegalStateException e) {
            return Map.of("code", "TTS_FAILED", "message", e.getMessage());
        } catch (Exception e) {
            return Map.of("code", "TTS_FAILED", "message", String.valueOf(e.getMessage()));
        }
    }

    /** 调试：把一段文字用语音发到 QQ（模拟聊天里发语音） */
    @PostMapping("/chat-test")
    public Map<String, Object> chatTest(@RequestBody(required = false) Map<String, Object> body) {
        String text = body != null && body.get("text") != null
                ? String.valueOf(body.get("text"))
                : "刚忙完，看到你消息啦，今天怎么样？";
        if (!voice.configured()) {
            return Map.of("code", "TTS_NOT_CONFIGURED", "message", "未配置 MIMO_API_KEY");
        }
        try {
            byte[] wav = voice.synthesize(text);
            long uid = users.resolve(null);
            oneBot.sendPrivateRecord(uid, wav);
            messages.add(uid, "assistant", "（语音）" + text, "voice");
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("sentTo", uid);
            out.put("text", text);
            out.put("bytes", wav.length);
            return out;
        } catch (Exception e) {
            return Map.of("code", "TTS_FAILED", "message", String.valueOf(e.getMessage()));
        }
    }

    /** 上传音色样本，学习音色 */
    @PostMapping("/clone")
    public Map<String, Object> uploadClone(@org.springframework.web.bind.annotation.RequestParam("file")
                                               org.springframework.web.multipart.MultipartFile file,
                                           @org.springframework.web.bind.annotation.RequestParam(required = false)
                                               String name) {
        try {
            double seconds = clone.save(file, name);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("seconds", seconds);
            out.put("name", clone.name());
            out.put("hasRef", clone.hasRef());
            return out;
        } catch (IllegalArgumentException e) {
            return Map.of("code", "INVALID_AUDIO", "message", e.getMessage());
        } catch (Exception e) {
            return Map.of("code", "CLONE_FAILED", "message", String.valueOf(e.getMessage()));
        }
    }

    @org.springframework.web.bind.annotation.DeleteMapping("/clone")
    public Map<String, Object> clearClone() {
        clone.clear();
        return Map.of("ok", true);
    }

    @GetMapping("/audio/{name}")
    public ResponseEntity<byte[]> audio(@PathVariable String name) {
        if (!name.matches("[a-f0-9]{32}\\.wav")) {
            return ResponseEntity.badRequest().build();
        }
        Path path = Path.of("data/voice").toAbsolutePath().resolve(name);
        try {
            if (!Files.exists(path)) {
                return ResponseEntity.notFound().build();
            }
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("audio/wav"))
                    .body(Files.readAllBytes(path));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().build();
        }
    }
}
