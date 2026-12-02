package dev.endfieldlogin.client.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.endfieldlogin.EndfieldLogin;
import dev.endfieldlogin.LoginConfig;
import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.server.packs.resources.Resource;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;

/**
 * 画面里会动的那一层，全部自己画，不经过实体渲染和游戏的着色器表（加载时它们都还没准备好）：
 *
 * <ol>
 *   <li><b>人</b>：Alex 的模型画进一张离屏贴图，只要蒙版（按 2 倍分辨率画，合成时再缩回来，剪影的边才不会有锯齿）。
 *       剪影是纯粹的形状，模型的纹理、明暗都不带进去。</li>
 *   <li><b>合成</b>：一个全屏方块。蒙版外画浅灰的底、往远处退去的点阵地面、光晕；蒙版里画全景图——
 *       用另一台只转不动的"风景相机"去采样，所以风景和人的镜头无关，像透过人形的窗口看出去。</li>
 * </ol>
 *
 * 结果是一张和窗口一样大的贴图，由启动画面当作普通图片画在最底层，上面再叠文字和图形。
 * 画完会把输出切回主画面，深度测试、背面剔除恢复成界面渲染时的样子。
 */
public final class LoginScene implements AutoCloseable {
    /** 人那张贴图最大边长：4K 窗口时不再加倍。 */
    private static final int MAX_MODEL_SIZE = 4096;

    /** 一帧要画成什么样，由启动画面按时间线算好交过来。 */
    public record Frame(
            Matrix4f projection, Matrix4f view, Vector3f eye,
            float time,
            float panoramaYaw, float panoramaPitch, float panoramaFov,
            float floorScroll, float floorAlpha,
            float flareX, float flareY, float flare,
            float titleBlend, float contour, float scanline,
            float rim,
            float glitch, float glitchSeed) {}

    private final AlexRig rig;
    private final CubePanorama panorama;
    private final GpuImage skin;
    private final ShaderInstance modelShader;
    private final ShaderInstance compositeShader;
    private @Nullable TextureTarget modelTarget;
    private @Nullable TextureTarget sceneTarget;

    public LoginScene(Minecraft mc, AlexRig rig) throws IOException {
        this.rig = rig;
        this.modelShader = ShaderFiles.load("login_model", DefaultVertexFormat.NEW_ENTITY);
        this.compositeShader = ShaderFiles.load("login_composite", DefaultVertexFormat.POSITION);
        this.panorama = CubePanorama.load(mc);
        this.skin = loadSkin(mc);
    }

    private static GpuImage loadSkin(Minecraft mc) {
        ResourceLocation id = ResourceLocation.tryParse(LoginConfig.skin());
        if (id == null) id = ResourceLocation.withDefaultNamespace("textures/entity/player/slim/alex.png");
        Optional<Resource> resource = mc.getResourceManager().getResource(id);
        try {
            InputStream in = null;
            if (resource.isPresent()) {
                in = resource.get().open();
            } else {
                IoSupplier<InputStream> vanilla = mc.getVanillaPackResources().getResource(PackType.CLIENT_RESOURCES, id);
                if (vanilla != null) in = vanilla.get();
            }
            if (in != null) {
                try (InputStream stream = in; NativeImage image = NativeImage.read(stream)) {
                    return GpuImage.upload(image, false, false);
                }
            }
            EndfieldLogin.LOG.warn("Skin {} not found", id);
        } catch (IOException e) {
            EndfieldLogin.LOG.warn("Failed to read skin {}", id, e);
        }
        try (NativeImage gray = new NativeImage(64, 64, false)) {
            gray.fillRect(0, 0, 64, 64, 0xFF808080);
            return GpuImage.upload(gray, false, false);
        }
    }

    /** 画这一帧，结果在 {@link #output()}。 */
    public void render(Frame f, int width, int height) {
        float ss = Math.min(2f, MAX_MODEL_SIZE / (float) Math.max(width, height));
        int mw = Math.max(1, Math.round(width * ss)), mh = Math.max(1, Math.round(height * ss));
        TextureTarget model = modelTarget = target(modelTarget, mw, mh, true);
        TextureTarget scene = sceneTarget = target(sceneTarget, width, height, false);

        Matrix4f viewProjection = new Matrix4f(f.projection()).mul(f.view());
        try {
            drawModel(model, viewProjection);
            composite(scene, model, viewProjection, f, width, height);
        } finally {
            Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.enableCull();
        }
    }

