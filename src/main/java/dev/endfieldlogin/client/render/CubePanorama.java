package dev.endfieldlogin.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import dev.endfieldlogin.EndfieldLogin;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

/**
 * 剪影里那片风景：和原版标题界面同一种全景图（六张图 panorama_0..5）。1.21.1 的原版 {@code CubeMap} 就是六张独立的贴图，
 * 这里也一样，合成着色器按方向自己挑面采样。按下面的顺序找，第一个找齐六张的胜出：
 *
 * <ol>
 *   <li>{@code config/endfield_login/panorama_0.png .. panorama_5.png}：整合包作者直接放文件，最省事；</li>
 *   <li>资源包里的 {@code endfield_login:textures/gui/login/panorama_N.png}：想让登录画面和标题界面用不同风景时用；</li>
 *   <li>资源包里的 {@code minecraft:textures/gui/title/background/panorama_N.png}：也就是标题界面的全景图，资源包换了它这里跟着换。</li>
 * </ol>
 *
 * <p>首次加载时资源包已经打开（重载开始时就换上了），只是贴图还没登记，所以这里直接从资源管理器读文件。
 */
public final class CubePanorama implements AutoCloseable {
    private final GpuImage[] faces;

    private CubePanorama(GpuImage[] faces) {
        this.faces = faces;
    }

    public static CubePanorama load(Minecraft mc) {
        NativeImage[] images = fromConfig();
        if (images == null) images = fromResources(mc, EndfieldLogin.id("textures/gui/login/panorama"));
        if (images == null) images = fromResources(mc, ResourceLocation.withDefaultNamespace("textures/gui/title/background/panorama"));
        if (images == null) {
            EndfieldLogin.LOG.warn("No panorama found, using a plain sky");
            images = plainSky();
        }
        GpuImage[] faces = new GpuImage[6];
        try {
            for (int i = 0; i < 6; i++) faces[i] = GpuImage.upload(images[i], false, true);
        } finally {
            for (NativeImage image : images) image.close();
        }
        return new CubePanorama(faces);
    }

    private static NativeImage @Nullable [] fromConfig() {
        Path dir = FMLPaths.CONFIGDIR.get().resolve(EndfieldLogin.ID);
        NativeImage[] faces = new NativeImage[6];
        for (int i = 0; i < 6; i++) {
            Path file = dir.resolve("panorama_" + i + ".png");
            if (!Files.isRegularFile(file)) return closeAll(faces);
            try (InputStream in = Files.newInputStream(file)) {
                faces[i] = NativeImage.read(in);
            } catch (IOException e) {
                EndfieldLogin.LOG.warn("Failed to read {}", file, e);
                return closeAll(faces);
            }
        }
        EndfieldLogin.LOG.info("Login panorama from {}", dir);
        return faces;
    }

    private static NativeImage @Nullable [] fromResources(Minecraft mc, ResourceLocation base) {
        NativeImage[] faces = new NativeImage[6];
        for (int i = 0; i < 6; i++) {
            ResourceLocation id = base.withSuffix("_" + i + ".png");
            Optional<Resource> resource = mc.getResourceManager().getResource(id);
            if (resource.isEmpty()) return closeAll(faces);
            try (InputStream in = resource.get().open()) {
                faces[i] = NativeImage.read(in);
            } catch (IOException e) {
                EndfieldLogin.LOG.warn("Failed to read {}", id, e);
                return closeAll(faces);
            }
        }
        return faces;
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
                    float t = i == 4 ? 0 : i == 5 ? 1 : y / 15f;
                    int r = (int) (110 + 90 * t), g = (int) (165 + 60 * t), b = (int) (230 - 10 * t);
                    img.setPixelRGBA(x, y, 0xFF000000 | b << 16 | g << 8 | r);
                }
            }
            faces[i] = img;
        }
        return faces;
    }

    /** 第 {@code i} 面（panorama_i）的贴图名。 */
    public int face(int i) {
        return faces[i].id();
    }

    @Override
    public void close() {
        for (GpuImage face : faces) face.close();
    }
}
