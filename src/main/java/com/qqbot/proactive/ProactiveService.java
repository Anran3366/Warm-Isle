package com.qqbot.proactive;

import com.qqbot.bot.OneBotClient;
import com.qqbot.memory.MessageStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * 主动消息状态机。
 *
 * 规则（来自用户需求）：
 * 1. 用户说「感冒了」→ 次日早上追问「感冒好点了吗？」
 * 2. 追问后几小时没回复 → 再问一次
 * 3. 第二次还不回 → 彻底停止主动消息
 * 4. 用户回来后 → 先抱怨一句「你昨天怎么不理我呢」
 * 5. 之后的下一次主动消息 → 调侃「你又想不理我啦？」
 *
 * 文案由 ProactiveComposer 生成（结合人设/记忆/历史，避免重复），失败时用随机模板。
 * 另外：23:30–08:00 静默、每天最多 3 条、两条之间至少 2 小时。
 */
@Service
public class ProactiveService {

    private static final Logger log = LoggerFactory.getLogger(ProactiveService.class);

    private static final LocalTime QUIET_START = LocalTime.of(23, 30);
    private static final LocalTime QUIET_END = LocalTime.of(8, 0);
    private static final int NUDGE_AFTER_HOURS = 6;
    private static final int SUSPEND_AFTER_HOURS = 12;
    private static final int MIN_GAP_MINUTES = 120;
    private static final int DAILY_LIMIT = 3;
    /** 沉默型触发阈值 */
    private static final int SILENCE_AFTER_HOURS = 6;
    private static final LocalTime MORNING_FROM = LocalTime.of(8, 30);
    private static final LocalTime MORNING_TO = LocalTime.of(9, 30);
    private static final LocalTime EVENING_FROM = LocalTime.of(22, 30);
    private static final LocalTime EVENING_TO = LocalTime.of(23, 25);

    private final ProactiveStore store;
    private final FollowupStore followups;
    private final com.qqbot.chat.EmotionalMemoryService emotional;
    private final MessageStore messages;
    private final IntentDetector intents;
    private final ProactiveComposer composer;
    private final PushConfig config;
    private final com.qqbot.bot.OneBotRegistry registry;

    public ProactiveService(ProactiveStore store, FollowupStore followups,
                            com.qqbot.chat.EmotionalMemoryService emotional, MessageStore messages,
                            IntentDetector intents, ProactiveComposer composer, PushConfig config,
                            com.qqbot.bot.OneBotRegistry registry) {
        this.store = store;
        this.followups = followups;
        this.emotional = emotional;
        this.messages = messages;
        this.intents = intents;
        this.composer = composer;
        this.config = config;
        this.registry = registry;
    }

    // ---------- 与对话流程的交互 ----------

    /**
     * 用户发来消息时调用：解除「停止打扰」、清空未回复计数、结掉已发跟进。
     *
     * @return 需要补在回复后面的一句抱怨，没有则为 null
     */
    public String onUserMessage(long qqId) {
        ProactiveState before = store.get(qqId);
        store.touchUser(qqId);
        followups.resolveAll(qqId);

        if (!before.suspended()) {
            return null;
        }
        store.setTeaseNext(qqId, true);
        if (before.grievanceLevel() >= 2) {
            return "你又想不理我啦？我可是真在担心你。";
        }
        return "你昨天怎么不理我呢？我在关心你哎。";
    }

    /** 用户提到感冒/面试之类的事，登记一条第二天要追问的跟进 */
    public void maybeCreateFollowup(long qqId, String text) {
        IntentDetector.Intent intent = intents.detect(text);
        if (intent == null) {
            return;
        }
        if (followups.hasOpen(qqId, intent.topic())) {
            return;
        }
        LocalDateTime due = nextDueTime(LocalDateTime.now());
        try {
            followups.create(qqId, intent.topic(), intent.detail(), due);
            log.info("登记跟进 qqId={} topic={} due={}", qqId, intent.topic(), due);
        } catch (Exception e) {
            log.warn("登记跟进失败: {}", e.getMessage());
        }
    }

    private LocalDateTime nextDueTime(LocalDateTime now) {
        if (now.getHour() >= 12) {
            return now.toLocalDate().plusDays(1).atTime(8, 30)
                    .plusMinutes((long) (Math.random() * 60));
        }
        LocalDateTime plus4h = now.plusHours(4);
        if (plus4h.toLocalTime().isBefore(QUIET_END)) {
            return now.toLocalDate().atTime(8, 30);
        }
        return plus4h;
    }

    // ---------- 定时器 ----------

    @Scheduled(fixedDelay = 60_000, initialDelay = 45_000)
    public void tick() {
        LocalDateTime now = LocalDateTime.now();
        if (isQuiet(now)) {
            return;
        }
        // 多账号：每个机器人账号在自己的上下文里跑一遍（数据源会按 botId 切库）
        java.util.Collection<OneBotClient> clients = registry.all();
        if (clients.isEmpty()) {
            tickForCurrentContext(now);
            return;
        }
        for (OneBotClient client : clients) {
            long botId = client.getBotId();
            try {
                com.qqbot.bot.BotContext.call(botId, () -> {
                    tickForCurrentContext(now);
                    return null;
                });
            } catch (Exception e) {
                log.error("主动消息处理失败 botId={}", botId, e);
            }
        }
    }

