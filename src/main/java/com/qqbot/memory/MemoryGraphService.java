package com.qqbot.memory;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 记忆星图的数据层：把记忆摊成「点 + 边」。
 *
 * <p>借鉴 memory-star / meow-constellation 的思路，但不照抄它们的边算法：
 * 那边的边靠中文双字重叠（没有 embedding 时的替代品），这里优先用已有的
 * {@code memory_vectors} 余弦，结构关系（同 subject、同 key 主题）兜底。
 *
 * <p>边的三种来源：
 * <ul>
 *   <li>subject：同一个人的记忆连到该人的「锚点」（最重要的一条），w 固定 0.45；</li>
 *   <li>vector：余弦 ≥0.55 的前 3 条，w=余弦；</li>
 *   <li>topic：baseKey 相同的不同记录（发生过两次同一件事），w 0.6。</li>
 * </ul>
 *
 * <p>只读不写，供 {@code GET /api/memories/graph} 使用。
 */
@Service
public class MemoryGraphService {

    private static final Logger log = LoggerFactory.getLogger(MemoryGraphService.class);

    /** 向量连边的阈值：低于这个值的两句话基本没关系，连起来只会糊成一团。 */
    private static final double VECTOR_MIN = 0.55;
    private static final int VECTOR_TOP = 3;
    private static final int SUBJECT_EDGE_MAX = 8;

    private final MemoryStore store;
    private final MemoryVectorService vectors;

    public MemoryGraphService(MemoryStore store, MemoryVectorService vectors) {
        this.store = store;
        this.vectors = vectors;
    }

    public Map<String, Object> graph(long qqId, boolean includeArchived) {
        List<Memory> memories = includeArchived ? store.all(qqId) : store.active(qqId);
        LocalDateTime now = LocalDateTime.now();

        List<Map<String, Object>> nodes = new ArrayList<>(memories.size());
        Map<Long, Double> strengthById = new HashMap<>();
        int fading = 0;
        Map<String, Integer> byType = new LinkedHashMap<>();
        for (Memory m : memories) {
            double strength = m.pinned() ? 1.0 : MemoryStrength.effective(m, now);
            strengthById.put(m.id(), strength);
            if (!m.pinned() && MemoryStrength.fading(strength) && "active".equals(m.status())) {
                fading++;
            }
            byType.merge(m.type() == null ? "profile" : m.type(), 1, Integer::sum);
            nodes.add(node(m, strength));
        }

        List<Map<String, Object>> edges = edges(memories, strengthById);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("total", memories.size());
        meta.put("fading", fading);
        meta.put("pinned", memories.stream().filter(Memory::pinned).count());
        meta.put("byType", byType);
        meta.put("edges", edges.size());
        meta.put("generatedAt", System.currentTimeMillis());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("nodes", nodes);
        body.put("edges", edges);
        body.put("meta", meta);
        body.put("layers", layers());
        return body;
    }

    /** 前端图例：层 → 名字/颜色/环半径，保持和画布一致。 */
    public static List<Map<String, Object>> layers() {
        List<Map<String, Object>> out = new ArrayList<>();
        out.add(layer("relation", "你们之间", "#ff8fb8", 1.0));
        out.add(layer("profile", "关于对方", "#7ee8fa", 1.7));
        out.add(layer("event", "最近发生", "#9dffc9", 2.4));
        out.add(layer("world", "设定", "#c9a7ff", 3.1));
        return out;
    }