    private static TextureTarget target(@Nullable TextureTarget target, int w, int h, boolean depth) {
        if (target == null) {
            target = new TextureTarget(w, h, depth, Minecraft.ON_OSX);
            target.setFilterMode(GL11.GL_LINEAR);
        } else if (target.width != w || target.height != h) {
            target.resize(w, h, Minecraft.ON_OSX);
            target.setFilterMode(GL11.GL_LINEAR);
        }
        return target;
    }

    private void drawModel(RenderTarget target, Matrix4f viewProjection) {
        RenderSystem.depthMask(true);
        target.setClearColor(0, 0, 0, 0);
        target.clear(Minecraft.ON_OSX);
        target.bindWrite(true);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();

        rig.pose();
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
        rig.emit(builder);
        MeshData mesh = builder.build();
        if (mesh == null) return;
        modelShader.safeGetUniform("ViewProj").set(viewProjection);
        modelShader.setSampler("Skin", skin.id());
        RenderSystem.setShader(() -> modelShader);
        BufferUploader.drawWithShader(mesh);
    }

    private void composite(RenderTarget scene, RenderTarget model, Matrix4f viewProjection, Frame f, int width, int height) {
        scene.bindWrite(true);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.disableBlend();

        Matrix4f inverse = new Matrix4f(viewProjection).invert();
        // 原版画全景时模型视图矩阵是 Rx(π)·Rx(俯仰)·Ry(转角)，这里要的是它的逆：把风景相机里的视线转回立方体的方向
        Matrix4f panoramaRotation = new Matrix4f()
                .rotationX((float) Math.PI)
                .rotateX((float) Math.toRadians(f.panoramaPitch()))
                .rotateY((float) Math.toRadians(f.panoramaYaw()))
                .invert();
        float tanHalf = (float) Math.tan(Math.toRadians(f.panoramaFov()) / 2);
        ShaderInstance s = compositeShader;
        s.safeGetUniform("InvViewProj").set(inverse);
        s.safeGetUniform("PanoRot").set(panoramaRotation);
        s.safeGetUniform("CamPos").set(f.eye().x, f.eye().y, f.eye().z, f.time());
        s.safeGetUniform("Screen").set((float) width, (float) height, 1f / width, 1f / height);
        s.safeGetUniform("Pano").set(tanHalf, width / (float) height, f.floorScroll(), f.floorAlpha());
        s.safeGetUniform("Flare").set(f.flareX(), f.flareY(), f.flare(), f.titleBlend());
        // 1.21.1 的深度是 -1 到 1
        s.safeGetUniform("Look").set(f.contour(), f.scanline(), -1f, f.rim());
        s.safeGetUniform("RimColor").set(0.86f, 0.93f, 1.0f, 0f);
        s.safeGetUniform("Glitch").set(f.glitch(), f.glitchSeed(), 0f, 0f);
        s.setSampler("ModelSampler", model.getColorTextureId());
        for (int i = 0; i < 6; i++) s.setSampler("Face" + i, panorama.face(i));

        RenderSystem.setShader(() -> compositeShader);
        BufferBuilder quad = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        quad.addVertex(-1, -1, 0);
        quad.addVertex(1, -1, 0);
        quad.addVertex(1, 1, 0);
        quad.addVertex(-1, 1, 0);
        BufferUploader.drawWithShader(quad.buildOrThrow());
    }

    /** 合成好的画面（GL 贴图名），还没画过时是 0。 */
    public int output() {
        return sceneTarget == null ? 0 : sceneTarget.getColorTextureId();
    }

    @Override
    public void close() {
        if (modelTarget != null) modelTarget.destroyBuffers();
        if (sceneTarget != null) sceneTarget.destroyBuffers();
        modelTarget = sceneTarget = null;
        modelShader.close();
        compositeShader.close();
        panorama.close();
        skin.close();
    }
}