    private void tickForCurrentContext(LocalDateTime now) {
        for (Long qqId : messages.users()) {
            try {
                tickUser(qqId, now);
            } catch (Exception e) {
                log.error("主动消息处理失败 qqId={}", qqId, e);
            }
        }
    }

    private void tickUser(long qqId, LocalDateTime now) {
        ProactiveState st = store.get(qqId);
        if (st.suspended()) {
            return;
        }
        if (store.todayCount(qqId) >= config.dailyLimit()) {
            return;
        }
        LocalDateTime lastProactive = parse(st.lastProactiveAt());
        if (lastProactive != null && Duration.between(lastProactive, now).toMinutes() < MIN_GAP_MINUTES) {
            return;
        }

        if (st.unansweredCount() == 0) {
            // 情感记忆：两天前让对方难过的事，白天主动关心一次
            var memory = emotional.takeDue(qqId, now);
            if (memory != null) {
                followups.create(qqId, memory.topic(), memory.detail(), now);
                log.info("情感记忆转跟进 qqId={} topic={}", qqId, memory.topic());
            }
            Followup due = followups.nextDue(qqId, now);
            if (due != null) {
                sendFollowup(qqId, due, st);
                return;
            }

            // 日程型：早安 / 晚安，各每天一次
            if (config.morningEnabled() && inWindow(now, config.morningFrom(), config.morningTo())
                    && store.sentToday(qqId, "morning") == 0) {
                sendScheduled(qqId, "morning", "现在是你日常的早安时间，主动跟对方打个招呼，可以顺带提一句你记得的事");
                return;
            }
            if (config.eveningEnabled() && inWindow(now, config.eveningFrom(), config.eveningTo())
                    && store.sentToday(qqId, "evening") == 0) {
                sendScheduled(qqId, "evening", "现在是晚上，主动跟对方说句晚安，语气放松，别太长");
                return;
            }

            // 沉默型：6 小时没说话，白天主动找一下
            if (silenceDue(st, now) && store.sentToday(qqId, "silence") == 0) {
                sendScheduled(qqId, "silence", "你们已经好几个小时没说话了，你主动找个话头，可以提一句最近聊过的事");
                return;
            }
        }

        if (st.unansweredCount() == 1 && lastProactive != null
                && Duration.between(lastProactive, now).toHours() >= config.nudgeAfterHours()) {
            sendNudge(qqId, st);
            return;
        }

        if (st.unansweredCount() >= 2 && lastProactive != null
                && Duration.between(lastProactive, now).toHours() >= config.suspendAfterHours()) {
            store.suspend(qqId);
            followups.closeAll(qqId);
            log.info("qqId={} 连续未回复，已停止主动消息", qqId);
            return;
        }

        // 早安/晚安/沉默型发了没回：24 小时后同样彻底停手
        if (st.unansweredCount() >= 1 && lastProactive != null
                && Duration.between(lastProactive, now).toHours() >= 24) {
            store.suspend(qqId);
            followups.closeAll(qqId);
            log.info("qqId={} 主动消息 24 小时无回应，已停止主动消息", qqId);
        }
    }

    private void sendFollowup(long qqId, Followup f, ProactiveState st) {
        boolean morning = LocalDateTime.now().getHour() < 11;
        String what = (f.detail() != null && !f.detail().isBlank()) ? f.detail() : f.topic();
        String situation = "对方之前提到「" + what + "」，现在是" + (morning ? "第二天早上" : "之后")
                + "，你主动关心一下这件事，别像客服，像朋友随口问一句";
        if (st.teaseNext()) {
            situation += "。另外上次你主动找她，她很久才回，你想轻轻抱怨一句，但别太凶";
        }
        String content = composer.compose(qqId, situation, f.topic());
        if (st.teaseNext()) {
            store.clearTease(qqId);
        }
        if (send(qqId, content)) {
            followups.markSent(f.id());
            store.recordProactive(qqId, "followup", content);
            log.info("已发送跟进 qqId={} topic={} content={}", qqId, f.topic(), content);
        }
    }

    private void sendNudge(long qqId, ProactiveState st) {
        Followup last = followups.lastSent(qqId);
        String topic = last == null ? "" : last.topic();
        String situation = "你已经问过一次" + (topic.isEmpty() ? "对方的情况" : topic)
                + "，对方还没回，你有点在意，再问一次，但别显得黏人";
        String content = composer.compose(qqId, situation, topic);
        if (send(qqId, content)) {
            store.recordProactive(qqId, "nudge", content);
            log.info("已发送二次追问 qqId={} content={}", qqId, content);
        }
    }