    private static Map<String, Object> layer(String type, String label, String color, double ring) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type);
        m.put("label", label);
        m.put("color", color);
        m.put("ring", ring);
        return m;
    }

    private Map<String, Object> node(Memory m, double strength) {
        Map<String, Object> n = new LinkedHashMap<>();
        n.put("id", String.valueOf(m.id()));
        n.put("type", m.type());
        n.put("subject", m.subject());
        n.put("key", m.baseKey());
        n.put("value", m.value());
        n.put("importance", m.importance());
        n.put("confidence", m.confidence());
        n.put("emotion", m.emotion());
        n.put("strength", round(strength));
        n.put("pinned", m.pinned());
        n.put("status", m.status());
        n.put("recallCount", m.recallCount());
        n.put("firstSeen", m.firstSeen());
        n.put("lastConfirmed", m.lastConfirmed());
        n.put("fading", !m.pinned() && MemoryStrength.fading(strength));
        n.put("recurMd", m.recurMd());
        return n;
    }

    private List<Map<String, Object>> edges(List<Memory> memories, Map<Long, Double> strengthById) {
        List<Map<String, Object>> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Map<Long, Memory> byId = new HashMap<>();
        for (Memory m : memories) {
            byId.put(m.id(), m);
        }

        // 1) 同 subject → 连到该 subject 的锚点（最重要 / 最强的一条）
        Map<String, List<Memory>> bySubject = new HashMap<>();
        for (Memory m : memories) {
            bySubject.computeIfAbsent(m.subject() == null ? "user" : m.subject(), k -> new ArrayList<>()).add(m);
        }
        for (List<Memory> group : bySubject.values()) {
            if (group.size() < 2) {
                continue;
            }
            Memory anchor = group.stream()
                    .max(Comparator.comparingDouble(m -> strengthById.getOrDefault(m.id(), 0.0)
                            + 0.3 * m.importance()))
                    .orElse(group.get(0));
            int added = 0;
            for (Memory m : group) {
                if (m.id() == anchor.id()) {
                    continue;
                }
                if (add(out, seen, m.id(), anchor.id(), 0.45, "subject")) {
                    added++;
                }
                if (added >= SUBJECT_EDGE_MAX) {
                    break;
                }
            }
        }

        // 2) baseKey 相同的记录：同一件事发生过不止一次
        Map<String, List<Memory>> byKey = new HashMap<>();
        for (Memory m : memories) {
            if (m.baseKey() != null && !m.baseKey().isBlank()) {
                byKey.computeIfAbsent(m.baseKey(), k -> new ArrayList<>()).add(m);
            }
        }
        for (List<Memory> group : byKey.values()) {
            for (int i = 1; i < group.size() && i <= 4; i++) {
                add(out, seen, group.get(0).id(), group.get(i).id(), 0.6, "topic");
            }
        }

        // 3) 向量近邻：语义相关但字面不同的记忆
        Map<Long, float[]> vecs;
        try {
            vecs = vectors == null ? Map.of() : vectors.vectorsOf(memories.isEmpty() ? 0 : memories.get(0).qqId());
        } catch (Exception e) {
            log.debug("向量不可用，星图只连结构边: {}", e.getMessage());
            vecs = Map.of();
        }
        if (vecs.size() > 1) {
            for (Memory m : memories) {
                float[] a = vecs.get(m.id());
                if (a == null) {
                    continue;
                }
                List<double[]> scored = new ArrayList<>();
                for (Memory other : memories) {
                    if (other.id() == m.id()) {
                        continue;
                    }
                    float[] b = vecs.get(other.id());
                    if (b == null) {
                        continue;
                    }
                    double cos = MemoryVectorService.cosine(a, b);
                    if (cos >= VECTOR_MIN) {
                        scored.add(new double[]{cos, other.id()});
                    }
                }
                scored.sort((x, y) -> Double.compare(y[0], x[0]));
                for (int i = 0; i < Math.min(VECTOR_TOP, scored.size()); i++) {
                    add(out, seen, m.id(), (long) scored.get(i)[1], round(scored.get(i)[0]), "vector");
                }
            }
        }
        return out;
    }

    private static boolean add(List<Map<String, Object>> out, Set<String> seen,
                               long a, long b, double w, String kind) {
        long lo = Math.min(a, b);
        long hi = Math.max(a, b);
        String key = lo + "-" + hi;
        if (!seen.add(key)) {
            return false;
        }
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("a", String.valueOf(lo));
        e.put("b", String.valueOf(hi));
        e.put("w", round(w));
        e.put("kind", kind);
        out.add(e);
        return true;
    }

    private static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
