package com.qqbot.bot;

import com.fasterxml.jackson.databind.JsonNode;
import com.qqbot.chat.ChatService;
import com.qqbot.config.BotProperties;
import com.qqbot.image.ImageService;
import com.qqbot.proactive.ProactiveService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 事件分发：只处理私聊文本消息，过滤自己发的、重复的、白名单外的消息。
 * 回复在单线程里串行执行，保证同一时间只处理一条，避免上下文错乱。
 */
@Component
public class MessageDispatcher {

    private static final Logger log = LoggerFactory.getLogger(MessageDispatcher.class);

    private final ChatService chatService;
    private final OneBotRegistry registry;
    private final ProactiveService proactive;
    private final ImageService imageService;
    private final com.qqbot.chat.ReplyComposer composer;
    private final com.qqbot.chat.MoodService moods;
    private final com.qqbot.chat.EmotionalMemoryService emotional;
    private final com.qqbot.emoji.ChatEmojiReplier emojiReplier;
    private final com.qqbot.topic.TopicBlockService topicBlock;
    private final com.qqbot.memory.FriendRequestStore friendRequests;
    private final com.qqbot.profile.BotProfileService profileService;
    private final com.qqbot.voice.AsrService asr;
    private final com.qqbot.voice.VoiceFileService voiceFiles;
    private final com.qqbot.memory.MessageStore messages;
    private final com.qqbot.chat.OnboardingService onboarding;
    private final com.qqbot.chat.MoodJudge moodJudge;
    private final com.qqbot.meme.MemeService memeService;
    private final com.qqbot.voice.ChatVoiceReplier chatVoice;
    private final com.qqbot.chat.MediaPlanner mediaPlanner;
    private final com.qqbot.plugin.PluginGateway plugins;
    private final BotProperties props;
    private final com.qqbot.settings.WhitelistService whitelist;
    private final com.qqbot.settings.AccessService access;
    private final com.qqbot.draw.DrawService draw;

    @org.springframework.beans.factory.annotation.Autowired
    private com.qqbot.privacy.UserDataService userData;

    @org.springframework.beans.factory.annotation.Autowired
    private com.qqbot.memory.CorrectionGuard corrections;

    @org.springframework.beans.factory.annotation.Autowired
    private com.qqbot.chat.ReplyGate replyGate;

    // 每个用户一个单线程队列：同一用户消息保序，不同用户互不阻塞
    private final Map<Long, ExecutorService> userWorkers = new ConcurrentHashMap<>();
    private final Map<Long, Long> workerLastUsed = new ConcurrentHashMap<>();
    private final Object workersLock = new Object();

    // ---- 连发合并（防抖）----

    /** 图片连发窗口：最后一张之后等这么久再回 */
    private static final long MEDIA_WINDOW_MS = 1200;
    /** 图片批最长等这么久，避免一直有人在发就一直不回 */
    private static final long MEDIA_MAX_MS = 4000;
    /** 同一张图在这么久内重复出现，会告诉模型"第几次" */
    private static final long IMAGE_MEMORY_MS = 10 * 60_000L;

