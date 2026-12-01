package com.qqbot.chat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ReplyMarkersDrawTest {

    @Test
    void parsesDrawMarker() {
        ReplyMarkers.Parsed p = ReplyMarkers.parse("好呀，我给你画一张，等我一下。[[画:雨夜]]");
        assertEquals("好呀，我给你画一张，等我一下。", p.text());
        assertEquals("雨夜", p.drawIntent());
    }

    @Test
    void drawMarkerIsStrippedFromHistory() {
        assertEquals("画好啦", ReplyMarkers.strip("画好啦[[画:心]]"));
        assertNull(ReplyMarkers.parse("今天天气不错").drawIntent());
    }
}
