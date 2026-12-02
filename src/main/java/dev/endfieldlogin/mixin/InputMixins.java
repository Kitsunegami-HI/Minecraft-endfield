package dev.endfieldlogin.mixin;

import dev.endfieldlogin.client.LoginOverlay;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * "点击任意位置继续"。1.21.1 的 NeoForge 游戏事件总线要等模组全部加载完才开始派发，而那要等启动画面把结果交给游戏，
 * 启动那一次收不到输入事件；所以直接在原版处理鼠标、键盘的入口接住。原版在加载画面盖着时本来就不把输入交给界面。
 */
public final class InputMixins {
    private InputMixins() {}

    @Mixin(MouseHandler.class)
    public abstract static class Mouse {
        @Inject(method = "onPress", at = @At("HEAD"))
        private void endfieldLogin$click(long window, int button, int action, int mods, CallbackInfo ci) {
            if (action == GLFW.GLFW_PRESS && Minecraft.getInstance().getOverlay() instanceof LoginOverlay overlay) overlay.requestContinue();
        }
    }

    @Mixin(KeyboardHandler.class)
    public abstract static class Keyboard {
        @Inject(method = "keyPress", at = @At("HEAD"))
        private void endfieldLogin$key(long window, int key, int scanCode, int action, int modifiers, CallbackInfo ci) {
            if (action != GLFW.GLFW_PRESS || !(Minecraft.getInstance().getOverlay() instanceof LoginOverlay overlay)) return;
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_SPACE) overlay.requestContinue();
        }
    }
}