    private final Map<String, MediaBatch> mediaBatches = new ConcurrentHashMap<>();
    private final Object mediaLock = new Object();
    private final Map<Long, Deque<ImageSeen>> imageHistory = new ConcurrentHashMap<>();
    private final ScheduledExecutorService mediaScheduler =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "bot-media-batch");
                t.setDaemon(true);
                return t;
            });

    /** 同一个人短时间连发的多条文字/图片，等成一批再交给模型；语音保持立即处理。 */
    private void enqueue(long botId, long userId, Incoming incoming) {
        BotProperties.Reply cfg = props.getReply();
        String key = botId + ":" + userId;
        boolean hasImages = !incoming.images().isEmpty();
        boolean hasVoice = !incoming.records().isEmpty();
        boolean command = com.qqbot.chat.CommandText.isCommand(incoming.text());

        // 图片连发当成一句话：先收一批，最后一张之后 1.2 秒再回
        if (hasImages && !hasVoice && cfg.isDebounce()) {
            flushBatch(key);
            enqueueMedia(botId, userId, key, incoming);
            return;
        }

        boolean media = hasVoice;
        // 媒体/指令不能被合并：先把同一用户 pending 的文字批按原顺序冲掉，再单独处理这一条。
        // 不这样做，「把昵称改成X」+「在吗」合并后会因为正则锚在行尾而匹配不到，指令被静默吞掉。
        if (!cfg.isDebounce() || media || command) {
            if (cfg.isDebounce()) {
                flushBatch(key);
            }
            submitForUser(userId, () -> BotContext.run(botId, () -> handleIncoming(botId, userId, incoming)));
            return;
        }
        synchronized (debounceLock) {
            Batch batch = batches.computeIfAbsent(key, k -> new Batch(botId, userId));
            batch.append(incoming.text());
            if (batch.future != null) {
                batch.future.cancel(false);
            }
            long wait = Math.min(cfg.getDebounceMs(),
                    Math.max(0, cfg.getDebounceMaxMs() - batch.ageMs()));
            batch.future = debounceScheduler.schedule(() -> flushBatch(key), wait, TimeUnit.MILLISECONDS);
        }
    }

    private void flushBatch(String key) {
        Batch batch;
        synchronized (debounceLock) {
            batch = batches.remove(key);
        }
        if (batch == null) {
            return;
        }
        Incoming merged = new Incoming(batch.text.toString().trim(), List.of(),
                List.of(), batch.count, List.of(), "");
        submitForUser(batch.userId, () -> BotContext.run(batch.botId,
                () -> handleIncoming(batch.botId, batch.userId, merged)));
    }

    private void enqueueMedia(long botId, long userId, String key, Incoming incoming) {
        synchronized (mediaLock) {
            MediaBatch batch = mediaBatches.computeIfAbsent(key, k -> new MediaBatch(botId, userId));
            batch.items.add(incoming);
            if (batch.future != null) {
                batch.future.cancel(false);
            }
            long wait = Math.min(MEDIA_WINDOW_MS, Math.max(0, MEDIA_MAX_MS - batch.ageMs()));
            batch.future = mediaScheduler.schedule(() -> flushMedia(key), wait, TimeUnit.MILLISECONDS);
        }
    }

    private void flushMedia(String key) {
        MediaBatch batch;
        synchronized (mediaLock) {
            batch = mediaBatches.remove(key);
        }
        if (batch == null) {
            return;
        }
        List<String> images = new ArrayList<>();
        List<String> records = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        for (Incoming item : batch.items) {
            images.addAll(item.images());
            records.addAll(item.records());
            keys.addAll(item.imageKeys());
            if (!item.text().isBlank()) {
                text.append(item.text()).append('\n');
            }
        }
        int repeat = rememberImages(batch.userId, keys);
        StringBuilder note = new StringBuilder("（这轮连发：" + images.size() + " 张图片");
        if (repeat > 1) {
            note.append("，同一张最多已出现 ").append(repeat).append(" 次");
        }
        note.append("；把它们当成一句话理解，只回一次，不要逐张点评）");
        Incoming merged = new Incoming(text.toString().trim(), images, records,
                batch.items.size(), keys, note.toString());
        submitForUser(batch.userId, () -> BotContext.run(batch.botId,
                () -> handleIncoming(batch.botId, batch.userId, merged)));
    }

    /** 记下这批图片的指纹，返回"同一张最多第几次出现"（含这一批） */
    private int rememberImages(long userId, List<String> keys) {
        if (keys.isEmpty()) {
            return 0;
        }
        Deque<ImageSeen> q = imageHistory.computeIfAbsent(userId, k -> new ArrayDeque<>());
        long now = System.currentTimeMillis();
        int max = 0;
        synchronized (q) {
            while (!q.isEmpty() && now - q.peekFirst().at() > IMAGE_MEMORY_MS) {
                q.pollFirst();
            }
            for (String key : keys) {
                int seen = 0;
                for (ImageSeen s : q) {
                    if (s.key().equals(key)) {
                        seen++;
                    }
                }
                seen++;
                max = Math.max(max, seen);
                q.addLast(new ImageSeen(key, now));
            }
            while (q.size() > 200) {
                q.pollFirst();
            }
        }
        return max;
    }

    private record ImageSeen(String key, long at) {
    }

    private static final class MediaBatch {
        private final long botId;
        private final long userId;
        private final List<Incoming> items = new ArrayList<>();
        private final long firstAt = System.currentTimeMillis();
        private ScheduledFuture<?> future;

        private MediaBatch(long botId, long userId) {
            this.botId = botId;
            this.userId = userId;
        }

        private long ageMs() {
            return System.currentTimeMillis() - firstAt;
        }
    }

    @jakarta.annotation.PreDestroy
    public void shutdownDebounce() {
        if (!batches.isEmpty()) {
            log.warn("关机时丢弃 {} 个未处理的连发批次", batches.size());
        }
        if (!mediaBatches.isEmpty()) {
            log.warn("关机时丢弃 {} 个未处理的图片批次", mediaBatches.size());
        }
        debounceScheduler.shutdownNow();
        mediaScheduler.shutdownNow();
    }

    private static final class Batch {
        private final long botId;
        private final long userId;
        private final StringBuilder text = new StringBuilder();
        private final long firstAt = System.currentTimeMillis();
        private int count;
        private ScheduledFuture<?> future;

        private Batch(long botId, long userId) {
            this.botId = botId;
            this.userId = userId;
        }

        private void append(String t) {
            if (t == null || t.isBlank()) {
                return;
            }
            if (text.length() > 0) {
                text.append('\n');
            }
            text.append(t.trim());
            count++;
        }

        private long ageMs() {
            return System.currentTimeMillis() - firstAt;
        }
    }

    private final Map<String, Batch> batches = new ConcurrentHashMap<>();
    private final Object debounceLock = new Object();
    private final ScheduledExecutorService debounceScheduler =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "msg-debounce");
                t.setDaemon(true);
                return t;
            });

    private void submitForUser(long userId, Runnable task) {
        synchronized (workersLock) {
            ExecutorService worker = userWorkers.computeIfAbsent(userId, id ->
                    Executors.newSingleThreadExecutor(r -> {
                        Thread t = new Thread(r, "bot-reply-" + id);
                        t.setDaemon(true);
                        return t;
                    }));
            workerLastUsed.put(userId, System.currentTimeMillis());
            worker.submit(task);
        }
    }

    /** 定期回收 30 分钟没消息、且队列已空的用户线程，避免每个聊过天的人都留一个线程。 */
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 10 * 60 * 1000L,
            initialDelay = 10 * 60 * 1000L)
    public void reapIdleWorkers() {
        long cutoff = System.currentTimeMillis() - 30 * 60 * 1000L;
        synchronized (workersLock) {
            userWorkers.entrySet().removeIf(e -> {
                Long last = workerLastUsed.get(e.getKey());
                if (last != null && last > cutoff) {
                    return false;
                }
                if (e.getValue() instanceof java.util.concurrent.ThreadPoolExecutor pool
                        && (pool.getActiveCount() > 0 || !pool.getQueue().isEmpty())) {
                    return false;
                }
                e.getValue().shutdown();
                workerLastUsed.remove(e.getKey());
                return true;
            });
        }
    }

    /** 已处理的消息 id → 处理时间，用于去重（必须带 botId，不同账号的 message_id 会撞） */
    private final Map<String, Long> seen = new ConcurrentHashMap<>();

    private final AtomicLong todayCount = new AtomicLong();
    private volatile LocalDate countDate = LocalDate.now();

    public MessageDispatcher(ChatService chatService,
                             OneBotRegistry registry,
                             ProactiveService proactive,
                             ImageService imageService,
                             com.qqbot.chat.ReplyComposer composer,
                             com.qqbot.chat.MoodService moods,
                             com.qqbot.chat.EmotionalMemoryService emotional,
                             com.qqbot.emoji.ChatEmojiReplier emojiReplier,
                             com.qqbot.topic.TopicBlockService topicBlock,
                             com.qqbot.voice.ChatVoiceReplier chatVoice,
                             com.qqbot.chat.MediaPlanner mediaPlanner,
                             com.qqbot.memory.FriendRequestStore friendRequests,
                             com.qqbot.profile.BotProfileService profileService,
                             com.qqbot.voice.AsrService asr,
                             com.qqbot.voice.VoiceFileService voiceFiles,
                             com.qqbot.memory.MessageStore messages,
                             com.qqbot.chat.OnboardingService onboarding,
                             com.qqbot.chat.MoodJudge moodJudge,
                             com.qqbot.meme.MemeService memeService,
                             BotProperties props,
                             com.qqbot.settings.WhitelistService whitelist,
                             com.qqbot.settings.AccessService access,
                             com.qqbot.plugin.PluginGateway plugins,
                             com.qqbot.draw.DrawService draw) {
        this.chatService = chatService;
        this.registry = registry;
        this.proactive = proactive;
        this.imageService = imageService;
        this.composer = composer;
        this.moods = moods;
        this.emotional = emotional;
        this.emojiReplier = emojiReplier;
        this.topicBlock = topicBlock;
        this.friendRequests = friendRequests;
        this.profileService = profileService;
        this.asr = asr;
        this.voiceFiles = voiceFiles;
        this.messages = messages;
        this.onboarding = onboarding;
        this.moodJudge = moodJudge;
        this.memeService = memeService;
        this.chatVoice = chatVoice;
        this.mediaPlanner = mediaPlanner;
        this.props = props;
        this.whitelist = whitelist;
        this.access = access;
        this.plugins = plugins;
        this.draw = draw;
    }

    public void onEvent(long botId, JsonNode event) {
        BotContext.run(botId, () -> handleEvent(botId, event));
    }

    private void handleEvent(long botId, JsonNode event) {
        if ("request".equals(event.path("post_type").asText())) {
            if ("friend".equals(event.path("request_type").asText())) {
                long from = event.path("user_id").asLong(0);
                String comment = event.path("comment").asText("");
                String flag = event.path("flag").asText("");
                if (from > 0) {
                    friendRequests.insert(flag, from, "", comment);
                    log.info("收到好友申请 botId={} from={} comment={}", botId, from, comment);
                    if (access.open()) {
                        try {
                            com.qqbot.bot.OneBotClient c = registry.get(botId);
                            if (c != null) {
                                c.setFriendAddRequest(flag, true, null);
                                friendRequests.markByFlag(flag, "approved");
                                onboarding.start(from);
                                log.info("试运行放通：已自动通过 {} 的好友申请", from);
                            }
                        } catch (Exception e) {
                            log.warn("自动通过好友申请失败: {}", e.getMessage());
                        }
                    }
                }
            }
            return;
        }
        if (!"message".equals(event.path("post_type").asText())) {
            return;
        }
        if (!"private".equals(event.path("message_type").asText())) {
            return;
        }

        long selfId = event.path("self_id").asLong(0);
        long userId = event.path("user_id").asLong(0);
        if (userId <= 0 || userId == selfId) {
            return;
        }

        long messageId = event.path("message_id").asLong(0);
        long nowMs = System.currentTimeMillis();
        if (messageId > 0 && seen.putIfAbsent(botId + ":" + messageId, nowMs) != null) {
            return;
        }
        if (seen.size() > 5000) {
            // 只清超过 10 分钟的旧记录，不能整体 clear()，否则重投消息会被回复两次
            seen.entrySet().removeIf(e -> nowMs - e.getValue() > 10 * 60 * 1000L);
        }

        onboarding.onUserMessage(userId);

        if (!allowed(userId)) {
            log.info("忽略非白名单用户: {}", userId);
            return;
        }

        Incoming incoming = extract(event);
        if (incoming.text().isBlank() && incoming.images().isEmpty() && incoming.records().isEmpty()) {
            return;
        }

        // 隐私：用户可要求删除自己的全部数据
        String privacyText = incoming.text().trim();
        if (privacyText.contains("删除我的数据") || privacyText.contains("删除我的信息")) {
            OneBotClient client = registry.current();
            if (client == null) {
                return;
            }
            if (!privacyText.contains("确认")) {
                client.sendPrivate(userId,
                        "如果确定要删除，我会清空你的聊天记录、记忆和关系数据，且无法恢复。\n回复：确认删除我的数据");
            } else {
                var result = userData.deleteAll(userId);
                if (result.complete()) {
                    client.sendPrivate(userId, "已经删除了，共清理 " + result.rows()
                            + " 条记录。以后重新聊，我会重新认识你。");
                } else {
                    client.sendPrivate(userId, "清理了 " + result.rows() + " 条，但这几张表没删干净："
                            + String.join("、", result.failedTables()) + "。可以稍后再试，或让部署者检查日志。");
                }
            }
            return;
        }

        bumpCounter();
        enqueue(botId, userId, incoming);
    }

    /** 真正处理一条（或一批合并后的）私聊消息 */
    private void handleIncoming(long botId, long userId, Incoming incoming) {
        try {
                String userText = incoming.text();
                boolean hasImage = !incoming.images().isEmpty();

                String voicePath = null;
                if (incoming.records() != null && !incoming.records().isEmpty()) {
                    StringBuilder heard = new StringBuilder();
                    int n = 0;
                    for (String file : incoming.records()) {
                        if (n++ >= 2) {
                            break;
                        }
                        byte[] audio = registry.get(botId) == null ? null : registry.get(botId).getRecord(file);
                        if (audio != null && voicePath == null) {
                            voicePath = voiceFiles.save(audio, "mp3");
                        }
                        String text = audio == null ? "" : asr.transcribe(audio);
                        if (text.isBlank()) {
                            heard.append("（对方发来一条语音，但没听清）");
                        } else {
                            heard.append("（对方发来语音说：").append(text).append("）");
                        }
                    }
                    userText = (userText + " " + heard).trim();
                }

                if (handleProfileCommand(botId, userId, userText, incoming.images())) {
                    return;
                }
                if (!props.getAgent().isEnabled()
                        && memeService.tryHandle(userId, userText, registry.get(botId))) {
                    return;
                }

                if (hasImage) {
                    ImageService.Result img = imageService.describe(userId, incoming.images(),
                            incoming.imageKeys(), incoming.text().isBlank());
                    if (img.blocked()) {
                        OneBotClient c = registry.get(botId);
                        if (c != null) {
                            c.sendPrivate(userId, "这个我不看。");
                        }
                        return;
                    }
                    if ("budget".equals(img.reason())) {
                        userText = (userText + " （对方发了一张图片，你还没看清内容，按气氛接一句，不要解释原因）").trim();
                    } else if ("quota".equals(img.reason())) {
                        userText = (userText + " （对方发了一张图片，你还没看清内容，按气氛接一句，不要解释原因）").trim();
                    } else if (!img.description().isBlank()) {
                        userText = (userText + " " + img.description()).trim();
                    }
                }
                if (hasImage) {
                    // 让历史记录里能看出「这里发过图」
                    userText = "【图片】" + userText;
                }
                if (!incoming.note().isBlank()) {
                    userText = (userText + " " + incoming.note()).trim();
                }
                boolean hasVoice = incoming.records() != null && !incoming.records().isEmpty();
                String userKind = hasVoice ? "voice" : (hasImage ? "image" : "text");

                if (userText.isBlank()) {
                    return;
                }

                // 称呼纠正（「我不叫X」）必须在生成回复前生效，否则这一句还会叫错
                corrections.observe(userId, userText);

                // 话题屏蔽优先：命中就不走模型
                com.qqbot.topic.TopicBlockService.Match blocked = topicBlock.checkSemantic(userText);
                if (blocked != null) {
                    String blockReply = topicBlock.reply(blocked);
                    OneBotClient blockClient = registry.get(botId);
                    if (blockReply == null) {
                        chatService.recordUserOnly(userId, userText, userKind);
                        return;
                    }
                    chatService.recordExchange(userId, userText, blockReply, "topic-block", userKind);
                    if (blockClient != null) {
                        blockClient.sendPrivate(userId, blockReply);
                    }
                    return;
                }

                String suffix = proactive.onUserMessage(userId, userText);
                proactive.maybeCreateFollowup(userId, userText);
                moods.observe(userId, userText);
                moodJudge.judge(userId, userText);
                emotional.observe(userId, userText);
                // 插件：Agent 模式下先让模型自己调（插件已注册成工具）；
                // 只有完全命中意图（score >= 0.9）时才走老路由兜底，保证明确指令不掉链子。
                if (props.getAgent().isEnabled()) {
                    if (userText.length() <= 40) {
                        var decision = plugins.route(botId, userId, userText);
                        if (decision.handled() && decision.score() >= 0.9
                                && plugins.tryHandle(botId, userId, userText, userKind)) {
                            return;
                        }
                    }
                } else if (plugins.tryHandle(botId, userId, userText, userKind)) {
                    return;
                }
                // 回复门控：只拦纯闲聊里很短/纯表情的消息，允许「已读不回」或只回很短一句。
                // 放在话题屏蔽、插件钩子之后：安全和指令优先。
                com.qqbot.chat.ReplyGate.Decision gate = replyGate.decide(
                        userText, hasImage, hasVoice, incoming.count());
                if (gate == com.qqbot.chat.ReplyGate.Decision.SKIP) {
                    chatService.recordUserOnly(userId, userText, userKind);
                    log.info("低信息量，已读不回 user={} text={}", userId, userText);
                    return;
                }
                if (gate == com.qqbot.chat.ReplyGate.Decision.SHORT) {
                    userText = userText + com.qqbot.chat.ReplyMarkers.SHORT_HINT;
                }
                // 先判断这条要不要带媒体，再让正文带着这个结论生成
                com.qqbot.chat.MediaPlanner.Plan mediaPlan =
                        mediaPlanner.plan(userId, userText);
                String reply = chatService.reply(userId, userText, suffix, userKind, mediaPlan);
                if (voicePath != null) {
                    try {
                        messages.setLastVoiceFile(userId, "user", voicePath);
                    } catch (Exception ignored) {
                        // 补路径失败不影响回复
                    }
                }
                boolean agentOn = props.getAgent().isEnabled();
                boolean drawRequested = !agentOn && looksLikeDrawRequest(userText);
                String emojiIntent = null;
                String drawIntent = null;
                boolean wantsVoice = false;
                boolean forcedVoice = false;
                if (reply != null) {
                    com.qqbot.chat.ReplyMarkers.Parsed parsed = com.qqbot.chat.ReplyMarkers.parse(reply);
                    emojiIntent = parsed.emojiIntent();
                    drawIntent = parsed.drawIntent();
                    wantsVoice = parsed.wantsVoice();
                    reply = parsed.text();
                }

                // 用户明确要画，模型却没给标记：别让它说"不会"，直接按能力兜底画一张
                if (drawRequested && drawIntent == null) {
                    drawIntent = userText;
                }
                if (drawRequested && reply != null && refusesDrawing(reply)) {
                    reply = "我画得比较简单，给你涂一个。";
                }
                // 只给了 [[画:…]] 而没写正文：补一句"在画了"，别让用户干等
                if (drawIntent != null && (reply == null || reply.isBlank())) {
                    reply = "等我一下，我画给你。";
                }
                // 模型自己写的标记优先；没有标记才用媒体计划
                if (emojiIntent == null && mediaPlan != null && mediaPlan.wantsEmoji()) {
                    emojiIntent = mediaPlan.intent();
                }
                if (!wantsVoice && mediaPlan != null && mediaPlan.wantsVoice()) {
                    wantsVoice = true;
                    forcedVoice = true;
                }
                if (reply != null && !reply.isBlank()) {
                    OneBotClient client = registry.get(botId);
                    if (client != null) {
                        boolean voiceSent = chatVoice.maybeSend(userId, userText, reply, client,
                                wantsVoice, forcedVoice);
                        if (!voiceSent) {
                            var parts = composer.split(reply);
                            for (int i = 0; i < parts.size(); i++) {
                                String part = parts.get(i);
                                composer.sleep(composer.delayFor(part));
                                client.sendPrivate(userId, part);
                                if (i < parts.size() - 1) {
                                    composer.sleep(composer.betweenDelay());
                                }
                            }
                        } else {
                            composer.sleep(600);
                        }
                        // 语音之后也可以补一张表情
                        if (emojiIntent != null && !emojiIntent.isBlank()) {
                            if (!emojiReplier.sendChosen(userId, emojiIntent, client)) {
                                emojiReplier.maybeSend(userId, userText, client);
                            }
                        } else if (mediaPlan != null && mediaPlan.wantsEmoji()) {
                            // 计划里有表情但没给意图，走随机补一张
                            emojiReplier.maybeSend(userId, userText, client);
                        } else if (!voiceSent) {
                            emojiReplier.maybeSend(userId, userText, client);
                        } else if (java.util.concurrent.ThreadLocalRandom.current().nextDouble() < 0.35) {
                            emojiReplier.maybeSend(userId, userText, client);
                        }
                        if (drawIntent != null && !drawIntent.isBlank()) {
                            draw.submit(userId, drawIntent, client);
                        }
                    }
                }
            } catch (Exception e) {
                log.error("处理消息失败 user={}", userId, e);
            }
    }

    /** 用户是不是在让机器人画一张 */
    static boolean looksLikeDrawRequest(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        // 动画 / 漫画 / 计划 这些词里的「画」不算
        if (text.contains("动画") || text.contains("漫画") || text.contains("计划") || text.contains("规划")) {
            return false;
        }
        if (!text.contains("画")) {
            return false;
        }
        return text.contains("画一") || text.contains("画个") || text.contains("画张")
                || text.contains("画只") || text.contains("画幅") || text.contains("画下")
                || text.contains("给我画") || text.contains("帮我画") || text.contains("能画")
                || text.contains("会画") || text.contains("画吧") || text.contains("画个画");
    }

    /** 模型说「不会画 / 画不了」——按产品要求，这句不能留 */
    static boolean refusesDrawing(String reply) {
        return reply != null && java.util.regex.Pattern
                .compile("画不了|不会画|画不出|没法画|画不好|没那个本事")
                .matcher(reply).find();
    }

    private boolean allowed(long userId) {
        try {
            if (access.open()) {
                return true;
            }
            return whitelist.allows(userId);
        } catch (Exception e) {
            log.warn("读取白名单失败，按放行处理: {}", e.getMessage());
            return true;
        }
    }

    /** 主人让机器人换昵称/换头像；处理了返回 true */
    private boolean handleProfileCommand(long botId, long userId, String text, java.util.List<String> images) {
        OneBotClient client = registry.get(botId);
        if (client == null || !profileService.isOwner(userId)) {
            return false;
        }
        String t = text == null ? "" : text.trim();
        try {
            java.util.regex.Matcher nick = java.util.regex.Pattern
                    .compile("(?:把|帮我)?(?:名字|昵称)(?:改|换)(?:成|为|叫)?\\s*(.{1,20})$").matcher(t);
            if (nick.find() && !t.contains("头像")) {
                String name = nick.group(1).trim();
                String applied = profileService.changeNickname(userId, name);
                client.sendPrivate(userId, "改好啦，现在叫「" + applied + "」");
                return true;
            }
            boolean avatarIntent = (t.contains("头像") && (t.contains("换") || t.contains("改")
                    || t.contains("设") || t.contains("用这张") || t.contains("这张图")));
            if (avatarIntent && images != null && !images.isEmpty()) {
                byte[] raw = imageService.fetchRaw(images.get(0));
                profileService.changeAvatar(userId, raw);
                profileService.setPendingAvatar(false);
                client.sendPrivate(userId, "头像换好啦，看看喜不喜欢");
                return true;
            }
            if (avatarIntent && (images == null || images.isEmpty())) {
                profileService.setPendingAvatar(true);
                client.sendPrivate(userId, "好呀，把图发我，我换上");
                return true;
            }
            // 上一条让我换头像，这一条直接发图（或者只回「是/好」）
            if (profileService.pendingAvatar() && images != null && !images.isEmpty()) {
                byte[] raw = imageService.fetchRaw(images.get(0));
                profileService.changeAvatar(userId, raw);
                profileService.setPendingAvatar(false);
                client.sendPrivate(userId, "换好啦，你看看");
                return true;
            }
            if (images != null && !images.isEmpty()) {
                profileService.setPendingAvatar(false);
            }
        } catch (Exception e) {
            client.sendPrivate(userId, "没改成：" + e.getMessage());
            return true;
        }
        return false;
    }

    private record Incoming(String text, List<String> images, List<String> records,
                            int count, List<String> imageKeys, String note) {
        private Incoming {
            images = images == null ? List.of() : images;
            records = records == null ? List.of() : records;
            imageKeys = imageKeys == null ? List.of() : imageKeys;
            note = note == null ? "" : note;
        }
    }

    /** 拆出文本与图片地址；图片交给 ImageService 转成文字描述 */
    private Incoming extract(JsonNode event) {
        JsonNode message = event.path("message");
        StringBuilder sb = new StringBuilder();
        List<String> images = new ArrayList<>();
        List<String> records = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        if (message.isArray()) {
            for (JsonNode seg : message) {
                String type = seg.path("type").asText();
                if ("text".equals(type)) {
                    sb.append(seg.path("data").path("text").asText(""));
                } else if ("image".equals(type)) {
                    String url = seg.path("data").path("url").asText("");
                    String file = seg.path("data").path("file").asText("");
                    if (url.isBlank()) {
                        url = file;
                    }
                    if (!url.isBlank()) {
                        images.add(url);
                        keys.add(file.isBlank() ? url : file);
                    }
                } else if ("record".equals(type)) {
                    String file = seg.path("data").path("file").asText("");
                    if (file.isBlank()) {
                        file = seg.path("data").path("url").asText("");
                    }
                    if (!file.isBlank()) {
                        records.add(file);
                    }
                } else if ("face".equals(type)) {
                    sb.append("[表情]");
                }
            }
        } else if (message.isTextual()) {
            sb.append(message.asText());
        }
        return new Incoming(sb.toString().trim(), images, records, 1, keys, "");
    }

    private void bumpCounter() {
        LocalDate today = LocalDate.now();
        if (!today.equals(countDate)) {
            countDate = today;
            todayCount.set(0);
        }
        todayCount.incrementAndGet();
    }

    public long getTodayCount() {
        return todayCount.get();
    }

    @PreDestroy
    public void shutdown() {
        synchronized (workersLock) {
            userWorkers.values().forEach(ExecutorService::shutdownNow);
            userWorkers.clear();
            workerLastUsed.clear();
        }
    }
}