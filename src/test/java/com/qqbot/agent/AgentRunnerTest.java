package com.qqbot.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AgentRunnerTest {

    static class FakeChat implements ToolChat {
        final Deque<ToolChatResult> queue = new ArrayDeque<>();
        int calls = 0;

        @Override
        public ToolChatResult chat(List<Map<String, Object>> messages,
                                   List<Map<String, Object>> tools, long qqId) {
            calls++;
            return queue.poll();
        }
    }

    static class FakeTool implements Tool {
        boolean invoked;
        String lastArg;

        @Override
        public String name() {
            return "draw_picture";
        }

        @Override
        public String description() {
            return "画";
        }

        @Override
        public Map<String, Object> parameters() {
            return Map.of("type", "object");
        }

        @Override
        public ToolResult invoke(Map<String, Object> args, ToolContext ctx) {
            invoked = true;
            lastArg = String.valueOf(args.get("scene"));
            return ToolResult.ok("已发送：蛋糕");
        }
    }

    private AgentRunner runner(FakeChat chat, Tool tool) {
        return new AgentRunner(chat, new ToolRegistry(List.of(tool)), new ObjectMapper());
    }

    private ToolContext ctx() {
        return new ToolContext(1, 444119999L, "给我画个蛋糕", "text");
    }

    @Test
    void executesToolThenUsesFinalText() {
        FakeChat chat = new FakeChat();
        chat.queue.add(new ToolChatResult("", List.of(
                new ToolCall("call_1", "draw_picture", "{\"scene\":\"cake\"}")), 10, 5));
        chat.queue.add(new ToolChatResult("画好啦", List.of(), 10, 5));
        FakeTool tool = new FakeTool();

        AgentRunner.Outcome out = runner(chat, tool).run(new ArrayList<>(), ctx(), 1L);

        assertEquals("画好啦", out.text());
        assertTrue(tool.invoked);
        assertEquals("cake", tool.lastArg);
        assertEquals(List.of("draw_picture"), out.calls());
        assertEquals(2, chat.calls);
    }

    @Test
    void contentAlongsideToolSkipsSecondRound() {
        FakeChat chat = new FakeChat();
        chat.queue.add(new ToolChatResult("喏，给你。", List.of(
                new ToolCall("call_2", "draw_picture", "{\"scene\":\"heart\"}")), 10, 5));
        FakeTool tool = new FakeTool();

        AgentRunner.Outcome out = runner(chat, tool).run(new ArrayList<>(), ctx(), 1L);

        assertEquals("喏，给你。", out.text());
        assertEquals(1, chat.calls, "正文和工具一起给时不该再请求一轮");
        assertTrue(tool.invoked);
    }

    @Test
    void unknownToolDoesNotCrash() {
        FakeChat chat = new FakeChat();
        chat.queue.add(new ToolChatResult("", List.of(
                new ToolCall("call_3", "nope", "{}")), 10, 5));
        chat.queue.add(new ToolChatResult("那算了", List.of(), 10, 5));

        AgentRunner.Outcome out = runner(chat, new FakeTool()).run(new ArrayList<>(), ctx(), 1L);
        assertEquals("那算了", out.text());
    }
}
