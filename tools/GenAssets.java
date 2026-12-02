import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.TextAttribute;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import javax.imageio.ImageIO;

/**
 * 生成启动画面上那几张设计好的图：终末地风格的 Mojang 徽标、MINECRAFT 标题、几个小图标。
 *
 * <p>大字不用字体：每个字母是一串折线的"骨架"，用方头、尖角的粗笔描出来，再裁到同一条上下边里，
 * 左边的拐角切成 45 度，有一点终末地那种工业感，同时又是方块游戏的方正字形。小字用系统里的 Bahnschrift / 微软雅黑。
 *
 * <p>用法：{@code java tools/GenAssets.java <输出目录>}（或 {@code ./gradlew genAssets}）。
 */
public class GenAssets {
    /** 大字的笔画粗细（字高 10）。 */
    static final double S = 2.55;
    static final double I = S / 2;
    static final double GAP = 1.45;

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "src/main/resources/assets/endfield_login/textures/gui/login");
        out.mkdirs();
        write(logo(), new File(out, "logo_mojang.png"), 0xFFFFFF);
        write(title(), new File(out, "title_minecraft.png"), 0x000000);
        write(emblemSmall(), new File(out, "emblem_small.png"), 0xFFFFFF);
        write(power(), new File(out, "icon_power.png"), 0xFFFFFF);
        write(spinner(), new File(out, "icon_spinner.png"), 0xFFFFFF);
        write(proceed(), new File(out, "icon_continue.png"), 0x000000);
        System.out.println("Wrote textures to " + out.getAbsolutePath());
    }

    // ------------------------------------------------------------------ 字母

    record Glyph(double width, Area shape) {}

    static Path2D poly(double... xy) {
        Path2D p = new Path2D.Double();
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) p.lineTo(xy[i], xy[i + 1]);
        return p;
    }

    static Path2D closed(double... xy) {
        Path2D p = poly(xy);
        p.closePath();
        return p;
    }

    static Glyph glyph(double w, Shape... strokes) {
        BasicStroke pen = new BasicStroke((float) S, BasicStroke.CAP_SQUARE, BasicStroke.JOIN_MITER, 10f);
        Area a = new Area();
        for (Shape s : strokes) a.add(new Area(pen.createStrokedShape(s)));
        a.intersect(new Area(new Rectangle2D.Double(0, 0, w, 10)));
        return new Glyph(w, a);
    }

    static Glyph letter(char c) {
        double b = 10 - I;
        return switch (c) {
            case 'I' -> glyph(S, poly(I, I, I, b));
            case 'M' -> glyph(11, poly(I, b, I, I, 5.5, 6.0, 11 - I, I, 11 - I, b));
            case 'N' -> glyph(9.2, poly(I, b, I, I, 9.2 - I, b, 9.2 - I, I));
            case 'E' -> {
                Glyph g = glyph(8, poly(8, I, I, I, I, b, 8, b), poly(I, 5, 6.9, 5));
                yield g;
            }
            case 'F' -> glyph(8, poly(I, b, I, I, 8, I), poly(I, 5.1, 6.7, 5.1));
            case 'T' -> glyph(9, poly(0, I, 9, I), poly(4.5, I, 4.5, b));
            case 'C' -> glyph(8.6, poly(8.6, I, I + 1.9, I, I, I + 1.9, I, b - 1.9, I + 1.9, b, 8.6, b));
            case 'O' -> glyph(9.2, closed(I + 1.9, I, 9.2 - I, I, 9.2 - I, b - 1.9, 9.2 - I - 1.9, b, I, b, I, I + 1.9));
            case 'R' -> glyph(9.2, poly(I, b, I, I, 9.2 - I - 1.6, I, 9.2 - I, I + 1.6, 9.2 - I, 5.3, I, 5.3), poly(4.9, 5.3, 9.2 - I, b));
            case 'A' -> glyph(9.4, poly(I, b, I, I + 2.3, I + 2.3, I, 9.4 - I - 2.3, I, 9.4 - I, I + 2.3, 9.4 - I, b), poly(I, 6.1, 9.4 - I, 6.1));
            case 'J' -> glyph(8.2, poly(2.4, I, 8.2 - I, I, 8.2 - I, b - 1.7, 8.2 - I - 1.7, b, I, b, I, 6.4));
            case 'G' -> glyph(9.2, poly(9.2, I, I + 1.9, I, I, I + 1.9, I, b - 1.9, I + 1.9, b, 9.2 - I, b, 9.2 - I, 5.5, 5.0, 5.5));
            default -> throw new IllegalArgumentException("No glyph for " + c);
        };
    }

    /** 一个词的形状，左上角在原点，字高 10。顺便在几处竖笔上开一道窄缝，像模版喷字。 */
    static Area word(String text, boolean stencil) {
        Area all = new Area();
        double x = 0;
        int index = 0;
        for (char c : text.toCharArray()) {
            Glyph g = letter(c);
            Area a = new Area(g.shape());
            if (stencil && (c == 'M' || c == 'E' || c == 'F' || c == 'R' || c == 'N' || c == 'G')) {
                double y = index % 2 == 0 ? 7.35 : 2.9;
                a.subtract(new Area(new Rectangle2D.Double(-1, y, S + 1, 0.34)));
            }
            a.transform(AffineTransform.getTranslateInstance(x, 0));
            all.add(a);
            x += g.width() + GAP;
            index++;
        }
        return all;
    }

    static double wordWidth(String text) {
        double x = 0;
        for (char c : text.toCharArray()) x += letter(c).width() + GAP;
        return x - GAP;
    }

    // ------------------------------------------------------------------ 小字

    static String family(String... wanted) {
        Set<String> installed = Set.of(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
        for (String f : wanted) if (installed.contains(f)) return f;
        return Font.SANS_SERIF;
    }

    static Font font(String family, double px, boolean bold, double tracking) {
        Map<TextAttribute, Object> attrs = new HashMap<>();
        attrs.put(TextAttribute.FAMILY, family);
        attrs.put(TextAttribute.SIZE, (float) px);
        attrs.put(TextAttribute.WEIGHT, bold ? TextAttribute.WEIGHT_BOLD : TextAttribute.WEIGHT_REGULAR);
        attrs.put(TextAttribute.TRACKING, (float) tracking);
        return new Font(attrs);
    }

    static final String LATIN = family("Bahnschrift", "Segoe UI Semibold", "Arial");
    static final String CJK = family("Microsoft YaHei UI", "Microsoft YaHei", "Noto Sans SC", "PingFang SC");

    static Graphics2D pen(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        return g;
    }

    /** 文字的轮廓（左边、基线对齐到 x, y），方便和别的形状一起裁剪。 */
    static Shape textShape(Graphics2D g, Font f, String text, double x, double baseline) {
        var gv = f.createGlyphVector(g.getFontRenderContext(), text);
        return gv.getOutline((float) x, (float) baseline);
    }

    static double textWidth(Graphics2D g, Font f, String text) {
        return f.createGlyphVector(g.getFontRenderContext(), text).getLogicalBounds().getWidth();
    }

    // ------------------------------------------------------------------ 徽标里的三角

    /**
     * 倒三角，里面是等高线，正中一个像素拼的 M。{@code u} 是一个单位多少像素，三角宽 22、高 19 个单位。
     */
    static Area emblem(double u, double ox, double oy, boolean contours) {
        double w = 22 * u, h = 19 * u;
        Path2D tri = closed(ox, oy, ox + w, oy, ox + w / 2, oy + h);
        Area shape = new Area();
        // 三角的边框
        BasicStroke edge = new BasicStroke((float) (1.15 * u), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f);
        shape.add(new Area(edge.createStrokedShape(tri)));
        // 顶边往两边伸出去的细线和小刻度
        shape.add(new Area(new Rectangle2D.Double(ox - 3.5 * u, oy - 0.25 * u, 3.0 * u, 0.5 * u)));
        shape.add(new Area(new Rectangle2D.Double(ox + w + 0.5 * u, oy - 0.25 * u, 3.0 * u, 0.5 * u)));
        shape.add(new Area(new Rectangle2D.Double(ox + w / 2 - 0.3 * u, oy + h + 0.9 * u, 0.6 * u, 1.6 * u)));
        Area inside = new Area(tri);
        inside.subtract(new Area(edge.createStrokedShape(tri)));
        if (contours) {
            // 等高线：一圈圈被噪声扰动的闭合曲线，只留在三角里面
            Random random = new Random(26);
            double cx = ox + w * 0.36, cy = oy + h * 0.33;
            BasicStroke thin = new BasicStroke((float) (0.22 * u));
            double[] phase = new double[6];
            for (int k = 0; k < phase.length; k++) phase[k] = random.nextDouble() * Math.PI * 2;
            for (int ring = 1; ring <= 9; ring++) {
                Path2D p = new Path2D.Double();
                double base = ring * 1.55 * u;
                for (int i = 0; i <= 160; i++) {
                    double t = i / 160.0 * Math.PI * 2;
                    double r = base * (1 + 0.16 * Math.sin(3 * t + phase[0] + ring * 0.2) + 0.09 * Math.sin(5 * t + phase[1]) + 0.05 * Math.sin(9 * t + phase[2] + ring));
                    double px = cx + Math.cos(t) * r * 1.25, py = cy + Math.sin(t) * r * 0.85;
                    if (i == 0) p.moveTo(px, py); else p.lineTo(px, py);
                }
                p.closePath();
                Area line = new Area(thin.createStrokedShape(p));
                line.intersect(inside);
                shape.add(line);
            }
        }
        // 正中的像素 M：5x5 的方块，周围留一圈空
        int[][] m = {
                {1, 0, 0, 0, 1},
                {1, 1, 0, 1, 1},
                {1, 0, 1, 0, 1},
                {1, 0, 0, 0, 1},
                {1, 0, 0, 0, 1}};
        double px = 1.35 * u, mx = ox + w / 2 - 2.5 * px, my = oy + h * 0.28;
        Area pixels = new Area();
        for (int r = 0; r < 5; r++) for (int c = 0; c < 5; c++) if (m[r][c] == 1) pixels.add(new Area(new Rectangle2D.Double(mx + c * px, my + r * px, px, px)));
        Area clear = new Area(new Rectangle2D.Double(mx - 0.7 * u, my - 0.7 * u, 5 * px + 1.4 * u, 5 * px + 1.4 * u));
        shape.subtract(clear);
        shape.add(pixels);
        return shape;
    }

    // ------------------------------------------------------------------ 加载时的徽标

    static BufferedImage logo() {
        double u = 22;
        double emW = 22 * u, emH = 19 * u;
        double pad = 4 * u;
        // 大字从三角右边那条斜边上开始，只压住三角的一角，正中的像素 M 露在外面
        double textX = pad + emW * 0.83, textTop = pad + 3.6 * u;
        // 大字高 10 个字单位，这里让它高 9.4u
        double k = 9.4 * u / 10;
        double wordW = wordWidth("MOJANG") * k;
        int W = (int) Math.ceil(textX + wordW + pad), H = (int) Math.ceil(pad + emH + 3.5 * u + pad);
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = pen(img);
        g.setColor(Color.WHITE);

        Area emblem = emblem(u, pad + 3.5 * u * 0, pad + 1.2 * u, true);
        // 大字压在三角右半边上：三角在字底下的部分挖掉一圈，字更清楚
        Area big = word("MOJANG", true);
        big.transform(new AffineTransform(k, 0, 0, k, textX, textTop));
        Area halo = new Area(new BasicStroke((float) (1.4 * u), BasicStroke.CAP_SQUARE, BasicStroke.JOIN_MITER).createStrokedShape(big));
        halo.add(big);
        emblem.subtract(halo);
        g.fill(emblem);
        g.fill(big);

        // 下面一行小字：—— STUDIOS ——
        Font small = font(LATIN, 2.6 * u, true, 0.42);
        double baseline = textTop + 9.4 * u + 4.1 * u;
        double sw = textWidth(g, small, "STUDIOS");
        double cx = textX + wordW / 2;
        Shape studios = textShape(g, small, "STUDIOS", cx - sw / 2, baseline);
        g.fill(studios);
        double lineY = baseline - 1.0 * u;
        g.fill(new Rectangle2D.Double(textX, lineY - 0.18 * u, cx - sw / 2 - 1.4 * u - textX, 0.36 * u));
        g.fill(new Rectangle2D.Double(cx + sw / 2 + 1.0 * u, lineY - 0.18 * u, textX + wordW - (cx + sw / 2 + 1.0 * u), 0.36 * u));
        // 大字右上方的小标记
        Font tiny = font(LATIN, 1.2 * u, true, 0.32);
        String tag = "BLOCK INDUSTRIES";
        g.fill(textShape(g, tiny, tag, textX + wordW - textWidth(g, tiny, tag), textTop - 1.1 * u));
        g.dispose();
        return img;
    }

    // ------------------------------------------------------------------ 标题

    static BufferedImage title() {
        double u = 24; // 大字一个单位的像素
        double pad = 3 * u;
        double wordW = wordWidth("MINECRAFT") * u;
        double boxW = 12.5 * u, boxGap = 1.6 * u;
        double labelH = 3.4 * u;
        double top = pad + labelH;
        int W = (int) Math.ceil(pad + wordW + boxGap + boxW + pad);
        int H = (int) Math.ceil(top + 10 * u + 2.6 * u + pad);
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = pen(img);
        Color ink = new Color(0x111111);

        // 大字：黑色，带细的横向扫描线，下半截渐渐出现网点
        Area big = word("MINECRAFT", true);
        big.transform(new AffineTransform(u, 0, 0, u, pad, top));
        g.setColor(ink);
        g.fill(big);
        Area texture = new Area();
        for (double y = top + 0.5 * u; y < top + 10 * u; y += 0.42 * u) {
            texture.add(new Area(new Rectangle2D.Double(pad - u, y, wordW + 2 * u, 0.09 * u)));
        }
        Area dots = new Area();
        for (double y = top + 6.4 * u; y < top + 10 * u; y += 0.36 * u) {
            double t = (y - (top + 6.4 * u)) / (3.6 * u);
            double r = 0.05 * u + 0.11 * u * t;
            boolean odd = ((int) Math.round((y - top) / (0.36 * u))) % 2 == 1;
            for (double x = pad + (odd ? 0.18 * u : 0); x < pad + wordW; x += 0.36 * u) dots.add(new Area(new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r)));
        }
        texture.add(dots);
        texture.intersect(big);
        g.setColor(new Color(255, 255, 255, 46));
        g.fill(texture);

        // 右边的黑方块，里面两行白字靠右下
        double bx = pad + wordW + boxGap, by = top;
        g.setColor(ink);
        g.fill(new Rectangle2D.Double(bx, by, boxW, 10 * u));
        Font boxFont = font(LATIN, 2.45 * u, true, 0.02);
        g.setColor(Color.WHITE);
        double right = bx + boxW - 0.55 * u;
        g.fill(textShape(g, boxFont, "JAVA", right - textWidth(g, boxFont, "JAVA"), by + 10 * u - 3.25 * u));
        g.fill(textShape(g, boxFont, "EDITION", right - textWidth(g, boxFont, "EDITION"), by + 10 * u - 0.6 * u));
        // 方块左上角一条白色细槽
        g.fill(new Rectangle2D.Double(bx + 0.6 * u, by + 0.6 * u, 2.2 * u, 0.3 * u));

        // 上面的小标题：我的世界
        Font label = font(CJK, 2.6 * u, true, 0.08);
        g.setColor(ink);
        g.fill(textShape(g, label, "我的世界", pad + 1.2 * u, top - 0.75 * u));
        // 方块下面一行很小的字
        Font tiny = font(LATIN, 0.95 * u, true, 0.35);
        String tag = "MOJANG STUDIOS // INITIALIZE";
        g.fill(textShape(g, tiny, tag, bx + boxW - textWidth(g, tiny, tag), top + 10 * u + 1.35 * u));
        g.dispose();
        return img;
    }

    // ------------------------------------------------------------------ 底部的小徽标

    static BufferedImage emblemSmall() {
        double u = 6;
        double emW = 22 * u, emH = 19 * u;
        int W = (int) (emW + 52 * u), H = (int) (emH + 8 * u);
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = pen(img);
        g.setColor(Color.WHITE);
        g.fill(emblem(u, 3.5 * u, 3 * u, false));
        Font a = font(LATIN, 7.4 * u, true, 0.06);
        Font b = font(LATIN, 4.6 * u, true, 0.55);
        double x = emW + 9 * u;
        g.fill(textShape(g, a, "MOJANG", x, 3 * u + 8.6 * u));
        g.fill(textShape(g, b, "STUDIOS", x + 0.3 * u, 3 * u + 16.4 * u));
        g.dispose();
        return img;
    }

    // ------------------------------------------------------------------ 图标

    static BufferedImage power() {
        int n = 128;
        BufferedImage img = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = pen(img);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(11f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
        g.draw(new java.awt.geom.Arc2D.Double(18, 22, 92, 92, 125, 290, java.awt.geom.Arc2D.OPEN));
        g.fill(new Rectangle2D.Double(n / 2.0 - 6, 6, 12, 56));
        g.dispose();
        return img;
    }

    static BufferedImage spinner() {
        int n = 128;
        BufferedImage img = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = pen(img);
        g.setColor(Color.WHITE);
        // 月牙：一个圆挖掉偏一点的圆
        Area moon = new Area(new Ellipse2D.Double(10, 10, 108, 108));
        moon.subtract(new Area(new Ellipse2D.Double(30, 4, 100, 100)));
        g.fill(moon);
        g.dispose();
        return img;
    }

    static BufferedImage proceed() {
        int n = 128;
        BufferedImage img = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = pen(img);
        g.setColor(new Color(0x111111));
        g.fill(new Ellipse2D.Double(4, 4, 120, 120));
        g.setColor(Color.WHITE);
        g.fill(closed(50, 36, 88, 64, 50, 92));
        g.dispose();
        return img;
    }

    // ------------------------------------------------------------------ 输出

    /** 完全透明的像素颜色设成 {@code bleed}：放大缩小时边缘不会混进黑边或白边。 */
    static void write(BufferedImage img, File file, int bleed) throws Exception {
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int p = img.getRGB(x, y);
                if ((p >>> 24) == 0) img.setRGB(x, y, bleed & 0xFFFFFF);
            }
        }
        ImageIO.write(img, "png", file);
        System.out.println(file.getName() + " " + img.getWidth() + "x" + img.getHeight());
    }
}
