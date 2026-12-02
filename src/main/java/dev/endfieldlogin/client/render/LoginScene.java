package dev.endfieldlogin.client.render;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.buffers.Std140SizeCalculator;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.endfieldlogin.EndfieldLogin;
import dev.endfieldlogin.LoginConfig;
import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.Resource;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

/**
 * 画面里会动的那一层，全部自己画，不经过实体渲染和原版着色器（加载时它们都还没准备好）：
 *
 * <ol>
 *   <li><b>人</b>：Alex 的模型画进一张离屏贴图，只要蒙版（按 2 倍分辨率画，合成时再缩回来，剪影的边才不会有锯齿）。
 *       剪影是纯粹的形状，模型的纹理、明暗都不带进去。</li>
 *   <li><b>合成</b>：一个全屏通道。蒙版外画浅灰的底、往远处退去的点阵地面、光晕；蒙版里画全景图——
 *       用另一台只转不动的"风景相机"去采样立方体贴图，所以风景和人的镜头无关，像透过人形的窗口看出去。</li>
 * </ol>
 *
 * 结果是一张和窗口一样大的贴图，由启动画面当作普通图片画在界面最底层，上面再叠文字和图形。
 */
public final class LoginScene implements AutoCloseable {
    private static final RenderPipeline MODEL = RenderPipeline.builder()
            .withLocation(EndfieldLogin.id("pipeline/login_model"))
            .withVertexShader(EndfieldLogin.id("login/model"))
            .withFragmentShader(EndfieldLogin.id("login/model"))
            .withSampler("Skin")
            .withUniform("LoginModel", UniformType.UNIFORM_BUFFER)
            .withVertexFormat(DefaultVertexFormat.ENTITY, VertexFormat.Mode.QUADS)
            .withDepthStencilState(DepthStencilState.DEFAULT)
            .build();
    private static final RenderPipeline COMPOSITE = RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
            .withLocation(EndfieldLogin.id("pipeline/login_composite"))
            .withVertexShader(EndfieldLogin.id("login/fullscreen"))
            .withFragmentShader(EndfieldLogin.id("login/composite"))
            .withSampler("ModelSampler")
            .withSampler("PanoramaSampler")
            .withUniform("LoginScene", UniformType.UNIFORM_BUFFER)
            .build();
    private static final int MODEL_UBO = new Std140SizeCalculator().putMat4f().get();
    private static final int SCENE_UBO = new Std140SizeCalculator().putMat4f().putMat4f()
            .putVec4().putVec4().putVec4().putVec4().putVec4().putVec4().putVec4().get();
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
    private final ByteBufferBuilder vertices = new ByteBufferBuilder(32 * 1024);
    private final MappableRingBuffer modelUniforms = new MappableRingBuffer(() -> "endfield_login model", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, MODEL_UBO);
    private final MappableRingBuffer sceneUniforms = new MappableRingBuffer(() -> "endfield_login scene", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, SCENE_UBO);
    private @Nullable RenderTarget modelTarget;
    private @Nullable RenderTarget sceneTarget;
    private boolean broken;

    public LoginScene(Minecraft mc, AlexRig rig) {
        this.rig = rig;
        this.panorama = CubePanorama.load(mc);
        this.skin = loadSkin(mc);
    }