    /** 日程型 / 沉默型统一发送 */
    private void sendScheduled(long qqId, String type, String situation) {
        String content = composer.composeScheduled(qqId, type, situation);
        if (send(qqId, content)) {
            store.recordProactive(qqId, type, content);
            log.info("已发送主动消息 qqId={} type={} content={}", qqId, type, content);
        }
    }

    private boolean inWindow(LocalDateTime now, LocalTime from, LocalTime to) {
        LocalTime t = now.toLocalTime();
        return !t.isBefore(from) && t.isBefore(to);
    }

    /** 沉默型条件：距用户上次发言 ≥ 6 小时，且处于白天活跃时段 */
    private boolean silenceDue(ProactiveState st, LocalDateTime now) {
        if (now.getHour() < 9 || now.getHour() >= 23) {
            return false;
        }
        LocalDateTime lastUser = parse(st.lastUserAt());
        if (lastUser == null) {
            return false;
        }
        return Duration.between(lastUser, now).toHours() >= config.idleHours();
    }

    private boolean send(long qqId, String text) {
        Long ctx = com.qqbot.bot.BotContext.get();
        OneBotClient client = ctx != null ? registry.get(ctx) : registry.defaultClient();
        if (client == null || !client.isConnected()) {
            log.warn("NapCat 未连接，跳过主动消息 qqId={}", qqId);
            return false;
        }
        client.sendPrivate(qqId, text);
        try {
            messages.add(qqId, "assistant", text, "proactive");
        } catch (Exception ignored) {
            // 记录失败不影响发送
        }
        return true;
    }

    private boolean isQuiet(LocalDateTime now) {
        LocalTime t = now.toLocalTime();
        return !t.isBefore(config.quietFrom()) || t.isBefore(config.quietTo());
    }

    private LocalDateTime parse(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.parse(s, java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- 供测试/调试 ----------

    /** 立即发一条指定类型的主动消息，忽略静默与频率限制 */
    public String forceSend(long qqId, String type) {
        ProactiveState st = store.get(qqId);
        String content;
        if ("morning".equalsIgnoreCase(type) || "evening".equalsIgnoreCase(type) || "silence".equalsIgnoreCase(type)) {
            String situation = switch (type.toLowerCase()) {
                case "morning" -> "现在是你日常的早安时间，主动跟对方打个招呼，可以顺带提一句你记得的事";
                case "evening" -> "现在是晚上，主动跟对方说句晚安，语气放松，别太长";
                default -> "你们已经好几个小时没说话了，你主动找个话头，可以提一句最近聊过的事";
            };
            String text = composer.composeScheduled(qqId, type.toLowerCase(), situation);
            if (!send(qqId, text)) {
                return null;
            }
            store.recordProactive(qqId, type.toLowerCase(), text);
            return text;
        }
        if ("nudge".equalsIgnoreCase(type)) {
            Followup last = followups.lastSent(qqId);
            String topic = last == null ? "" : last.topic();
            content = composer.compose(qqId, "你已经问过一次对方的情况，对方还没回，再问一次，别太黏", topic);
        } else {
            Followup pending = followups.nextDue(qqId, LocalDateTime.now().plusYears(10));
            if (pending == null) {
                pending = followups.lastSent(qqId);
            }
            String topic = pending == null ? "" : pending.topic();
            String situation = topic.isEmpty() ? "你突然想找对方聊两句" : "对方之前说" + topic + "，你关心一下";
            if (st.teaseNext()) {
                situation += "。另外上次你主动找她，她很久才回，你想轻轻抱怨一句";
            }
            content = composer.compose(qqId, situation, topic);
            if (st.teaseNext()) {
                store.clearTease(qqId);
            }
            if (pending != null && "open".equals(pending.status())) {
                followups.markSent(pending.id());
            }
        }
        if (!send(qqId, content)) {
            return null;
        }
        store.recordProactive(qqId, type, content);
        return content;
    }

    /** 调试用：手动登记一条跟进 */
    public void forceFollowup(long qqId, String topic, int hours) {
        followups.create(qqId, topic, topic, LocalDateTime.now().plusHours(hours));
    }

    /** 调试用：立刻进入「停止打扰」状态 */
    public void forceSuspend(long qqId) {
        store.suspend(qqId);
        followups.closeAll(qqId);
    }

    /** 调试用：清空演示数据，回到干净状态 */
    public void reset(long qqId) {
        followups.deleteAll(qqId);
        store.reset(qqId);
    }

    public ProactiveState state(long qqId) {
        return store.get(qqId);
    }

    public List<Followup> openFollowups(long qqId) {
        List<Followup> list = new java.util.ArrayList<>();
        Followup due = followups.nextDue(qqId, LocalDateTime.now().plusYears(10));
        if (due != null) {
            list.add(due);
        }
        Followup sent = followups.lastSent(qqId);
        if (sent != null) {
            list.add(sent);
        }
        return list;
    }
}
