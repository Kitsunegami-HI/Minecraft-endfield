package dev.endfieldlogin.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import dev.endfieldlogin.EndfieldLogin;
import java.io.IOException;
import java.io.InputStream;
import org.jetbrains.annotations.Nullable;

/**
 * 一张自己管的贴图（一个 GL 贴图名）。不登记到 {@code TextureManager}：启动画面结束就整个释放，也不会被资源重载清掉。
 * 大图缩小显示时要 mipmap，否则 logo 的细线会闪；mipmap 按预乘 alpha 求平均，边缘不会发黑。
 */
public final class GpuImage implements AutoCloseable {
    public final int width, height;
    private int id;

    private GpuImage(int id, int width, int height) {
        this.id = id;
        this.width = width;
        this.height = height;
    }

    /** 上传 {@code image}（不接管它，调用方自己关）。 */
    public static GpuImage upload(NativeImage image, boolean mipmaps, boolean linear) {
        int w = image.getWidth(), h = image.getHeight();
        int maxLevel = 0;
        if (mipmaps) {
            while (maxLevel < 7 && Math.min(w, h) >> (maxLevel + 1) >= 1 && Math.max(w, h) >> (maxLevel + 1) >= 16) maxLevel++;
        }
        int id = TextureUtil.generateTextureId();
        TextureUtil.prepareImage(id, maxLevel, w, h);
        image.upload(0, 0, 0, 0, 0, w, h, linear, true, maxLevel > 0, false);
        NativeImage level = image;
        for (int i = 1; i <= maxLevel; i++) {
            NativeImage next = halve(level);
            if (level != image) level.close();
            level = next;
            level.upload(i, 0, 0, 0, 0, level.getWidth(), level.getHeight(), linear, true, true, false);
        }
        if (level != image) level.close();
        return new GpuImage(id, w, h);
    }

    /** 读本 mod jar 里的 PNG；读不到返回 null。 */
    public static @Nullable GpuImage fromJar(String path, boolean mipmaps) {
        try (InputStream in = ShaderFiles.open(path)) {
            if (in == null) {
                EndfieldLogin.LOG.warn("Missing texture {}", path);
                return null;
            }
            try (NativeImage image = NativeImage.read(in)) {
                return upload(image, mipmaps, true);
            }
        } catch (IOException e) {
            EndfieldLogin.LOG.warn("Failed to read texture {}", path, e);
            return null;
        }
    }

    /**
     * 2x2 求平均缩小一半：颜色按 alpha 加权（等于预乘后平均再除回去），透明处的颜色不会渗进边缘。
     * 1.21.1 的 NativeImage 像素是 ABGR 排的。
     */
    private static NativeImage halve(NativeImage src) {
        int w = Math.max(1, src.getWidth() / 2), h = Math.max(1, src.getHeight() / 2);
        NativeImage out = new NativeImage(w, h, false);
        int sw = src.getWidth(), sh = src.getHeight();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                long a = 0, r = 0, g = 0, b = 0, rr = 0, gg = 0, bb = 0;
                for (int dy = 0; dy < 2; dy++) {
                    for (int dx = 0; dx < 2; dx++) {
                        int p = src.getPixelRGBA(Math.min(sw - 1, x * 2 + dx), Math.min(sh - 1, y * 2 + dy));
                        int pa = p >>> 24, pb = (p >> 16) & 255, pg = (p >> 8) & 255, pr = p & 255;
                        a += pa;
                        r += (long) pr * pa;
                        g += (long) pg * pa;
                        b += (long) pb * pa;
                        rr += pr;
                        gg += pg;
                        bb += pb;
                    }
                }
                int outA = (int) (a / 4);
                int outR, outG, outB;
                if (a > 0) {
                    outR = (int) (r / a);
                    outG = (int) (g / a);
                    outB = (int) (b / a);
                } else {
                    outR = (int) (rr / 4);
                    outG = (int) (gg / 4);
                    outB = (int) (bb / 4);
                }
                out.setPixelRGBA(x, y, outA << 24 | outB << 16 | outG << 8 | outR);
            }
        }
        return out;
    }

    public int id() {
        return id;
    }

    @Override
    public void close() {
        if (id != 0) {
            TextureUtil.releaseTextureId(id);
            id = 0;
        }
    }
}
