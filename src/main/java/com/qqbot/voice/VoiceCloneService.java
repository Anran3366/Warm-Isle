package com.qqbot.voice;

import com.qqbot.memory.SettingStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 音色克隆：保存一段参考音频，合成时把它作为 DataURL 传给 MiMo 的 voiceclone 模型。
 * 参考音频统一转成 24k 单声道 WAV，体积可控、兼容性好。
 */
@Service
public class VoiceCloneService {

    private static final Logger log = LoggerFactory.getLogger(VoiceCloneService.class);
    private static final long MAX_BYTES = 10L * 1024 * 1024;
    /** 服务以 LocalSystem 运行，PATH 里可能没有 ffmpeg，优先用绝对路径 */
    private static String ffmpeg() {
        String env = System.getenv("FFMPEG_PATH");
        if (env != null && !env.isBlank()) {
            return env;
        }
        java.nio.file.Path p = java.nio.file.Path.of("E:/tools/ffmpeg/ffmpeg.exe");
        return java.nio.file.Files.exists(p) ? p.toString() : "ffmpeg";
    }

    private final SettingStore settings;

    public VoiceCloneService(SettingStore settings) {
        this.settings = settings;
    }

    public boolean hasRef() {
        String p = settings.get("voice.cloneRef", null);
        return p != null && !p.isBlank() && Files.exists(Path.of(p));
    }

    public String name() {
        return settings.get("voice.cloneName", "我的音色");
    }

    public boolean enabled() {
        return Boolean.parseBoolean(settings.get("voice.cloneEnabled", "true"));
    }

    /** 合成用的 DataURL；没配置返回 null */
    public String refDataUrl() {
        if (!hasRef()) {
            return null;
        }
        try {
            byte[] bytes = Files.readAllBytes(Path.of(settings.get("voice.cloneRef", "")));
            return "data:audio/wav;base64," + Base64.getEncoder().encodeToString(bytes);
        } catch (Exception e) {
            log.warn("读取音色样本失败: {}", e.getMessage());
            return null;
        }
    }

    public void setEnabled(boolean enabled) {
        settings.set("voice.cloneEnabled", String.valueOf(enabled));
    }

    /** 保存上传的样本并转码；返回时长（秒，未知为 0） */
    public double save(MultipartFile file, String cloneName) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("没有收到音频文件");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new IllegalArgumentException("音频不能超过 10MB");
        }
        Path dir = Path.of("data/voice/ref").toAbsolutePath();
        Files.createDirectories(dir);
        String id = UUID.randomUUID().toString().replace("-", "");
        Path raw = dir.resolve(id + ".upload");
        file.transferTo(raw);

        Path wav = dir.resolve(id + ".wav");
        boolean ok = convertToWav(raw, wav);
        Files.deleteIfExists(raw);
        if (!ok) {
            throw new IllegalArgumentException("音频转码失败，请上传 wav/mp3/m4a 格式");
        }

        double seconds = probeDuration(wav);
        settings.set("voice.cloneRef", wav.toString());
        settings.set("voice.cloneName", cloneName == null || cloneName.isBlank() ? "我的音色" : cloneName);
        settings.set("voice.cloneEnabled", "true");
        log.info("音色样本已保存 {} 秒 {}", seconds, wav.getFileName());
        return seconds;
    }

    public void clear() {
        String p = settings.get("voice.cloneRef", null);
        if (p != null && !p.isBlank()) {
            try {
                Files.deleteIfExists(Path.of(p));
            } catch (Exception ignored) {
                // 删除失败不影响状态清理
            }
        }
        settings.set("voice.cloneRef", "");
        settings.set("voice.cloneEnabled", "false");
    }

    private boolean convertToWav(Path in, Path out) {
        try {
            Process p = new ProcessBuilder(ffmpeg(), "-y", "-i", in.toString(),
                    "-ac", "1", "-ar", "24000", "-acodec", "pcm_s16le", out.toString())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            if (!p.waitFor(60, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return false;
            }
            return p.exitValue() == 0 && Files.exists(out) && Files.size(out) > 1000;
        } catch (Exception e) {
            log.warn("ffmpeg 转码失败: {}", e.getMessage());
            return false;
        }
    }

    private double probeDuration(Path wav) {
        try {
            long bytes = Files.size(wav);
            // 24kHz * 16bit * 单声道 = 48000 字节/秒
            return Math.round(bytes / 48000.0 * 10) / 10.0;
        } catch (Exception e) {
            return 0;
        }
    }
}
