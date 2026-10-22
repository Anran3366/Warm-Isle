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
 * 2. 追问后几小时没回复 → 再问一次「怎么不回我呀」
 * 3. 第二次还不回 → 彻底停止主动消息，不再打扰
 * 4. 用户回来后 → 先抱怨一句「你昨天怎么不理我呢？我在关心你哎」
 * 5. 之后的下一次主动消息 → 调侃「你又想不理我啦？」
 *
 * 另外：23:30–08:00 静默、每天最多 3 条、两条之间至少 2 小时。
 */
@Service
public class ProactiveService {

    private static final Logger log = LoggerFactory.getLogger(ProactiveService.class);

    /** 静默时段 */
    private static final LocalTime QUIET_START = LocalTime.of(23, 30);
    private static final LocalTime QUIET_END = LocalTime.of(8, 0);
    /** 追问之后等多久发第二次 */
    private static final int NUDGE_AFTER_HOURS = 6;
    /** 第二次之后等多久彻底停手 */
    private static final int SUSPEND_AFTER_HOURS = 12;
    /** 两条主动消息最小间隔 */
    private static final int MIN_GAP_MINUTES = 120;
    /** 每天上限 */
    private static final int DAILY_LIMIT = 3;

    private final ProactiveStore store;
    private final FollowupStore followups;
    private final MessageStore messages;
    private final IntentDetector intents;
    private final ObjectProvider<OneBotClient> clientProvider;

    public ProactiveService(ProactiveStore store, FollowupStore followups, MessageStore messages,
                            IntentDetector intents, ObjectProvider<OneBotClient> clientProvider) {
        this.store = store;
        this.followups = followups;
        this.messages = messages;
        this.intents = intents;
        this.clientProvider = clientProvider;
    }

    // ---------- 与对话流程的交互 ----------

    /**
     * 用户发来消息时调用：解除「停止打扰」、清空未回复计数、结掉跟进。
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

    /** 次日早上 8:30–9:30 之间随机；若当前时间还早，则 4 小时后 */
    private LocalDateTime nextDueTime(LocalDateTime now) {
        if (now.getHour() >= 12) {
            LocalDateTime tomorrow = now.toLocalDate().plusDays(1).atTime(8, 30)
                    .plusMinutes((long) (Math.random() * 60));
            return tomorrow;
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
        if (store.todayCount(qqId) >= DAILY_LIMIT) {
            return;
        }
        LocalDateTime lastProactive = parse(st.lastProactiveAt());
        if (lastProactive != null && Duration.between(lastProactive, now).toMinutes() < MIN_GAP_MINUTES) {
            return;
        }

        // 1) 有到期的跟进，且上一轮没有被冷落 → 发第一条追问
        if (st.unansweredCount() == 0) {
            Followup due = followups.nextDue(qqId, now);
            if (due != null) {
                sendFollowup(qqId, due, st);
                return;
            }
        }

        // 2) 追问发出 6 小时没回 → 追问第二次
        if (st.unansweredCount() == 1 && lastProactive != null
                && Duration.between(lastProactive, now).toHours() >= NUDGE_AFTER_HOURS) {
            sendNudge(qqId, st);
            return;
        }

        // 3) 第二次也没回，再等 12 小时 → 停止主动打扰
        if (st.unansweredCount() >= 2 && lastProactive != null
                && Duration.between(lastProactive, now).toHours() >= SUSPEND_AFTER_HOURS) {
            store.suspend(qqId);
            followups.closeAll(qqId);
            log.info("qqId={} 连续未回复，已停止主动消息", qqId);
        }
    }

    private void sendFollowup(long qqId, Followup f, ProactiveState st) {
        String main = "早上好呀，" + f.topic() + "好点了吗？";
        if (LocalDateTime.now().getHour() >= 12) {
            main = f.topic() + "好些了吗？";
        }
        String content = withTease(qqId, st, main);
        if (send(qqId, content)) {
            followups.markSent(f.id());
            store.recordProactive(qqId, "followup", content);
            log.info("已发送跟进 qqId={} topic={}", qqId, f.topic());
        }
    }

    private void sendNudge(long qqId, ProactiveState st) {
        Followup last = followups.lastSent(qqId);
        String topic = last == null ? "" : last.topic();
        String main = topic.isEmpty()
                ? "怎么不回我呀？我还惦记着你呢。"
                : "怎么不回我呀，我还惦记着你" + topic + "好没好呢。";
        String content = withTease(qqId, st, main);
        if (send(qqId, content)) {
            store.recordProactive(qqId, "nudge", content);
            log.info("已发送二次追问 qqId={}", qqId);
        }
    }

    private String withTease(long qqId, ProactiveState st, String main) {
        if (st.teaseNext()) {
            store.clearTease(qqId);
            return "你又想不理我啦？" + main;
        }
        return main;
    }

    private boolean send(long qqId, String text) {
        OneBotClient client = clientProvider.getIfAvailable();
        if (client == null || !client.isConnected()) {
            log.warn("NapCat 未连接，跳过主动消息 qqId={}", qqId);
            return false;
        }
        client.sendPrivate(qqId, text);
        return true;
    }

    private boolean isQuiet(LocalDateTime now) {
        LocalTime t = now.toLocalTime();
        return !t.isBefore(QUIET_START) || t.isBefore(QUIET_END);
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
        if ("nudge".equalsIgnoreCase(type)) {
            Followup last = followups.lastSent(qqId);
            String topic = last == null ? "" : last.topic();
            content = withTease(qqId, st, "怎么不回我呀，我还惦记着你" + topic + "好没好呢。");
        } else {
            Followup pending = followups.nextDue(qqId, LocalDateTime.now().plusYears(10));
            if (pending == null) {
                pending = followups.lastSent(qqId);
            }
            String topic = pending == null ? "" : pending.topic();
            content = withTease(qqId, st, topic.isEmpty() ? "在忙吗？" : "早呀，" + topic + "好点了吗？");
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

    /** 调试用：清空演示数据，回到干净状态 */
    public void reset(long qqId) {
        followups.deleteAll(qqId);
        store.reset(qqId);
    }

    /** 调试用：立刻进入「停止打扰」状态 */
    public void forceSuspend(long qqId) {
        store.suspend(qqId);
        followups.closeAll(qqId);
    }

    /** 供状态接口 */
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
