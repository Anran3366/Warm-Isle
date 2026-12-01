package com.qqbot.proactive;

/**
 * 主动消息出口校验：主动消息是在"开启话题"，不该像在接话，也不该空头承诺发图。
 *
 * <p>两类问题：
 * <ul>
 *   <li>回应式开头——模型把用户上一句原话抄来当开场（"真的嘛…""是啊…"）；</li>
 *   <li>媒体承诺——"我这就给你弄一张""想发你看看"，但配图流程没被触发。</li>
 * </ul>
 */
public final class ProactiveGuard {

    /** 重写时追加的指令 */
    static final String RETRY_HINT = "。不要用回应式开头（真的嘛/是啊/对啊/嗯/哦），"
            + "不要承诺发图、找图或稍后给你；直接说一件具体的事。";

    private static final String[] BAD_OPENERS = {
            "真的嘛", "真的吗", "是啊", "对啊", "嗯", "哦", "噢", "是吗", "好吧", "行吧", "不是吧", "哈哈"
    };

    private static final String[] MEDIA_WORDS = {"图", "照片", "表情包"};
    private static final String[] PROMISE_WORDS = {
            "弄一张", "找一张", "发你", "发个", "找找", "翻翻", "等我", "这就给", "给你弄", "找一张", "拍给你"
    };

    private ProactiveGuard() {
    }

    static boolean bad(String text) {
        return badOpener(text) || mediaPromise(text);
    }

    /** 开头是回应词，读起来像回复而不是主动开启话题 */
    static boolean badOpener(String text) {
        if (text == null) {
            return false;
        }
        String t = text.trim();
        for (String w : BAD_OPENERS) {
            if (t.startsWith(w)) {
                return true;
            }
        }
        return false;
    }

    /** 提到发图/找图，但没有真的配图（"画"开头的走画画流程，会被真配图，不算） */
    static boolean mediaPromise(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        if (text.contains("画")) {
            return false;
        }
        boolean media = false;
        for (String w : MEDIA_WORDS) {
            if (text.contains(w)) {
                media = true;
                break;
            }
        }
        if (!media) {
            return false;
        }
        for (String w : PROMISE_WORDS) {
            if (text.contains(w)) {
                return true;
            }
        }
        return false;
    }
}
