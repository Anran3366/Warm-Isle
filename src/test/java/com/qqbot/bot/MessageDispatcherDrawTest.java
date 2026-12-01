package com.qqbot.bot;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MessageDispatcherDrawTest {

    @Test
    void detectsExplicitDrawRequests() {
        assertTrue(MessageDispatcher.looksLikeDrawRequest("给我画个蛋糕"));
        assertTrue(MessageDispatcher.looksLikeDrawRequest("画一张猫"));
        assertTrue(MessageDispatcher.looksLikeDrawRequest("你会画吗"));
        assertTrue(MessageDispatcher.looksLikeDrawRequest("帮我画一下吧"));
        assertTrue(MessageDispatcher.looksLikeDrawRequest("来画一只小猫"));
    }

    @Test
    void ignoresNonDrawMentions() {
        assertFalse(MessageDispatcher.looksLikeDrawRequest("今天好累"));
        assertFalse(MessageDispatcher.looksLikeDrawRequest("这部动画好看"));
        assertFalse(MessageDispatcher.looksLikeDrawRequest("我计划明天出门"));
        assertFalse(MessageDispatcher.looksLikeDrawRequest(""));
    }

    @Test
    void spotsRefusals() {
        assertTrue(MessageDispatcher.refusesDrawing("我画不了那么复杂"));
        assertTrue(MessageDispatcher.refusesDrawing("这个我不会画"));
        assertFalse(MessageDispatcher.refusesDrawing("我给你画一张，等我一下"));
    }
}