    private static GpuImage loadSkin(Minecraft mc) {
        Identifier id = Identifier.tryParse(LoginConfig.skin());
        if (id == null) id = Identifier.withDefaultNamespace("textures/entity/player/slim/alex.png");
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
                    return GpuImage.upload("endfield_login skin", image, false, false);
                }
            }
            EndfieldLogin.LOG.warn("Skin {} not found", id);
        } catch (IOException e) {
            EndfieldLogin.LOG.warn("Failed to read skin {}", id, e);
        }
        try (NativeImage gray = new NativeImage(64, 64, false)) {
            gray.fillRect(0, 0, 64, 64, 0xFF808080);
            return GpuImage.upload("endfield_login skin", gray, false, false);
        }
    }

    /** 画这一帧；画不出来（着色器编不过）返回 false，启动画面退回纯色底。 */
    public boolean render(Frame f, int width, int height) {
        if (broken) return false;
        if (!ShaderFiles.ensure(MODEL) || !ShaderFiles.ensure(COMPOSITE)) {
            EndfieldLogin.LOG.error("Login screen shaders failed to compile; falling back to a plain screen");
            broken = true;
            return false;
        }
        float ss = Math.min(2f, MAX_MODEL_SIZE / (float) Math.max(width, height));
        int mw = Math.max(1, Math.round(width * ss)), mh = Math.max(1, Math.round(height * ss));
        RenderTarget model = modelTarget = target(modelTarget, "endfield_login model", mw, mh, true);
        RenderTarget scene = sceneTarget = target(sceneTarget, "endfield_login scene", width, height, false);

        Matrix4f viewProjection = new Matrix4f(f.projection()).mul(f.view());
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        drawModel(encoder, model, viewProjection, f);
        composite(encoder, scene, model, viewProjection, f, width, height);
        modelUniforms.rotate();
        sceneUniforms.rotate();
        return true;
    }

    private static RenderTarget target(@Nullable RenderTarget target, String label, int w, int h, boolean depth) {
        if (target == null) return new TextureTarget(label, w, h, depth);
        if (target.width != w || target.height != h) target.resize(w, h);
        return target;
    }

    private void drawModel(CommandEncoder encoder, RenderTarget target, Matrix4f viewProjection, Frame f) {
        rig.pose();
        BufferBuilder builder = new BufferBuilder(vertices, VertexFormat.Mode.QUADS, DefaultVertexFormat.ENTITY);
        rig.emit(builder);
        try (MeshData mesh = builder.build()) {
            try (GpuBuffer.MappedView view = encoder.mapBuffer(modelUniforms.currentBuffer(), false, true)) {
                Std140Builder.intoBuffer(view.data()).putMat4f(viewProjection);
            }
            if (mesh == null) {
                encoder.clearColorAndDepthTextures(target.getColorTexture(), 0, target.getDepthTexture(), 1.0);
                return;
            }
            GpuBuffer vertexBuffer = DefaultVertexFormat.ENTITY.uploadImmediateVertexBuffer(mesh.vertexBuffer());
            RenderSystem.AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
            int indexCount = mesh.drawState().indexCount();
            GpuBuffer indexBuffer = indices.getBuffer(indexCount);
            try (RenderPass pass = encoder.createRenderPass(() -> "endfield_login model", target.getColorTextureView(), OptionalInt.of(0),
                    target.getDepthTextureView(), OptionalDouble.of(1.0))) {
                pass.setPipeline(MODEL);
                pass.setUniform("LoginModel", modelUniforms.currentBuffer());
                pass.bindTexture("Skin", skin.view(), skin.sampler());
                pass.setVertexBuffer(0, vertexBuffer);
                pass.setIndexBuffer(indexBuffer, indices.type());
                pass.drawIndexed(0, 0, indexCount, 1);
            }
        }
    }

    private void composite(CommandEncoder encoder, RenderTarget scene, RenderTarget model, Matrix4f viewProjection, Frame f, int width, int height) {
        Matrix4f inverse = new Matrix4f(viewProjection).invert();
        // 原版画全景时模型视图矩阵是 Rx(π)·Rx(俯仰)·Ry(转角)，这里要的是它的逆：把风景相机里的视线转回立方体的方向
        Matrix4f panoramaRotation = new Matrix4f()
                .rotationX((float) Math.PI)
                .rotateX((float) Math.toRadians(f.panoramaPitch()))
                .rotateY((float) Math.toRadians(f.panoramaYaw()))
                .invert();
        boolean zeroToOne = RenderSystem.getDevice().isZZeroToOne();
        float tanHalf = (float) Math.tan(Math.toRadians(f.panoramaFov()) / 2);
        try (GpuBuffer.MappedView view = encoder.mapBuffer(sceneUniforms.currentBuffer(), false, true)) {
            Std140Builder.intoBuffer(view.data())
                    .putMat4f(inverse)
                    .putMat4f(panoramaRotation)
                    .putVec4(f.eye().x, f.eye().y, f.eye().z, f.time())
                    .putVec4(width, height, 1f / width, 1f / height)
                    .putVec4(tanHalf, width / (float) height, f.floorScroll(), f.floorAlpha())
                    .putVec4(f.flareX(), f.flareY(), f.flare(), f.titleBlend())
                    .putVec4(f.contour(), f.scanline(), zeroToOne ? 0 : -1, f.rim())
                    .putVec4(0.86f, 0.93f, 1.0f, 0)
                    .putVec4(f.glitch(), f.glitchSeed(), 0, 0);
        }
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        try (RenderPass pass = encoder.createRenderPass(() -> "endfield_login composite", scene.getColorTextureView(), OptionalInt.empty())) {
            pass.setPipeline(COMPOSITE);
            pass.setUniform("LoginScene", sceneUniforms.currentBuffer());
            pass.bindTexture("ModelSampler", model.getColorTextureView(), linear);
            pass.bindTexture("PanoramaSampler", panorama.view(), panorama.sampler());
            pass.draw(0, 3);
        }
    }

    public @Nullable GpuTextureView output() {
        return sceneTarget == null ? null : sceneTarget.getColorTextureView();
    }

    @Override
    public void close() {
        if (modelTarget != null) modelTarget.destroyBuffers();
        if (sceneTarget != null) sceneTarget.destroyBuffers();
        modelTarget = sceneTarget = null;
        modelUniforms.close();
        sceneUniforms.close();
        vertices.close();
        panorama.close();
        skin.close();
    }
}
