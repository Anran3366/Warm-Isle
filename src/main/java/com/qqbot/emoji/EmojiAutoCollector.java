package com.qqbot.emoji;

import com.qqbot.memory.SettingStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;

/**
 * 用户发来的图片如果像表情包，就自动收进素材库。
 * 判定：消息里没有文字 + 图片不大（长边 ≤ 480）+ 构图偏方。
 */
@Service
public class EmojiAutoCollector {

    private static final Logger log = LoggerFactory.getLogger(EmojiAutoCollector.class);

    private final EmojiService emojiService;
    private final SettingStore settings;

    public EmojiAutoCollector(EmojiService emojiService, SettingStore settings) {
        this.emojiService = emojiService;
        this.settings = settings;
    }

    public boolean enabled() {
        return Boolean.parseBoolean(settings.get("emoji.autoCollect", "true"));
    }

    /**
     * @return 收进素材库的表情 id，未收集返回 0
     */
    public long maybeCollect(byte[] jpeg, boolean textEmpty, String description) {
        if (!enabled() || !textEmpty || jpeg == null) {
            return 0;
        }
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(jpeg));
            if (img == null) {
                return 0;
            }
            int w = img.getWidth();
            int h = img.getHeight();
            int maxEdge = Math.max(w, h);
            double ratio = (double) w / h;
            boolean squareish = ratio > 0.7 && ratio < 1.45;
            if (maxEdge > 480 || !squareish) {
                return 0;
            }
            String tags = description == null || description.isBlank() ? "自动收集" : "自动收集";
            long id = emojiService.saveBytes(jpeg, "jpg", tags, "聊天来源");
            log.info("表情包自动入库 id={} size={}x{}", id, w, h);
            return id;
        } catch (Exception e) {
            log.warn("表情自动入库失败: {}", e.getMessage());
            return 0;
        }
    }
}
