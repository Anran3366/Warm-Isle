package com.qqbot.agent.tools;

import com.qqbot.agent.Tool;
import com.qqbot.agent.ToolContext;
import com.qqbot.agent.ToolResult;
import com.qqbot.bot.OneBotClient;
import com.qqbot.bot.OneBotRegistry;
import com.qqbot.draw.DrawScene;
import com.qqbot.draw.DrawService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** 画画：同步渲染并发出去，模型拿到"已发送"再收尾 */
@Component
public class DrawTool implements Tool {

    private final DrawService draw;
    private final OneBotRegistry registry;

    public DrawTool(DrawService draw, OneBotRegistry registry) {
        this.draw = draw;
        this.registry = registry;
    }

    @Override
    public String name() {
        return "draw_picture";
    }

    @Override
    public String description() {
        return "画一张简单的小涂鸦并立刻发给用户。只会这几种：rainy_cat（雨夜等车的猫）、"
                + "heart（一颗心）、cake（蛋糕）、flower（花）、moon（月亮和猫）、coffee（咖啡）。"
                + "用户要复杂画面时挑最接近的一种，不要拒绝。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of("scene", Map.of(
                        "type", "string",
                        "description", "画哪一种",
                        "enum", List.of("rainy_cat", "heart", "cake", "flower", "moon", "coffee"))),
                "required", List.of("scene"));
    }

    @Override
    public ToolResult invoke(Map<String, Object> args, ToolContext ctx) {
        OneBotClient client = registry.get(ctx.botId());
        if (client == null || !client.isConnected()) {
            return ToolResult.fail("机器人没连上，暂时发不了图");
        }
        DrawScene scene = DrawScene.of(String.valueOf(args.getOrDefault("scene", "")));
        boolean ok = draw.drawNow(ctx.userId(), scene, client);
        return ok ? ToolResult.ok("已发送一张「" + scene.label() + "」的涂鸦")
                : ToolResult.fail("今天画得太多或渲染失败，没发出去");
    }
}
