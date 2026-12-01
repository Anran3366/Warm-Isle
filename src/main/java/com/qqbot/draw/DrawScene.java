package com.qqbot.draw;

import java.util.Locale;

/**
 * 小满会画的几种涂鸦。
 *
 * <p>能力是故意做小的：只画得动这几样，模型也被约束在这个范围里，
 * 画不了就说画不了，不许答应"画一只雨里的猫"然后又反悔。</p>
 */
public enum DrawScene {

    RAINY_CAT("雨夜等车的猫", "雨夜", "伞", "车站", "等车", "下雨"),
    HEART("一颗心", "心", "喜欢", "爱", "想你", "表白", "小心心"),
    CAKE("蛋糕和星星", "蛋糕", "生日", "许愿", "庆祝", "蜡烛"),
    FLOWER("一朵花", "花", "玫瑰", "花束", "春天", "开花"),
    MOON("月亮和猫", "月亮", "晚安", "星星", "睡", "夜空"),
    COFFEE("一杯热咖啡", "咖啡", "奶茶", "热饮", "杯子", "喝");

    private final String label;
    private final String[] keywords;

    DrawScene(String label, String... keywords) {
        this.label = label;
        this.keywords = keywords;
    }

    public String label() {
        return label;
    }

    /** 给模型看的可选清单 */
    public static String menu() {
        StringBuilder sb = new StringBuilder();
        for (DrawScene s : values()) {
            if (!sb.isEmpty()) {
                sb.append("、");
            }
            sb.append(s.label);
        }
        return sb.toString();
    }

    /** 把模型给的说法映射成场景；认不出来就随机挑一个（同一句话结果稳定） */
    public static DrawScene of(String intent) {
        if (intent == null || intent.isBlank()) {
            return values()[0];
        }
        String t = intent.toLowerCase(Locale.ROOT);
        for (DrawScene s : values()) {
            for (String k : s.keywords) {
                if (t.contains(k)) {
                    return s;
                }
            }
        }
        int idx = Math.floorMod(t.hashCode(), values().length);
        return values()[idx];
    }
}
