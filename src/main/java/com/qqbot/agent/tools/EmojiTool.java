package com.qqbot.agent.tools;

import com.qqbot.agent.Tool;
import com.qqbot.agent.ToolContext;
import com.qqbot.agent.ToolResult;
import com.qqbot.bot.OneBotClient;
import com.qqbot.bot.OneBotRegistry;
import com.qqbot.emoji.ChatEmojiReplier;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 发表情包：模型给出简短意图，从表情库里挑一张发出去 */
@Component
public class EmojiTool implements Tool {

    private final ChatEmojiReplier emoji;
    private final OneBotRegistry registry;

    public EmojiTool(ChatEmojiReplier emoji, OneBotRegistry registry) {
        this.emoji = emoji;
        this.registry = registry;
    }

    @Override
    public String name() {
        return "send_emoji";
    }

    @Override
    public String description() {
        return "从表情库里挑一张表情包发给用户。intent 写一句简短意图，例如「想抱抱」「无语」「晚安」。"
                + "不要每条都发——只在真的贴切、这一句需要的时候偶尔发一张。"
                + "本地表情库很小；用户点名要某个具体梗图时，改用 find_meme。";
    }

    @Override
    public Map<String, Object> parameters() {
        Map<String, Object> intent = new LinkedHashMap<>();
        intent.put("type", "string");
        intent.put("description", "这张表情想表达什么，越短越好");
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("intent", intent);
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", props);
        schema.put("required", java.util.List.of("intent"));
        return schema;
    }

    @Override
    public ToolResult invoke(Map<String, Object> args, ToolContext ctx) {
        OneBotClient client = registry.get(ctx.botId());
        if (client == null || !client.isConnected()) {
            return ToolResult.fail("机器人没连上，发不了表情");
        }
        String intent = String.valueOf(args.getOrDefault("intent", "")).trim();
        if (intent.isEmpty()) {
            return ToolResult.fail("没有给意图");
        }
        boolean ok = emoji.sendChosen(ctx.userId(), intent, client);
        return ok ? ToolResult.ok("已发送一张表情包") : ToolResult.fail("表情库里没有合适的，没发");
    }
}
