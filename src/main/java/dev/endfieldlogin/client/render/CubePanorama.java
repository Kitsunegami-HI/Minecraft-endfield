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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.neoforged.fml.loading.FMLPaths;
import org.jspecify.annotations.Nullable;

/**
 * 剪影里那片风景：一张立方体贴图，和原版标题界面的全景图同一种（六张图 panorama_0..5）。按下面的顺序找，第一个找齐六张的胜出：
 *
 * <ol>
 *   <li>{@code config/endfield_login/panorama_0.png .. panorama_5.png}：整合包作者直接放文件，最省事；</li>
 *   <li>资源包里的 {@code endfield_login:textures/gui/login/panorama_N.png}：想让登录画面和标题界面用不同风景时用；</li>
 *   <li>资源包里的 {@code minecraft:textures/gui/title/background/panorama_N.png}：也就是标题界面的全景图，资源包换了它这里跟着换。</li>
 * </ol>
 *
 * <p>首次加载时资源包已经打开（重载开始时就换上了），只是贴图还没登记，所以这里直接从资源管理器读文件。
 * 六个面拼贴的顺序、上下翻转与原版 {@code CubeMapTexture} 一致，着色器里也就按原版的方向采样。
 */
public final class CubePanorama implements AutoCloseable {
    private static final String[] SUFFIXES = {"_1.png", "_3.png", "_5.png", "_4.png", "_0.png", "_2.png"};
    private final GpuTexture texture;
    private final GpuTextureView view;
    private final GpuSampler sampler;

    private CubePanorama(GpuTexture texture) {
        this.texture = texture;
        this.view = RenderSystem.getDevice().createTextureView(texture);
        this.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
    }

    public static CubePanorama load(Minecraft mc) {
        NativeImage[] faces = fromConfig();
        if (faces == null) faces = fromResources(mc, EndfieldLogin.id("textures/gui/login/panorama"));
        if (faces == null) faces = fromResources(mc, Identifier.withDefaultNamespace("textures/gui/title/background/panorama"));
        if (faces == null) {
            EndfieldLogin.LOG.warn("No panorama found, using a plain sky");
            faces = plainSky();
        }
        try {
            return upload(faces);
        } finally {
            for (NativeImage face : faces) face.close();
        }
    }

    private static NativeImage @Nullable [] fromConfig() {
        Path dir = FMLPaths.CONFIGDIR.get().resolve(EndfieldLogin.ID);
        NativeImage[] faces = new NativeImage[6];
        for (int i = 0; i < 6; i++) {
            Path file = dir.resolve("panorama" + SUFFIXES[i]);
            if (!Files.isRegularFile(file)) return closeAll(faces);
            try (InputStream in = Files.newInputStream(file)) {
                faces[i] = NativeImage.read(in);
            } catch (IOException e) {
                EndfieldLogin.LOG.warn("Failed to read {}", file, e);
                return closeAll(faces);
            }
        }
        EndfieldLogin.LOG.info("Login panorama from {}", dir);
        return sameSize(faces) ? faces : closeAll(faces);
    }

    private static NativeImage @Nullable [] fromResources(Minecraft mc, Identifier base) {
        NativeImage[] faces = new NativeImage[6];
        for (int i = 0; i < 6; i++) {
            Optional<Resource> resource = mc.getResourceManager().getResource(base.withSuffix(SUFFIXES[i]));
            if (resource.isEmpty()) return closeAll(faces);
            try (InputStream in = resource.get().open()) {
                faces[i] = NativeImage.read(in);
            } catch (IOException e) {
                EndfieldLogin.LOG.warn("Failed to read {}", base.withSuffix(SUFFIXES[i]), e);
                return closeAll(faces);
            }
        }
        return sameSize(faces) ? faces : closeAll(faces);
    }

    private static boolean sameSize(NativeImage[] faces) {
        for (NativeImage face : faces) {
            if (face.getWidth() != faces[0].getWidth() || face.getHeight() != faces[0].getHeight() || face.getWidth() != face.getHeight()) {
                EndfieldLogin.LOG.warn("Panorama faces must be square and the same size");
                return false;
            }
        }
        return true;
    }

    private static NativeImage @Nullable [] closeAll(NativeImage[] faces) {
        for (NativeImage face : faces) {
            if (face != null) face.close();
        }
        return null;
    }

    /** 找不到任何全景图时的天空：上蓝下灰的渐变。 */
    private static NativeImage[] plainSky() {
        NativeImage[] faces = new NativeImage[6];
        for (int i = 0; i < 6; i++) {
            NativeImage img = new NativeImage(16, 16, false);
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    // panorama_4 是天顶、panorama_5 是地面；侧面按高度渐变（图的上边是天）
                    float t = SUFFIXES[i].equals("_4.png") ? 0 : SUFFIXES[i].equals("_5.png") ? 1 : y / 15f;
                    int r = (int) (110 + 90 * t), g = (int) (165 + 60 * t), b = (int) (230 - 10 * t);
                    img.setPixel(x, y, 0xFF000000 | r << 16 | g << 8 | b);
                }
            }
            faces[i] = img;
        }
        return faces;
    }

    private static CubePanorama upload(NativeImage[] faces) {
        int size = faces[0].getWidth();
        GpuDevice device = RenderSystem.getDevice();
        GpuTexture texture = device.createTexture("endfield_login panorama",
                GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_CUBEMAP_COMPATIBLE, TextureFormat.RGBA8, size, size, 6, 1);
        CommandEncoder encoder = device.createCommandEncoder();
        try (NativeImage flipped = new NativeImage(size, size, false)) {
            for (int i = 0; i < 6; i++) {
                // 原版拼贴时把每个面上下翻转（copyRect 的 swapY），这里一样
                faces[i].copyRect(flipped, 0, 0, 0, 0, size, size, false, true);
                encoder.writeToTexture(texture, flipped, 0, i, 0, 0, size, size, 0, 0);
            }
        }
        return new CubePanorama(texture);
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
