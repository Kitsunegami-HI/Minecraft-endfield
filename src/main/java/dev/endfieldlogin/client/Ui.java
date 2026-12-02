package dev.endfieldlogin.client;

import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import dev.endfieldlogin.client.render.GpuImage;
import dev.endfieldlogin.client.render.TextBaker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fStack;

/**
 * 按屏幕像素画图形。界面坐标是整数而且按界面缩放放大过，动画要亚像素级的平滑，
 * 所以每次都把位姿矩阵缩回像素单位、平移缩放到目标矩形，再画一个 0..1 的单位方块。
 */
final class Ui {
    final GuiGraphicsExtractor g;
    /** 屏幕像素宽高。 */
    final float w, h;
    /** 1080p 下的 1 像素在这块屏幕上是多少像素。 */
    final float s;
    private final float inv;

    Ui(GuiGraphicsExtractor g, int guiScale, int width, int height) {
        this.g = g;
        this.w = width;
        this.h = height;
        this.s = height / 1080f;
        this.inv = 1f / guiScale;
    }

    private Matrix3x2fStack begin(float x, float y, float width, float height) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.scale(inv, inv);
        pose.translate(x, y);
        pose.scale(width, height);
        return pose;
    }

    void rect(float x0, float y0, float x1, float y1, int argb) {
        if (x1 <= x0 || y1 <= y0 || (argb >>> 24) == 0) return;
        Matrix3x2fStack pose = begin(x0, y0, x1 - x0, y1 - y0);
        g.fill(0, 0, 1, 1, argb);
        pose.popMatrix();
    }

    void image(GpuTextureView view, GpuSampler sampler, float x, float y, float width, float height, float u0, float u1, float v0, float v1, int argb) {
        if (width <= 0 || height <= 0 || (argb >>> 24) == 0) return;
        Matrix3x2fStack pose = begin(x, y, width, height);
        g.submitGuiElementRenderState(new BlitRenderState(RenderPipelines.GUI_TEXTURED, TextureSetup.singleTexture(view, sampler),
                new Matrix3x2f(pose), 0, 0, 1, 1, u0, u1, v0, v1, argb, null));
        pose.popMatrix();
    }

    void image(GpuImage img, float x, float y, float width, float height, int argb) {
        image(img.view(), img.sampler(), x, y, width, height, 0, 1, 0, 1, argb);
    }

    /** 绕图片中心转 {@code radians} 画。 */
    void imageRotated(GpuImage img, float cx, float cy, float size, float radians, int argb) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.scale(inv, inv);
        pose.translate(cx, cy);
        pose.rotate(radians);
        pose.translate(-size / 2, -size / 2);
        pose.scale(size, size);
        g.submitGuiElementRenderState(new BlitRenderState(RenderPipelines.GUI_TEXTURED, TextureSetup.singleTexture(img.view(), img.sampler()),
                new Matrix3x2f(pose), 0, 0, 1, 1, 0, 1, 0, 1, argb, null));
        pose.popMatrix();
    }

    /** 画一行字。{@code anchor} 0 左对齐、0.5 居中、1 右对齐；{@code baseline} 是基线的 y。 */
    float text(TextBaker.Baked t, float x, float baseline, float anchor, int argb) {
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
