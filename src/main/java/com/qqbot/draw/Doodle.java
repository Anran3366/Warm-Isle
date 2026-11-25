package com.qqbot.draw;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.MultipleGradientPaint;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 小满的涂鸦画板：纯 Java2D，零依赖、零 API、毫秒级出图。
 *
 * <p>画风是刻意"手绘"的：纸张颗粒、抖动的墨线、柔和的色块。
 * 能力有限——只有 {@link DrawScene} 里那几种，复杂画面画不了。</p>
 */
public final class Doodle {

    private static final int W = 768;
    private static final int H = 768;
    private static final int SS = 2;

    private static final Color INK = new Color(78, 62, 56);
    private static final Color PAPER = new Color(250, 246, 237);
    private static final Color CREAM = new Color(247, 224, 196);
    private static final Color CORAL = new Color(226, 122, 104);
    private static final Color PEACH = new Color(244, 184, 158);
    private static final Color GOLD = new Color(242, 198, 120);
    private static final Color SAGE = new Color(168, 196, 168);
    private static final Color PLUM = new Color(206, 158, 172);
    private static final Color WHITE = new Color(255, 252, 246);
    private static final Color SAND = new Color(232, 208, 178);

    private Doodle() {
    }

    /** 画一张，返回 PNG 字节 */
    public static byte[] render(DrawScene scene, long seed) throws IOException {
        Random rnd = new Random(seed);
        BufferedImage img = new BufferedImage(W * SS, H * SS, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.scale(SS, SS);

        switch (scene) {
            case RAINY_CAT -> rainyCat(g, rnd);
            case HEART -> heart(g, rnd);
            case CAKE -> cake(g, rnd);
            case FLOWER -> flower(g, rnd);
            case MOON -> moon(g, rnd);
            case COFFEE -> coffee(g, rnd);
        }

        paper(g, rnd);
        vignette(g);
        g.dispose();

        BufferedImage out = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D og = out.createGraphics();
        og.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        og.drawImage(img, 0, 0, W, H, null);
        og.dispose();

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ImageIO.write(out, "png", bos);
        return bos.toByteArray();
    }

    // ---------------- 场景 ----------------

    /** 雨夜公交站，一只打伞的猫 */
    private static void rainyCat(Graphics2D g, Random rnd) {
        gradient(g, new Color(46, 54, 84), new Color(72, 82, 116));
        skyStars(g, rnd, 120, H * 0.72);
        glow(g, 596, 142, 96, GOLD, 70);
        crescent(g, 596, 142, 46, GOLD);
        rain(g, rnd, 44);

        hills(g, 600, new Color(44, 50, 72), rnd);

        // 站牌
        ink(g, pts(170, 600, 170, 420), 5, INK, 255, 1.2, rnd, false);
        handRect(g, 120, 392, 102, 32, SAND, true, rnd);
        fillEllipse(g, 160, 400, 22, 18, CORAL, 255);
        ink(g, pts(138, 408, 158, 408), 3, new Color(90, 80, 70), 255, .6, rnd, false);
        ink(g, pts(184, 408, 204, 408), 3, new Color(90, 80, 70), 255, .6, rnd, false);

        // 长椅
        handRect(g, 236, 560, 164, 14, SAND, true, rnd);
        ink(g, pts(250, 574, 250, 600), 3, INK, 255, .8, rnd, false);
        ink(g, pts(386, 574, 386, 600), 3, INK, 255, .8, rnd, false);

        umbrella(g, 540, 380, 128, CORAL, rnd);
        cat(g, 540, 486, 118, CREAM, CORAL, rnd);

        sparkle(g, 700, 300, 9, GOLD);
        sparkle(g, 96, 330, 7, GOLD);
    }

    /** 送你一颗心，小猫从后面探出来 */
    private static void heart(Graphics2D g, Random rnd) {
        gradient(g, new Color(253, 246, 236), new Color(246, 232, 214));
        glow(g, 384, 330, 250, new Color(242, 170, 160), 80);
        glow(g, 620, 180, 120, GOLD, 55);

        Path2D hp = heartPath(384, 330, 10.5, 9.5);
        g.setColor(new Color(228, 118, 106, 235));
        g.fill(hp);
        g.setColor(INK);
        g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(hp);
        fillEllipse(g, 300, 250, 68, 44, new Color(255, 214, 204, 90), 90);

        cat(g, 384, 505, 92, WHITE, PLUM, rnd);

        for (double[] s : new double[][]{{150, 200, 12}, {618, 420, 8}, {640, 560, 6}, {128, 520, 7}, {560, 150, 9}}) {
            sparkle(g, s[0], s[1], s[2], GOLD);
        }
    }

    /** 生日蛋糕和星星 */
    private static void cake(Graphics2D g, Random rnd) {
        gradient(g, new Color(253, 245, 234), new Color(246, 230, 212));
        glow(g, 384, 300, 220, new Color(250, 218, 150), 80);
        hills(g, 640, new Color(232, 216, 194), rnd);
        shadow(g, 384, 650, 180, 16, 55);

        for (double[] s : new double[][]{{150, 170, 12}, {610, 150, 10}, {660, 360, 8}, {120, 380, 7}, {520, 110, 6}}) {
            Color c = rnd.nextBoolean() ? GOLD : (rnd.nextBoolean() ? PLUM : SAGE);
            sparkle(g, s[0], s[1], s[2], c);
        }

        handEllipse(g, 210, 612, 348, 40, WHITE, true, 1.2, rnd);

        // 蛋糕体
        Path2D body = new Path2D.Double();
        body.moveTo(262, 600);
        body.lineTo(506, 600);
        body.lineTo(520, 470);
        body.lineTo(248, 470);
        body.closePath();
        g.setColor(new Color(246, 206, 162));
        g.fill(body);
        g.setColor(INK);
        g.setStroke(new BasicStroke(3.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(body);

        // 奶油
        for (int i = 0; i < 9; i++) {
            double x = 248 + i * 34;
            fillEllipse(g, x - 20, 444, 42, 42, WHITE, 255);
            g.setColor(INK);
            g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Arc2D.Double(x - 20, 444, 42, 42, 200, 140, Arc2D.OPEN));
        }

        // 蜡烛
        handRect(g, 372, 392, 24, 60, CORAL, true, rnd);
        ink(g, pts(384, 452, 384, 470), 3, INK, 255, .6, rnd, false);
        fillEllipse(g, 374, 358, 20, 34, GOLD, 255);

        for (int i = 0; i < 24; i++) {
            double x = 120 + rnd.nextDouble() * 540;
            double y = 140 + rnd.nextDouble() * 190;
            Color[] cs = {CORAL, SAGE, PLUM, GOLD};
            ink(g, pts(x, y, x + rnd.nextDouble() * 32 - 16, y + 8 + rnd.nextDouble() * 12),
                    2.6, cs[rnd.nextInt(cs.length)], 210, .5, rnd, false);
        }
    }

    /** 一朵花 */
    private static void flower(Graphics2D g, Random rnd) {
        gradient(g, new Color(250, 247, 238), new Color(238, 240, 228));
        glow(g, 384, 360, 240, new Color(246, 210, 170), 70);
        hills(g, 646, new Color(216, 224, 200), rnd);

        // 茎
        ink(g, pts(384, 630, 380, 470, 392, 400), 7, SAGE, 255, 1.4, rnd, false);
        // 叶
        for (int[] leaf : new int[][]{{364, 520, -1}, {404, 560, 1}}) {
            Path2D p = new Path2D.Double();
            p.moveTo(leaf[0], leaf[1]);
            p.quadTo(leaf[0] + leaf[2] * 62, leaf[1] - 30, leaf[0] + leaf[2] * 78, leaf[1] + 8);
            p.quadTo(leaf[0] + leaf[2] * 46, leaf[1] + 34, leaf[0], leaf[1]);
            g.setColor(new Color(178, 204, 170));
            g.fill(p);
            g.setColor(INK);
            g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(p);
        }

        // 花瓣
        for (int i = 0; i < 6; i++) {
            double a = Math.PI * 2 * i / 6;
            double px = 384 + Math.cos(a) * 62;
            double py = 392 + Math.sin(a) * 62;
            fillEllipse(g, px - 44, py - 44, 88, 88, new Color(244, 196, 186), 235);
        }
        fillEllipse(g, 348, 356, 72, 72, GOLD, 255);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2 * i / 8;
            fillEllipse(g, 384 + Math.cos(a) * 14 - 3, 392 + Math.sin(a) * 14 - 3, 6, 6, new Color(230, 170, 90), 180);
        }

        sparkle(g, 600, 220, 9, GOLD);
        sparkle(g, 170, 200, 7, GOLD);
        sparkle(g, 640, 470, 6, PLUM);
    }

    /** 月亮和看星星的猫 */
    private static void moon(Graphics2D g, Random rnd) {
        gradient(g, new Color(44, 52, 82), new Color(74, 84, 118));
        skyStars(g, rnd, 150, H * 0.7);
        glow(g, 520, 190, 130, GOLD, 60);
        crescent(g, 520, 190, 74, new Color(246, 210, 140));
        hills(g, 606, new Color(48, 54, 78), rnd);
        cat(g, 300, 500, 120, CREAM, PLUM, rnd);
        sparkle(g, 660, 330, 10, GOLD);
        sparkle(g, 140, 250, 7, GOLD);
        sparkle(g, 600, 470, 6, GOLD);

        // 云
        for (int[] c : new int[][]{{650, 420, 60}, {700, 430, 44}, {160, 420, 50}}) {
            fillEllipse(g, c[0] - c[2], c[1] - c[2] * 0.5, c[2] * 2, c[2], new Color(120, 132, 164, 120), 120);
        }
    }

    /** 一杯热咖啡 */
    private static void coffee(Graphics2D g, Random rnd) {
        gradient(g, new Color(251, 245, 235), new Color(240, 226, 208));
        glow(g, 420, 330, 220, new Color(246, 214, 170), 70);

        // 桌面
        handRect(g, 120, 560, 530, 10, SAND, true, rnd);
        shadow(g, 400, 566, 160, 16, 50);

        // 碟子
        handEllipse(g, 268, 520, 268, 44, WHITE, true, 1.2, rnd);

        // 杯身
        Path2D cup = new Path2D.Double();
        cup.moveTo(300, 330);
        cup.lineTo(316, 512);
        cup.quadTo(400, 536, 484, 512);
        cup.lineTo(500, 330);
        cup.closePath();
        g.setColor(new Color(250, 244, 232));
        g.fill(cup);
        g.setColor(INK);
        g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(cup);

        // 咖啡面
        fillEllipse(g, 302, 316, 196, 34, new Color(120, 82, 62), 255);
        fillEllipse(g, 320, 320, 160, 24, new Color(146, 100, 74), 190);

        // 把手
        g.setColor(INK);
        g.setStroke(new BasicStroke(6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Arc2D.Double(486, 366, 78, 92, -90, 180, Arc2D.OPEN));

        // 热气
        for (int i = 0; i < 3; i++) {
            double x = 356 + i * 44;
            Path2D p = new Path2D.Double();
            p.moveTo(x, 296);
            p.curveTo(x - 18, 262, x + 20, 240, x + 2, 206);
            g.setColor(new Color(150, 140, 130, 120));
            g.setStroke(new BasicStroke(3.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(p);
        }

        // 小饼干/星星
        sparkle(g, 620, 260, 9, GOLD);
        sparkle(g, 170, 230, 7, PLUM);
        sparkle(g, 650, 430, 6, SAGE);
    }

    // ---------------- 元素 ----------------

    /** 坐着的小猫 */
    private static void cat(Graphics2D g, double cx, double cy, double r, Color fur, Color scarf, Random rnd) {
        shadow(g, cx, cy + r * .98, r * .75, r * .16, 60);

        // 尾巴
        ink(g, curve(cx + r * .55, cy + r * .62, cx + r * .95, cy + r * .45,
                cx + r * 1.0, cy + r * .08, cx + r * .88, cy - r * .02),
                r * .076, fur, 255, 1.2, rnd, false);
        ink(g, curve(cx + r * .55, cy + r * .62, cx + r * .95, cy + r * .45,
                cx + r * 1.0, cy + r * .08, cx + r * .88, cy - r * .02),
                r * .026, INK, 255, 1.0, rnd, false);

        // 身体
        handEllipse(g, cx - r * .62, cy + r * .08, r * 1.24, r * .92, fur, true, 1.2, rnd);

        // 耳朵
        for (int sx = -1; sx <= 1; sx += 2) {
            double ex = cx + sx * r * .33;
            Path2D ear = new Path2D.Double();
            ear.moveTo(ex - r * .2, cy - r * .62);
            ear.lineTo(ex, cy - r * 1.02);
            ear.lineTo(ex + r * .2, cy - r * .62);
            ear.closePath();
            g.setColor(fur);
            g.fill(ear);
            g.setColor(INK);
            g.setStroke(new BasicStroke((float) (r * .03), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(ear);
            Path2D inner = new Path2D.Double();
            inner.moveTo(ex - r * .1, cy - r * .66);
            inner.lineTo(ex, cy - r * .93);
            inner.lineTo(ex + r * .1, cy - r * .66);
            inner.closePath();
            g.setColor(PEACH);
            g.fill(inner);
        }

        // 头
        handEllipse(g, cx - r * .58, cy - r * .72, r * 1.16, r * .90, fur, true, 1.2, rnd);

        // 眼睛
        for (int sx = -1; sx <= 1; sx += 2) {
            double ex = cx + sx * r * .22;
            double ey = cy - r * .34;
            fillEllipse(g, ex - r * .06, ey - r * .07, r * .12, r * .14, INK, 255);
            fillEllipse(g, ex - r * .02, ey - r * .05, r * .035, r * .035, WHITE, 230);
        }

        // 鼻子
        Path2D nose = new Path2D.Double();
        nose.moveTo(cx - r * .045, cy - r * .16);
        nose.lineTo(cx + r * .045, cy - r * .16);
        nose.lineTo(cx, cy - r * .11);
        nose.closePath();
        g.setColor(CORAL);
        g.fill(nose);

        ink(g, pts(cx, cy - r * .11, cx - r * .1, cy - r * .06), 2.6, INK, 255, .5, rnd, false);
        ink(g, pts(cx, cy - r * .11, cx + r * .1, cy - r * .06), 2.6, INK, 255, .5, rnd, false);

        for (int sx = -1; sx <= 1; sx += 2) {
            fillEllipse(g, cx + sx * r * .34 - r * .09, cy - r * .24, r * .18, r * .09,
                    new Color(236, 156, 146, 110), 110);
        }

        for (int sx = -1; sx <= 1; sx += 2) {
            for (double dy : new double[]{-.05, .03}) {
                ink(g, pts(cx + sx * r * .3, cy - r * .14 + dy * r, cx + sx * r * .62, cy - r * .18 + dy * r),
                        2.2, INK, 190, .4, rnd, false);
            }
        }

        // 围巾
        g.setColor(scarf);
        g.setStroke(new BasicStroke((float) (r * .093), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Arc2D.Double(cx - r * .5, cy + r * .02, r, r * .28, 200, 140, Arc2D.OPEN));
        g.fill(new java.awt.geom.RoundRectangle2D.Double(cx + r * .18, cy + r * .2, r * .16, r * .35, 6, 6));
    }

    /** 伞 */
    private static void umbrella(Graphics2D g, double cx, double cy, double r, Color color, Random rnd) {
        Path2D canopy = new Path2D.Double();
        canopy.moveTo(cx - r, cy);
        for (int i = 0; i <= 40; i++) {
            double a = Math.PI * i / 40;
            canopy.lineTo(cx - r * Math.cos(a), cy - r * .52 * Math.sin(a));
        }
        canopy.closePath();
        g.setColor(color);
        g.fill(canopy);
        g.setColor(INK);
        g.setStroke(new BasicStroke(3.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(canopy);

        for (int k = -2; k <= 2; k++) {
            ink(g, pts(cx + k * r * .46, cy, cx, cy - r * .52), 2, INK, 150, .5, rnd, false);
        }
        ink(g, curve(cx, cy, cx, cy + r * .5, cx + r * .12, cy + r * .56, cx + r * .12, cy + r * .56),
                3.2, INK, 255, .6, rnd, false);
    }

    /** 夜空星星 */
    private static void skyStars(Graphics2D g, Random rnd, int count, double maxY) {
        for (int i = 0; i < count; i++) {
            double x = rnd.nextDouble() * W;
            double y = rnd.nextDouble() * maxY;
            double s = 1 + rnd.nextInt(2) * 0.7;
            g.setColor(new Color(255, 250, 235, 60 + rnd.nextInt(110)));
            g.fill(new java.awt.geom.Ellipse2D.Double(x, y, s, s));
        }
    }

    private static void rain(Graphics2D g, Random rnd, int count) {
        for (int i = 0; i < count; i++) {
            double x = -30 + rnd.nextDouble() * (W + 60);
            double y = rnd.nextDouble() * H * .72;
            double len = 16 + rnd.nextDouble() * 18;
            ink(g, pts(x, y, x - 7, y + len), 1.8, new Color(150, 170, 200),
                    60 + rnd.nextInt(60), .3, rnd, false);
        }
    }

    private static void hills(Graphics2D g, double y, Color color, Random rnd) {
        Path2D p = new Path2D.Double();
        p.moveTo(0, y + 14);
        for (double x = 0; x <= W; x += 60) {
            p.lineTo(x, y + (rnd.nextDouble() * 20 - 10));
        }
        p.lineTo(W, y + 12);
        p.lineTo(W, H + 30);
        p.lineTo(0, H + 30);
        p.closePath();
        g.setColor(color);
        g.fill(p);
    }

    private static void shadow(Graphics2D g, double cx, double cy, double rw, double rh, int alpha) {
        fillEllipse(g, cx - rw, cy - rh, rw * 2, rh * 2, new Color(60, 50, 45, alpha), alpha);
    }

    private static void glow(Graphics2D g, double cx, double cy, double r, Color c, int alpha) {
        g.setPaint(new RadialGradientPaint(new Point2D.Double(cx, cy), (float) r,
                new float[]{0f, 1f},
                new Color[]{new Color(c.getRed(), c.getGreen(), c.getBlue(), alpha),
                        new Color(c.getRed(), c.getGreen(), c.getBlue(), 0)},
                MultipleGradientPaint.CycleMethod.NO_CYCLE));
        g.fill(new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2));
    }

    private static void crescent(Graphics2D g, double cx, double cy, double r, Color color) {
        Area a = new Area(new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2));
        a.subtract(new Area(new Ellipse2D.Double(cx - r * .2, cy - r * .85, r * 1.6, r * 1.4)));
        g.setColor(color);
        g.fill(a);
    }

    private static void sparkle(Graphics2D g, double cx, double cy, double r, Color color) {
        Path2D p = new Path2D.Double();
        p.moveTo(cx, cy - r);
        p.lineTo(cx + r * .26, cy - r * .26);
        p.lineTo(cx + r, cy);
        p.lineTo(cx + r * .26, cy + r * .26);
        p.lineTo(cx, cy + r);
        p.lineTo(cx - r * .26, cy + r * .26);
        p.lineTo(cx - r, cy);
        p.lineTo(cx - r * .26, cy - r * .26);
        p.closePath();
        g.setColor(color);
        g.fill(p);
    }

    // ---------------- 基础笔触 ----------------

    private static void gradient(Graphics2D g, Color top, Color bottom) {
        g.setPaint(new GradientPaint(0, 0, top, 0, H, bottom));
        g.fillRect(0, 0, W, H);
    }

    private static void paper(Graphics2D g, Random rnd) {
        for (int i = 0; i < 9000; i++) {
            double x = rnd.nextDouble() * W;
            double y = rnd.nextDouble() * H;
            g.setColor(new Color(120, 100, 80, 4 + rnd.nextInt(7)));
            g.fill(new java.awt.geom.Ellipse2D.Double(x, y, 1.6, 1.6));
        }
    }

    private static void vignette(Graphics2D g) {
        g.setComposite(AlphaComposite.SrcOver);
        g.setPaint(new RadialGradientPaint(new Point2D.Double(W / 2.0, H / 2.0), W * .78f,
                new float[]{.55f, 1f},
                new Color[]{new Color(90, 76, 62, 0), new Color(90, 76, 62, 55)},
                MultipleGradientPaint.CycleMethod.NO_CYCLE));
        g.fillRect(0, 0, W, H);
    }

    /** 手绘直线/折线 */
    private static void ink(Graphics2D g, double[][] pts, double width, Color color, int alpha,
                            double amp, Random rnd, boolean closed) {
        List<double[]> out = new ArrayList<>();
        int n = pts.length;
        int segs = closed ? n : n - 1;
        for (int i = 0; i < segs; i++) {
            double[] a = pts[i];
            double[] b = pts[(i + 1) % n];
            double dist = Math.hypot(b[0] - a[0], b[1] - a[1]);
            int steps = Math.max(1, (int) (dist / 5));
            for (int k = 0; k < steps; k++) {
                double t = k / (double) steps;
                out.add(new double[]{a[0] + (b[0] - a[0]) * t + (rnd.nextDouble() * 2 - 1) * amp,
                        a[1] + (b[1] - a[1]) * t + (rnd.nextDouble() * 2 - 1) * amp});
            }
        }
        out.add(closed ? pts[0] : pts[n - 1]);

        Path2D p = new Path2D.Double();
        p.moveTo(out.get(0)[0], out.get(0)[1]);
        for (int i = 1; i < out.size(); i++) {
            p.lineTo(out.get(i)[0], out.get(i)[1]);
        }
        g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), alpha));
        g.setStroke(new BasicStroke((float) width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(p);
    }

    /** 手绘圆/椭圆 */
    private static void handEllipse(Graphics2D g, double x, double y, double w, double h,
                                    Color fill, boolean outline, double amp, Random rnd) {
        double cx = x + w / 2, cy = y + h / 2, rx = w / 2, ry = h / 2;
        double[][] pts = new double[91][2];
        for (int i = 0; i <= 90; i++) {
            double a = 2 * Math.PI * i / 90;
            pts[i][0] = cx + rx * Math.cos(a) + (rnd.nextDouble() * 2 - 1) * amp;
            pts[i][1] = cy + ry * Math.sin(a) + (rnd.nextDouble() * 2 - 1) * amp;
        }
        Path2D p = new Path2D.Double();
        p.moveTo(pts[0][0], pts[0][1]);
        for (int i = 1; i < pts.length; i++) {
            p.lineTo(pts[i][0], pts[i][1]);
        }
        p.closePath();
        if (fill != null) {
            g.setColor(fill);
            g.fill(p);
        }
        if (outline) {
            g.setColor(INK);
            g.setStroke(new BasicStroke(3.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(p);
        }
    }

    private static void fillEllipse(Graphics2D g, double x, double y, double w, double h, Color c, int alpha) {
        g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), alpha));
        g.fill(new Ellipse2D.Double(x, y, w, h));
    }

    /** 手绘矩形（带描边） */
    private static void handRect(Graphics2D g, double x, double y, double w, double h, Color fill,
                                 boolean outline, Random rnd) {
        double[][] pts = {{x, y}, {x + w, y}, {x + w, y + h}, {x, y + h}};
        Path2D p = new Path2D.Double();
        p.moveTo(pts[0][0], pts[0][1]);
        for (int i = 1; i < 4; i++) {
            p.lineTo(pts[i][0] + (rnd.nextDouble() * 2 - 1) * 1.2,
                    pts[i][1] + (rnd.nextDouble() * 2 - 1) * 1.2);
        }
        p.closePath();
        g.setColor(fill);
        g.fill(p);
        if (outline) {
            g.setColor(INK);
            g.setStroke(new BasicStroke(3.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(p);
        }
    }

    private static Path2D heartPath(double cx, double cy, double sx, double sy) {
        Path2D p = new Path2D.Double();
        for (int i = 0; i <= 120; i++) {
            double t = 2 * Math.PI * i / 120;
            double x = 16 * Math.pow(Math.sin(t), 3);
            double y = 13 * Math.cos(t) - 5 * Math.cos(2 * t) - 2 * Math.cos(3 * t) - Math.cos(4 * t);
            double px = cx + x * sx;
            double py = cy - y * sy;
            if (i == 0) {
                p.moveTo(px, py);
            } else {
                p.lineTo(px, py);
            }
        }
        p.closePath();
        return p;
    }

    private static double[][] pts(double... xy) {
        double[][] out = new double[xy.length / 2][2];
        for (int i = 0; i < out.length; i++) {
            out[i][0] = xy[i * 2];
            out[i][1] = xy[i * 2 + 1];
        }
        return out;
    }

    /** 三次贝塞尔采样成折线，交给 ink 抖动 */
    private static double[][] curve(double x0, double y0, double x1, double y1,
                                    double x2, double y2, double x3, double y3) {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i <= 24; i++) {
            double t = i / 24.0, u = 1 - t;
            double x = u * u * u * x0 + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t * t * t * x3;
            double y = u * u * u * y0 + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t * t * t * y3;
            out.add(new double[]{x, y});
        }
        return out.toArray(new double[0][]);
    }
}
