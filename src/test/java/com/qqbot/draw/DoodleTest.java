package com.qqbot.draw;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class DoodleTest {

    @Test
    void rendersEveryScene() throws Exception {
        Path out = Path.of("target/doodle-samples");
        Files.createDirectories(out);
        for (DrawScene scene : DrawScene.values()) {
            byte[] png = Doodle.render(scene, 42);
            assertTrue(png.length > 8_000, scene + " 图太小，可能没画出来");
            assertEquals((byte) 0x89, png[0], "不是 PNG");
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(png));
            assertEquals(768, img.getWidth());
            assertEquals(768, img.getHeight());
            Files.write(out.resolve(scene.name() + ".png"), png);
        }
    }

    @Test
    void sameSeedSameImage() throws Exception {
        byte[] a = Doodle.render(DrawScene.HEART, 7);
        byte[] b = Doodle.render(DrawScene.HEART, 7);
        assertArrayEquals(a, b);
    }

    @Test
    void sceneFallsBackDeterministically() {
        assertEquals(DrawScene.of("雨夜"), DrawScene.of("雨夜"));
    }

    @Test
    void mapsKeywords() {
        assertEquals(DrawScene.RAINY_CAT, DrawScene.of("雨夜等车"));
        assertEquals(DrawScene.HEART, DrawScene.of("送你一颗小心心"));
        assertEquals(DrawScene.CAKE, DrawScene.of("生日蛋糕"));
        assertEquals(DrawScene.FLOWER, DrawScene.of("画朵花"));
        assertEquals(DrawScene.MOON, DrawScene.of("晚安月亮"));
        assertEquals(DrawScene.COFFEE, DrawScene.of("来杯咖啡"));
    }
}
