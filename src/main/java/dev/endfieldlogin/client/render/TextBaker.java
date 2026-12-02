package dev.endfieldlogin.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import dev.endfieldlogin.EndfieldLogin;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.font.TextAttribute;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * 启动画面上的文字。加载过程中游戏自己的字体还没载入，而且像素字体也不是这种界面的味道，
 * 所以用 Java 自带的 2D 绘图把一行字画成白色的图（颜色在绘制时再乘上去），按"文字 + 字号 + 粗细"缓存。
 * 系统里有微软雅黑、苹方、思源/Noto 黑体就用，没有就退回 Java 的逻辑字体（Windows 上同样能显示中文）。
 *
 * <p>一行字超过两秒没被用到就释放：进度百分比每次变化都是一张新图，不能一直攒着。
 */
public final class TextBaker implements AutoCloseable {
    private static final List<String> FAMILIES = List.of(
            "Microsoft YaHei UI", "Microsoft YaHei", "PingFang SC", "Noto Sans SC", "Noto Sans CJK SC",
            "Source Han Sans SC", "Source Han Sans CN", "WenQuanYi Micro Hei", "Bahnschrift");
    private static @Nullable String family;
    private static boolean broken;

    public record Baked(GpuImage image, float ascent, float lineHeight, float advance) {}

    private record Key(String text, int px, boolean bold, float tracking) {}

    private static final class Entry {
        final Baked baked;
        long lastUsed;

        Entry(Baked baked, long lastUsed) {
            this.baked = baked;
            this.lastUsed = lastUsed;
        }
    }

    private final Map<Key, Entry> cache = new HashMap<>();
    private long frame;

    /** 每帧开头调一次：放掉很久没用的字。上一帧还在用的不会被放掉（GUI 这一帧之前已经画完了）。 */
    public void beginFrame() {
        frame++;
        Iterator<Entry> it = cache.values().iterator();
        while (it.hasNext()) {
            Entry e = it.next();
            if (frame - e.lastUsed > 120) {
                e.baked.image().close();
                it.remove();
            }
        }
    }

    /**
     * @param px       字的像素大小（屏幕像素，已经按分辨率缩放过）
     * @param tracking 字距，按字号的比例
     */
    public @Nullable Baked get(String text, float px, boolean bold, float tracking) {
        if (broken || text.isEmpty()) return null;
        Key key = new Key(text, Math.max(6, Math.round(px)), bold, tracking);
        Entry entry = cache.get(key);
        if (entry == null) {
            Baked baked = bake(key);
            if (baked == null) return null;
            entry = new Entry(baked, frame);
            cache.put(key, entry);
        }
        entry.lastUsed = frame;
        return entry.baked;
    }

    private static @Nullable Baked bake(Key key) {
        try {
            Font font = font(key.px(), key.bold(), key.tracking());
            BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            Graphics2D pg = probe.createGraphics();
            hints(pg);
            pg.setFont(font);
            FontMetrics fm = pg.getFontMetrics();
            int pad = Math.max(2, key.px() / 6);
            int advance = Math.max(1, fm.stringWidth(key.text()));
            int w = advance + pad * 2, h = fm.getAscent() + fm.getDescent() + pad * 2;
            pg.dispose();

            BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            hints(g);
            g.setFont(font);
            g.setColor(java.awt.Color.WHITE);
            g.drawString(key.text(), pad, pad + fm.getAscent());
            g.dispose();

            try (NativeImage image = new NativeImage(w, h, false)) {
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        int a = img.getRGB(x, y) >>> 24;
                        image.setPixel(x, y, a << 24 | 0xFFFFFF);
                    }
                }
                GpuImage gpu = GpuImage.upload("endfield_login text", image, false, true);
                return new Baked(gpu, pad + fm.getAscent(), h, advance + pad * 2f);
            }
        } catch (Throwable t) {
            // 极少数环境下 AWT 用不了：不画字，画面其余部分照常
            broken = true;
            EndfieldLogin.LOG.warn("Text rendering unavailable, the login screen will show no text", t);
            return null;
        }
    }

    private static void hints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    }

    private static Font font(int px, boolean bold, float tracking) {
        if (family == null) family = pickFamily();
        Map<TextAttribute, Object> attrs = new HashMap<>();
        attrs.put(TextAttribute.FAMILY, family);
        attrs.put(TextAttribute.SIZE, (float) px);
        attrs.put(TextAttribute.WEIGHT, bold ? TextAttribute.WEIGHT_BOLD : TextAttribute.WEIGHT_REGULAR);
        if (tracking != 0) attrs.put(TextAttribute.TRACKING, tracking);
        return new Font(attrs);
    }

    private static String pickFamily() {
        try {
            Set<String> installed = Set.of(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
            for (String f : FAMILIES) {
                if (installed.contains(f)) return f;
            }
        } catch (Throwable t) {
            EndfieldLogin.LOG.debug("Could not list fonts", t);
        }
        return Font.SANS_SERIF;
    }

    @Override
    public void close() {
        for (Entry e : cache.values()) e.baked.image().close();
        cache.clear();
    }
}
