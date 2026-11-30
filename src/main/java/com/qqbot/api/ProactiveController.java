package com.qqbot.api;

import com.qqbot.proactive.Followup;
import com.qqbot.plugin.PluginGateway;
import com.qqbot.plugin.registry.InstalledPlugin;
import com.qqbot.plugin.registry.PluginRegistry;
import com.qqbot.proactive.ProactiveComposer;
import com.qqbot.proactive.ProactiveService;
import com.qqbot.proactive.ProactiveState;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 主动消息状态与调试接口（M5） */
@RestController
@RequestMapping("/api/proactive")
public class ProactiveController {

    private final ProactiveService service;
    private final PluginGateway pluginGateway;
    private final PluginRegistry pluginRegistry;
    private final ProactiveComposer composer;

    public ProactiveController(ProactiveService service, PluginGateway pluginGateway,
                               PluginRegistry pluginRegistry, ProactiveComposer composer) {
        this.service = service;
        this.pluginGateway = pluginGateway;
        this.pluginRegistry = pluginRegistry;
        this.composer = composer;
    }

    /** 调试用：立刻让某个插件的 proactive action 走一次主动媒体链路。 */
    @PostMapping("/plugin/test")
    public Map<String, Object> pluginTest(@RequestParam long qqId,
                                          @RequestParam String pluginId,
                                          @RequestParam(defaultValue = "1") long botId,
                                          @RequestParam(required = false) String occasion,
                                          @RequestParam(required = false) String lead) {
        InstalledPlugin p = pluginRegistry.find(pluginId);
        if (p == null || p.manifest() == null) {
            return Map.of("ok", false, "message", "插件未安装");
        }
        if (!p.manifest().supportsProactive()) {
            return Map.of("ok", false, "message", "插件没有声明 proactive");
        }
        String action = p.manifest().proactive().action();
        Map<String, String> params = new LinkedHashMap<>();
        if ((lead == null || lead.isBlank()) && occasion != null && !occasion.isBlank()) {
            lead = composer.composeSongIntro(qqId, occasion);
        }
        if (lead != null && !lead.isBlank()) {
            params.put("lead", lead);
        }
        if (occasion != null && !occasion.isBlank()) {
            params.put("occasion", occasion);
        }
        if ("birthday".equals(occasion)) {
            params.put("song_hint", "生日快乐");
        }
        boolean sent = pluginGateway.invokeProactive(botId, qqId, p, action, params);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", sent);
        body.put("pluginId", pluginId);
        body.put("action", action);
        return body;
    }

    @GetMapping("/state")
    public Map<String, Object> state(@RequestParam long qqId) {
        ProactiveState st = service.state(qqId);
        List<Followup> followups = service.openFollowups(qqId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("qqId", qqId);
        body.put("suspended", st.suspended());
        body.put("unansweredCount", st.unansweredCount());
        body.put("grievanceLevel", st.grievanceLevel());
        body.put("teaseNext", st.teaseNext());
        body.put("lastUserAt", st.lastUserAt());
        body.put("lastProactiveAt", st.lastProactiveAt());
        body.put("followups", followups);
        return body;
    }

    /** 调试用：清空演示数据 */
    @PostMapping("/reset")
    public Map<String, Object> reset(@RequestParam long qqId) {
        service.reset(qqId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("qqId", qqId);
        body.put("reset", true);
        return body;
    }

    /** 调试用：手动登记一条跟进（hours 表示几小时后到期） */
    @PostMapping("/followup")
    public Map<String, Object> followup(@RequestParam long qqId,
                                        @RequestParam(defaultValue = "感冒") String topic,
                                        @RequestParam(defaultValue = "2") int hours) {
        service.forceFollowup(qqId, topic, hours);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("qqId", qqId);
        body.put("topic", topic);
        body.put("hours", hours);
        return body;
    }

    /** 调试用：立刻进入停止打扰状态 */
    @PostMapping("/suspend")
    public Map<String, Object> suspend(@RequestParam long qqId) {
        service.forceSuspend(qqId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("qqId", qqId);
        body.put("suspended", true);
        return body;
    }

    /**
     * 立即发一条主动消息，忽略静默时段与频率限制（调试用）。
     * type=followup（默认）或 nudge
     */
    @PostMapping("/trigger")
    public Map<String, Object> trigger(@RequestParam long qqId,
                                       @RequestParam(defaultValue = "followup") String type) {
        String content = service.forceSend(qqId, type);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("qqId", qqId);
        body.put("sent", content != null);
        body.put("content", content);
        return body;
    }
}
