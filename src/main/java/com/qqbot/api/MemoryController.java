package com.qqbot.api;

import com.qqbot.memory.Fact;
import com.qqbot.memory.FactStore;
import com.qqbot.memory.MemoryExtractor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 记忆相关接口：查看事实卡、手动触发抽取。
 * M3a 会在此基础上补齐契约里的 /api/facts、/api/memory/extract 完整形态。
 */
@RestController
@RequestMapping("/api")
public class MemoryController {

    private final FactStore facts;
    private final MemoryExtractor extractor;

    public MemoryController(FactStore facts, MemoryExtractor extractor) {
        this.facts = facts;
        this.extractor = extractor;
    }

    @GetMapping("/facts")
    public Map<String, Object> facts(@RequestParam long qqId,
                                     @RequestParam(defaultValue = "all") String status) {
        List<Fact> list = switch (status) {
            case "active" -> facts.active(qqId);
            case "pending" -> facts.pending(qqId);
            default -> facts.all(qqId);
        };
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("qqId", qqId);
        body.put("count", list.size());
        body.put("facts", list);
        return body;
    }

    @PostMapping("/memory/extract")
    public Map<String, Object> extract(@RequestParam long qqId) {
        int written = extractor.extract(qqId, LocalDateTime.now());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("qqId", qqId);
        body.put("written", written);
        body.put("active", facts.countActive(qqId));
        return body;
    }
}
