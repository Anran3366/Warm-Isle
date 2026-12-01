package com.qqbot.emoji;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EmojiPickerKeywordTest {

    @Test
    void imageCaptionIsNotARequest() {
        String caption = "【图片】（用户发来图片：这是一张表情包：白色小人举着一颗大红心，下方文字是「給妳，我的小心心」）";
        assertNull(EmojiPicker.requestKeyword(caption), "图片字幕不该被当成点名要表情");
    }

    @Test
    void voiceTranscriptIsNotARequest() {
        String voice = "（对方发来语音说：给我来个哭的表情）";
        assertNull(EmojiPicker.requestKeyword(voice), "语音转写是系统拼的，不算点单");
    }

    @Test
    void explicitRequestStillWorks() {
        assertEquals("雪山", EmojiPicker.requestKeyword("发张雪山表情包"));
        assertEquals("抱抱", EmojiPicker.requestKeyword("今天好累啊，来张抱抱表情"));
    }

    @Test
    void genericWordsAreIgnored() {
        assertNull(EmojiPicker.requestKeyword("来个可爱的表情"));
        assertNull(EmojiPicker.requestKeyword("有没有那种表情包"));
    }

    @Test
    void punctuationIsNotAKeyword() {
        assertNull(EmojiPicker.requestKeyword("他说：发个「哭」表情"));
    }

    @Test
    void sentenceMentioningTheWordOnly() {
        assertNull(EmojiPicker.requestKeyword("今天心情不好"));
        assertNull(EmojiPicker.requestKeyword("这张表情包挺好笑"));
    }
}
