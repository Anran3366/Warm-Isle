package com.qqbot.plugin.registry;

import com.qqbot.plugin.model.PluginManifest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 意图倒排索引（零 token 的第一段路由，设计文档 §8.2）。
 *
 * <p>L1 全等、L2 包含。<b>3 字示例只做全等</b>（v2.2 N1）：否则「唱首歌」这种短句
 * 会在正常聊天里到处命中，把对话吞掉。
 */
public final class IntentIndex {

    public record Entry(String pluginId, String intentId, String example, int length) {
    }

    public record Hit(String pluginId, String intentId, int level, double score, String matched) {
    }

    private final List<Entry> entries;

    private IntentIndex(List<Entry> entries) {
        this.entries = entries;
    }

    public static IntentIndex empty() {
        return new IntentIndex(List.of());
    }

    public int size() {
        return entries.size();
    }

    public static IntentIndex build(List<InstalledPlugin> plugins) {
        List<Entry> list = new ArrayList<>();
        for (InstalledPlugin p : plugins) {
            if (!p.usable() || p.manifest() == null || p.manifest().intent() == null) {
                continue;
            }
            PluginManifest.Intent intent = p.manifest().intent();
            if (intent.id() == null || intent.examples() == null) {
                continue;
            }
            for (String e : intent.examples()) {
                if (e == null) {
                    continue;
                }
                String t = e.trim();
                if (t.length() >= 3) {
                    list.add(new Entry(p.pluginId(), intent.id(), t, t.length()));
                }
            }
        }
        return new IntentIndex(List.copyOf(list));
    }

    /** 返回全部命中（一个插件只保留它的最高分那条），按分数降序 */
    public List<Hit> match(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String t = text.trim();
        List<Hit> hits = new ArrayList<>();
        for (Entry e : entries) {
            if (t.equals(e.example())) {
                hits.add(new Hit(e.pluginId(), e.intentId(), 1, 1.0, e.example()));
                continue;
            }
            if (e.length() >= 4 && t.contains(e.example())) {
                double score = Math.min(0.9, 0.80 + 0.02 * (e.length() - 4));
                hits.add(new Hit(e.pluginId(), e.intentId(), 2, score, e.example()));
            }
        }
        // 每个插件只留最高分
        List<Hit> best = new ArrayList<>();
        for (Hit h : hits) {
            Hit existing = null;
            for (Hit b : best) {
                if (b.pluginId().equals(h.pluginId())) {
                    existing = b;
                }
            }
            if (existing == null) {
                best.add(h);
            } else if (h.score() > existing.score()) {
                best.remove(existing);
                best.add(h);
            }
        }
        best.sort(Comparator.comparingDouble(Hit::score).reversed()
                .thenComparing(h -> -h.matched().length()));
        return best;
    }
}
