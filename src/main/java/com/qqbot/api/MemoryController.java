package com.qqbot.api;

import com.qqbot.memory.Fact;
import com.qqbot.memory.FactStore;
import com.qqbot.memory.MemoryExtractor;
import com.qqbot.memory.SummaryStore;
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
    private final SummaryStore summaries;
    private final MemoryExtractor extractor;

    public MemoryController(FactStore facts, SummaryStore summaries, MemoryExtractor extractor) {
        this.facts = facts;
        this.summaries = summaries;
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
    public Map<String, Object> extract(@RequestParam long qqId,
                                       @RequestParam(defaultValue = "false") boolean full) {
        int written = extractor.extract(qqId, LocalDateTime.now(), full);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("qqId", qqId);
        body.put("written", written);
        body.put("active", facts.countActive(qqId));
        return body;
    }

    @GetMapping("/summaries")
    public Map<String, Object> summaries(@RequestParam long qqId,
                                         @RequestParam(defaultValue = "7") int limit) {
        var list = summaries.recent(qqId, limit);
        var items = new java.util.ArrayList<Map<String, String>>();
        for (String[] row : list) {
            items.add(Map.of("date", row[0], "text", row[1]));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("qqId", qqId);
        body.put("count", items.size());
        body.put("summaries", items);
        return body;
    }
}
