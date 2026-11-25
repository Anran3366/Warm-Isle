package com.qqbot.agent.tools;

import com.qqbot.agent.Tool;
import com.qqbot.agent.ToolContext;
import com.qqbot.agent.ToolResult;
import com.qqbot.bot.OneBotClient;
import com.qqbot.bot.OneBotRegistry;
import com.qqbot.meme.MemeService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 去网上找一张特定梗图/表情包：慢，但能拿到本地库里没有的 */
@Component
public class MemeTool implements Tool {

    private final MemeService meme;
    private final OneBotRegistry registry;

    public MemeTool(MemeService meme, OneBotRegistry registry) {
        this.meme = meme;
        this.registry = registry;
    }

    @Override
    public String name() {
        return "find_meme";
    }

    @Override
    public String description() {
        return "去网上搜一张特定的表情包/梗图发给用户，需要几秒。keyword 写具体一点（如「哭哭」「无语」「晚安」）。"
                + "找不到就如实说没找到，不要假装。只有当用户明确要某个表情包、且本地表情库里没有时才用。";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> keyword = new LinkedHashMap<>();
        keyword.put("type", "string");
        keyword.put("description", "想找的表情包关键词");
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("keyword", keyword);
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", props);
        schema.put("required", java.util.List.of("keyword"));
        return schema;
    }

    @Override
    public ToolResult invoke(Map<String, Object> args, ToolContext ctx) {
        OneBotClient client = registry.get(ctx.botId());
        if (client == null || !client.isConnected()) {
            return ToolResult.fail("机器人没连上");
        }
        String keyword = String.valueOf(args.getOrDefault("keyword", "")).trim();
        if (keyword.isEmpty()) {
            return ToolResult.fail("没有关键词");
        }
        boolean ok = meme.sendByKeyword(ctx.userId(), keyword, client);
        return ok ? ToolResult.ok("已在网上找到并发送一张「" + keyword + "」表情包")
                : ToolResult.fail("网上也没找到「" + keyword + "」的合适图片");
    }
}
