package com.qqbot.knowledge;

import com.qqbot.llm.DeepSeekClient;
import com.qqbot.llm.LlmResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 知识库：上传、清洗入库、自动分类 */
@Service
public class KnowledgeService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeService.class);
    private static final long MAX_BYTES = 30L * 1024 * 1024;

    private final KnowledgeStore store;
    private final DeepSeekClient llm;
    private final Path uploadDir = Path.of("data", "knowledge", "uploads");

    public KnowledgeService(KnowledgeStore store, DeepSeekClient llm) {
        this.store = store;
        this.llm = llm;
        try {
            Files.createDirectories(uploadDir);
        } catch (IOException e) {
            log.warn("创建知识库目录失败: {}", e.getMessage());
        }
    }

    /** 上传：落盘 + 入队，真正的清洗由定时任务或手动触发 */
    public Map<String, Object> upload(MultipartFile file, String category) throws Exception {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("文件为空");
        }
        String name = file.getOriginalFilename() == null ? "unknown.txt" : file.getOriginalFilename();
        String lower = name.toLowerCase();
        if (!(lower.endsWith(".md") || lower.endsWith(".txt") || lower.endsWith(".docx") || lower.endsWith(".markdown"))) {
            throw new IllegalArgumentException("仅支持 .md / .txt / .docx");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new IllegalArgumentException("文件超过 30MB");
        }
        String ext = lower.substring(lower.lastIndexOf('.'));
        String stored = UUID.randomUUID().toString().replace("-", "") + ext;
        Files.createDirectories(uploadDir);
        file.transferTo(uploadDir.resolve(stored).toAbsolutePath());
        long id = store.insertDoc(name, stored, file.getSize(), category);
        log.info("知识库上传: id={} file={} size={} category={}", id, name, file.getSize(), category);
        return Map.of("id", id, "filename", name, "status", "pending");
    }

    /**
     * 处理待入库文件。
     * @param windowed true 时只在 00:00–06:00 之间处理（定时任务用）
     */
    public Map<String, Object> processPending(boolean windowed) {
        int done = 0;
        int failed = 0;
        int skipped = 0;
        try {
            List<Map<String, Object>> docs = store.pendingDocs(50);
            for (Map<String, Object> doc : docs) {
                if (windowed && !inWindow()) {
                    skipped++;
                    continue;
                }
                long id = ((Number) doc.get("id")).longValue();
                try {
                    processOne(doc);
                    done++;
                } catch (Exception e) {
                    failed++;
                    log.warn("处理失败 id={}: {}", id, e.getMessage());
                    try {
                        store.updateStatus(id, "failed", truncate(e.getMessage()), 0);
                    } catch (Exception ignored) {
                        // 状态更新失败不阻断其他文件
                    }
                }
            }
        } catch (Exception e) {
            log.error("处理队列失败", e);
        }
        return Map.of("processed", done, "failed", failed, "skipped", skipped);
    }

    private void processOne(Map<String, Object> doc) throws Exception {
        long id = ((Number) doc.get("id")).longValue();
        String filename = String.valueOf(doc.get("filename"));
        String category = String.valueOf(doc.get("category"));
        String storedName = String.valueOf(doc.get("storedName"));
        if (storedName.isBlank() || "null".equals(storedName)) {
            throw new IllegalStateException("找不到原始文件记录（stored_name 为空）");
        }
        Path file = uploadDir.resolve(storedName);
        if (!Files.exists(file)) {
            throw new IllegalStateException("原始文件不存在: " + file.getFileName());
        }

        byte[] bytes = Files.readAllBytes(file);
        String raw = DocTextExtractor.extract(filename, bytes);
        String cleaned = TextCleaner.clean(raw);
        if (cleaned.isBlank()) {
            throw new IllegalStateException("清洗后没有有效文本");
        }
        List<TextCleaner.Piece> pieces = TextCleaner.split(cleaned);
        if (pieces.isEmpty()) {
            throw new IllegalStateException("没有切出任何片段");
        }

        String finalCategory = resolveCategory(category, cleaned);
        store.clearChunks(id);
        int count = 0;
        for (TextCleaner.Piece p : pieces) {
            if (p.text().isBlank()) {
                continue;
            }
            store.insertChunk(id, finalCategory, p.kind(), p.text());
            count++;
        }
        store.setCategory(id, finalCategory);
        store.updateStatus(id, "done", null, count);
        log.info("知识库入库: id={} file={} category={} chunks={}", id, filename, finalCategory, count);
    }

    /** category=auto 时用模型判断，失败回退「日常」 */
    private String resolveCategory(String category, String text) {
        if (category != null && !category.isBlank() && !"auto".equals(category)) {
            return category;
        }
        List<String> cats;
        try {
            cats = store.categories();
        } catch (Exception e) {
            cats = List.of("日常");
        }
        try {
            String sample = text.length() > 1500 ? text.substring(0, 1500) : text;
            List<Map<String, String>> messages = new ArrayList<>();
            messages.add(Map.of("role", "system", "content",
                    "你是文本分类器。把用户给的文本归类到以下类别之一：" + String.join("、", cats)
                            + "。只输出类别名，不要解释。"));
            messages.add(Map.of("role", "user", "content", sample));
            LlmResult r = llm.chat(messages, 0.1, 8);
            String out = r.content() == null ? "" : r.content().trim();
            for (String c : cats) {
                if (out.contains(c)) {
                    return c;
                }
            }
        } catch (Exception e) {
            log.warn("自动分类失败，回退日常: {}", e.getMessage());
        }
        return "日常";
    }

    private boolean inWindow() {
        int h = LocalTime.now().getHour();
        return h >= 0 && h < 6;
    }

    private String truncate(String s) {
        if (s == null) {
            return "未知错误";
        }
        return s.length() > 300 ? s.substring(0, 300) : s;
    }
}
