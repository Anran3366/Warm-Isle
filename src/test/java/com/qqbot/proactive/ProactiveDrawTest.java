package com.qqbot.proactive;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProactiveDrawTest {

    @Test
    void detectsDrawingClaims() {
        assertTrue(ProactiveService.mentionsDrawing("我给你画了一张图，看看"));
        assertTrue(ProactiveService.mentionsDrawing("刚画好一张，发你"));
    }

    @Test
    void ignoresUnrelated() {
        assertFalse(ProactiveService.mentionsDrawing("我在计划周末去哪"));
        assertFalse(ProactiveService.mentionsDrawing("今天好累"));
        assertFalse(ProactiveService.mentionsDrawing(null));
    }
}
