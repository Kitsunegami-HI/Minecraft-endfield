package dev.endfieldlogin.client;

import dev.endfieldlogin.EndfieldLogin;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.lwjgl.glfw.GLFW;

/**
 * 加载画面盖在最上面时，原版不把点击交给任何界面，但 NeoForge 的鼠标事件照样会发出来：在这里接住"点击任意位置继续"。
 * 回车、空格、小键盘回车也算。
 */
@EventBusSubscriber(modid = EndfieldLogin.ID, value = Dist.CLIENT)
public final class LoginEvents {
    private static final List<LoginOverlay> PENDING = new ArrayList<>();

    private LoginEvents() {}

    @SubscribeEvent
    static void mouse(InputEvent.MouseButton.Pre event) {
        if (Minecraft.getInstance().getOverlay() instanceof LoginOverlay overlay) {
            if (event.getAction() == GLFW.GLFW_PRESS) overlay.requestContinue();
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    static void key(InputEvent.Key event) {
        if (event.getAction() != GLFW.GLFW_PRESS) return;
        Minecraft mc = Minecraft.getInstance();
        int key = event.getKey();
        if (mc.getOverlay() instanceof LoginOverlay overlay) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_SPACE) overlay.requestContinue();
        } else if (LoginDebug.replayEnabled() && key == GLFW.GLFW_KEY_F9 && mc.getOverlay() == null) {
            LoginDebug.replay(mc);
        }
    }

    /** 加载画面撤下的那一帧它的贴图还要被画出来，所以等这一帧画完再释放。 */
    static void disposeLater(LoginOverlay overlay) {
        if (!PENDING.contains(overlay)) PENDING.add(overlay);
    }

    @SubscribeEvent
    static void frameDone(RenderFrameEvent.Post event) {
        if (PENDING.isEmpty()) return;
        for (LoginOverlay overlay : PENDING) overlay.dispose();
        PENDING.clear();
    }
}
