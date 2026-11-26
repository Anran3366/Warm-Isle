package com.qqbot.proactive;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProactiveGuardTest {

    @Test
    void rejectsReplyStyleOpeners() {
        assertTrue(ProactiveGuard.badOpener("真的嘛，那我现在给你弄一张看看。"));
        assertTrue(ProactiveGuard.badOpener("是啊，我也觉得。"));
        assertTrue(ProactiveGuard.badOpener("嗯，在呢。"));
        assertFalse(ProactiveGuard.badOpener("刚泡了杯热豆浆，手都暖过来了。"));
        assertFalse(ProactiveGuard.badOpener("今天路过一家店，想起你说想吃火锅。"));
    }

    @Test
    void rejectsMediaPromiseWithoutImage() {
        assertTrue(ProactiveGuard.mediaPromise("刚才翻相册翻到一张挺好看的图，想发你看看。"));
        assertTrue(ProactiveGuard.mediaPromise("那个表情包我这就给你弄一张。"));
        assertFalse(ProactiveGuard.mediaPromise("画好了，你看这个图行不行。"),
                "说画图会走画画流程，真的配图，不算空头承诺");
        assertFalse(ProactiveGuard.mediaPromise("今天路过一家店，想起你说想吃火锅。"));
    }

    @Test
    void combinesBothChecks() {
        assertTrue(ProactiveGuard.bad("真的嘛，那我现在给你弄一张看看。"));
        assertFalse(ProactiveGuard.bad("刚看到楼下桂花开了，香得有点过分。"));
    }
}
