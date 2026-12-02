package dev.endfieldlogin.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.endfieldlogin.client.render.GpuImage;
import dev.endfieldlogin.client.render.TextBaker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.jetbrains.annotations.Nullable;

/**
 * 按屏幕像素直接画图形（立即模式，用加载时就已经编好的 GUI 着色器）。界面坐标按界面缩放放大过，动画要亚像素级的平滑，
 * 所以把界面的变换缩回像素单位，坐标都用浮点。纯色方块攒在一起一次画，遇到贴图先把攒的画掉，先后顺序不会乱。
 */
final class Ui {
    /** 屏幕像素宽高。 */
    final float w, h;
    /** 1080p 下的 1 像素在这块屏幕上是多少像素。 */
    final float s;
    private final Matrix4f base;
    private @Nullable BufferBuilder fills;

    Ui(GuiGraphics g, double guiScale, int width, int height) {
        this.w = width;
        this.h = height;
        this.s = height / 1080f;
        float inv = (float) (1 / guiScale);
        this.base = new Matrix4f(g.pose().last().pose()).scale(inv, inv, 1);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
    }

    /** 画完之后：把攒着的画掉，状态还给界面。 */
    void end() {
        flushFills();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
        RenderSystem.defaultBlendFunc();
    }

    void rect(float x0, float y0, float x1, float y1, int argb) {
        if (x1 <= x0 || y1 <= y0 || (argb >>> 24) == 0) return;
        if (fills == null) fills = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        fills.addVertex(base, x0, y0, 0).setColor(argb);
        fills.addVertex(base, x0, y1, 0).setColor(argb);
        fills.addVertex(base, x1, y1, 0).setColor(argb);
        fills.addVertex(base, x1, y0, 0).setColor(argb);
    }

    private void flushFills() {
        if (fills == null) return;
        MeshData mesh = fills.build();
        fills = null;
        if (mesh == null) return;
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferUploader.drawWithShader(mesh);
    }

    void image(int texture, float x, float y, float width, float height, float u0, float u1, float v0, float v1, int argb) {
        if (texture == 0 || width <= 0 || height <= 0 || (argb >>> 24) == 0) return;
        quad(base, texture, x, y, width, height, u0, u1, v0, v1, argb);
    }

    void image(GpuImage img, float x, float y, float width, float height, int argb) {
        image(img.id(), x, y, width, height, 0, 1, 0, 1, argb);
    }

    void image(GpuImage img, float x, float y, float width, float height, float u0, float u1, float v0, float v1, int argb) {
        image(img.id(), x, y, width, height, u0, u1, v0, v1, argb);
    }

    /** 绕图片中心转 {@code radians} 画。 */
    void imageRotated(GpuImage img, float cx, float cy, float size, float radians, int argb) {
        Matrix4f m = new Matrix4f(base).translate(cx, cy, 0).rotateZ(radians);
        quad(m, img.id(), -size / 2, -size / 2, size, size, 0, 1, 0, 1, argb);
    }

    private void quad(Matrix4f m, int texture, float x, float y, float width, float height, float u0, float u1, float v0, float v1, int argb) {
        flushFills();
        RenderSystem.setShaderTexture(0, texture);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        b.addVertex(m, x, y, 0).setUv(u0, v0).setColor(argb);
        b.addVertex(m, x, y + height, 0).setUv(u0, v1).setColor(argb);
        b.addVertex(m, x + width, y + height, 0).setUv(u1, v1).setColor(argb);
        b.addVertex(m, x + width, y, 0).setUv(u1, v0).setColor(argb);
        BufferUploader.drawWithShader(b.buildOrThrow());
    }

    /** 画一行字。{@code anchor} 0 左对齐、0.5 居中、1 右对齐；{@code baseline} 是基线的 y。 */
    float text(TextBaker.@Nullable Baked t, float x, float baseline, float anchor, int argb) {
        if (t == null) return 0;
        float left = x - t.advance() * anchor;
        image(t.image(), left, baseline - t.ascent(), t.image().width, t.image().height, argb);
        return t.advance();
    }

    static int argb(float alpha, int rgb) {
        int a = Math.round(Math.max(0, Math.min(1, alpha)) * 255);
        return a << 24 | (rgb & 0xFFFFFF);
    }
}
