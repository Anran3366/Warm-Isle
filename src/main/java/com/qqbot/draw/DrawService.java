package com.qqbot.draw;

import com.qqbot.bot.OneBotClient;
import com.qqbot.config.BotProperties;
import com.qqbot.memory.MessageStore;
import com.qqbot.memory.SettingStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 画画服务：模型只负责说"画什么"，这里负责真的画、发出去、记下来。
 *
 * <p>不联网、不花钱，单张渲染在百毫秒级；配额只用来防刷屏。</p>
 */
@Service
public class DrawService {

    private static final Logger log = LoggerFactory.getLogger(DrawService.class);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final BotProperties props;
    private final SettingStore settings;
    private final MessageStore messages;
    private final ExecutorService pool = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "doodle");
        t.setDaemon(true);
        return t;
    });

    public DrawService(BotProperties props, SettingStore settings, MessageStore messages) {
        this.props = props;
        this.settings = settings;
        this.messages = messages;
    }

    public boolean enabled() {
        return props.getDraw().isEnabled();
    }

    /** 模型想画：正文已经发出去了，这里异步画完再补一张图 */
    public void submit(long userId, String intent, OneBotClient client) {
        submit(userId, intent, client, false);
    }

    /** 主动消息里说要画：配额超了就别出声，别破坏氛围 */
    public void submitQuiet(long userId, String intent, OneBotClient client) {
        submit(userId, intent, client, true);
    }

    private void submit(long userId, String intent, OneBotClient client, boolean quiet) {
        if (!enabled() || client == null) {
            return;
        }
        DrawScene scene = DrawScene.of(intent);
        String key = "draw." + userId + "." + LocalDate.now();
        int used = parseInt(settings.get(key, "0"));
        int limit = Math.max(1, props.getDraw().getDailyPerUser());
        // 主动消息里已经说了「画了张图」，配额不能成为不发的理由；聊天里则照常拦
        if (used >= limit && !quiet) {
            client.sendPrivate(userId, "今天画得够多啦，明天再给你画。");
            return;
        }
        settings.set(key, String.valueOf(used + 1));

        pool.submit(() -> {
            try {
                byte[] png = Doodle.render(scene, System.nanoTime());
                save(userId, png);
                client.sendPrivateImage(userId, png);
                messages.add(userId, "assistant", "（我画了一张涂鸦：" + scene.label() + "）", "draw");
                log.info("画了一张 user={} scene={} bytes={}", userId, scene.label(), png.length);
            } catch (Exception e) {
                // 失败不占额度
                settings.set(key, String.valueOf(Math.max(0, used)));
                log.warn("画图失败 user={}: {}", userId, e.getMessage());
                if (!quiet) {
                    client.sendPrivate(userId, "没画出来，等会儿再试。");
                }
            }
        });
    }

    /** 同步画一张并发出去：工具调用用这个，模型能马上拿到结果 */
    public boolean drawNow(long userId, DrawScene scene, OneBotClient client) {
        if (!enabled() || client == null) {
            return false;
        }
        String key = "draw." + userId + "." + LocalDate.now();
        int used = parseInt(settings.get(key, "0"));
        int limit = Math.max(1, props.getDraw().getDailyPerUser());
        if (used >= limit) {
            return false;
        }
        try {
            byte[] png = Doodle.render(scene, System.nanoTime());
            save(userId, png);
            client.sendPrivateImage(userId, png);
            messages.add(userId, "assistant", "（我画了一张涂鸦：" + scene.label() + "）", "draw");
            settings.set(key, String.valueOf(used + 1));
            log.info("画了一张(工具) user={} scene={} bytes={}", userId, scene.label(), png.length);
            return true;
        } catch (Exception e) {
            log.warn("画图失败(工具) user={}: {}", userId, e.getMessage());
            return false;
        }
    }

    /** 不开模型、只渲染（后台预览 / 测试用） */
    public byte[] renderOnly(DrawScene scene) {
        try {
            return Doodle.render(scene, System.nanoTime());
        } catch (Exception e) {
            log.warn("渲染失败 scene={}: {}", scene, e.getMessage());
            return null;
        }
    }

    private void save(long userId, byte[] png) {
        try {
            Path dir = Path.of(props.getDb().getPath()).toAbsolutePath().getParent()
                    .resolve("drawings").resolve(LocalDate.now().format(MONTH));
            Files.createDirectories(dir);
            Files.write(dir.resolve(UUID.randomUUID() + ".png"), png);
        } catch (Exception e) {
            // 落盘失败不影响发图
            log.warn("涂鸦落盘失败: {}", e.getMessage());
        }
    }

    private int parseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return 0;
        }
    }
}
