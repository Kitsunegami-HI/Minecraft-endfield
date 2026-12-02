package dev.endfieldlogin.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import dev.endfieldlogin.EndfieldLogin;
import java.io.IOException;
import java.io.InputStream;
import org.jspecify.annotations.Nullable;

/**
 * 一张自己管的贴图。不登记到 {@code TextureManager}：启动画面结束就整个释放，也不会被资源重载清掉。
 * 大图缩小显示时要 mipmap，否则 logo 的细线会闪；mipmap 按预乘 alpha 求平均，边缘不会发黑。
 */
public final class GpuImage implements AutoCloseable {
    public final int width, height;
    private final GpuTexture texture;
    private final GpuTextureView view;
    private final GpuSampler sampler;

    private GpuImage(GpuTexture texture, int width, int height, boolean mipmaps, boolean linear) {
        this.texture = texture;
        this.width = width;
        this.height = height;
        this.view = RenderSystem.getDevice().createTextureView(texture);
        this.sampler = RenderSystem.getSamplerCache().getClampToEdge(linear ? FilterMode.LINEAR : FilterMode.NEAREST, mipmaps);
    }

    /** 上传 {@code image}（不接管它，调用方自己关）。 */
    public static GpuImage upload(String label, NativeImage image, boolean mipmaps, boolean linear) {
        GpuDevice device = RenderSystem.getDevice();
        int w = image.getWidth(), h = image.getHeight();
        int levels = 1;
        if (mipmaps) {
            int size = Math.max(w, h);
            while (size > 16 && levels < 8) {
                size >>= 1;
                levels++;
            }
        }
        GpuTexture texture = device.createTexture(label, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, TextureFormat.RGBA8, w, h, 1, levels);
        CommandEncoder encoder = device.createCommandEncoder();
        encoder.writeToTexture(texture, image, 0, 0, 0, 0, w, h, 0, 0);
        NativeImage level = image;
        for (int i = 1; i < levels; i++) {
            NativeImage next = halve(level);
            if (level != image) level.close();
            level = next;
            encoder.writeToTexture(texture, level, i, 0, 0, 0, level.getWidth(), level.getHeight(), 0, 0);
        }
        if (level != image) level.close();
        return new GpuImage(texture, w, h, mipmaps, linear);
    }

    /** 读本 mod jar 里的 PNG；读不到返回 null。 */
    public static @Nullable GpuImage fromJar(String path, boolean mipmaps) {
        try (InputStream in = ShaderFiles.open(path)) {
            if (in == null) {
                EndfieldLogin.LOG.warn("Missing texture {}", path);
                return null;
            }
            try (NativeImage image = NativeImage.read(in)) {
                return upload(path, image, mipmaps, true);
            }
        } catch (IOException e) {
            EndfieldLogin.LOG.warn("Failed to read texture {}", path, e);
            return null;
        }
    }

    /** 2x2 求平均缩小一半：颜色按 alpha 加权（等于预乘后平均再除回去），透明处的颜色不会渗进边缘。 */
    private static NativeImage halve(NativeImage src) {
        int w = Math.max(1, src.getWidth() / 2), h = Math.max(1, src.getHeight() / 2);
        NativeImage out = new NativeImage(w, h, false);
        int sw = src.getWidth(), sh = src.getHeight();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                long a = 0, r = 0, g = 0, b = 0, rr = 0, gg = 0, bb = 0;
                for (int dy = 0; dy < 2; dy++) {
                    for (int dx = 0; dx < 2; dx++) {
                        int p = src.getPixel(Math.min(sw - 1, x * 2 + dx), Math.min(sh - 1, y * 2 + dy));
                        int pa = p >>> 24, pr = (p >> 16) & 255, pg = (p >> 8) & 255, pb = p & 255;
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
                out.setPixel(x, y, outA << 24 | outR << 16 | outG << 8 | outB);
            }
        }
        return out;
    }

    public GpuTextureView view() {
        return view;
    }

    public GpuSampler sampler() {
        return sampler;
    }

    @Override
    public void close() {
        view.close();
        texture.close();
    }
}
