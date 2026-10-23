package com.qqbot.emoji;

import com.qqbot.memory.Emoji;
import com.qqbot.memory.EmojiStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** 表情包文件的落盘与读取（data/emoji，随 data 一起被 gitignore） */
@Service
public class EmojiService {

    private static final Logger log = LoggerFactory.getLogger(EmojiService.class);
    private static final Set<String> ALLOWED = Set.of("png", "jpg", "jpeg", "gif", "webp");
    private static final long MAX_BYTES = 10L * 1024 * 1024;

    private final EmojiStore store;
    private final Path dir;

    public EmojiService(EmojiStore store) {
        this.store = store;
        this.dir = Path.of(System.getenv().getOrDefault("EMOJI_DIR", "data/emoji")).toAbsolutePath();
    }

    public record Saved(long id, String path) {
    }

    public Saved save(MultipartFile file, String emoTags, String sceneTags, String description, String status) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("文件为空");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new IllegalArgumentException("文件超过 10MB");
        }
        String ext = extension(file.getOriginalFilename(), file.getContentType());
        if (!ALLOWED.contains(ext)) {
            throw new IllegalArgumentException("只支持 png/jpg/gif/webp");
        }
        Files.createDirectories(dir);
        String name = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        Path target = dir.resolve(name);
        file.transferTo(target);
        long id = store.insert(target.toString(), emoTags, sceneTags, description, true, status);
        log.info("新增表情 id={} file={} size={}", id, name, file.getSize());
        return new Saved(id, target.toString());
    }

    /** 直接保存字节（聊天中自动收集表情用） */
    public long saveBytes(byte[] image, String ext, String emoTags, String sceneTags, String description, String status) throws IOException {
        Files.createDirectories(dir);
        String name = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        Path target = dir.resolve(name);
        Files.write(target, image);
        long id = store.insert(target.toString(), emoTags, sceneTags, description, true, status);
        log.info("自动收集表情 id={} file={} size={}", id, name, image.length);
        return id;
    }

    public byte[] read(Emoji emoji) throws IOException {
        return Files.readAllBytes(Path.of(emoji.path()));
    }

    public void deleteFile(Emoji emoji) {
        try {
            Files.deleteIfExists(Path.of(emoji.path()));
        } catch (Exception e) {
            log.warn("删除表情文件失败: {}", e.getMessage());
        }
    }

    public String contentType(Emoji emoji) {
        String ext = extension(emoji.path(), null);
        return switch (ext) {
            case "png" -> "image/png";
            case "gif" -> "image/gif";
            case "webp" -> "image/webp";
            default -> "image/jpeg";
        };
    }

    private String extension(String filename, String contentType) {
        if (filename != null && filename.contains(".")) {
            return filename.substring(filename.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        }
        if (contentType != null && contentType.contains("/")) {
            String sub = contentType.substring(contentType.indexOf('/') + 1).toLowerCase(Locale.ROOT);
            return "jpeg".equals(sub) ? "jpg" : sub;
        }
        return "";
    }
}
