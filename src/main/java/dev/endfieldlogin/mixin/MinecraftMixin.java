package dev.endfieldlogin.mixin;

import dev.endfieldlogin.client.LoginOverlay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Overlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * 构造函数里只有一处 {@code setOverlay}：首次加载资源时的那块 Mojang 加载画面。
 * 在这里把它换掉，之后 F3+T、切换资源包时走的是 {@code reloadResourcePacks}，不经过这里，保持原版。
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @ModifyArg(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;setOverlay(Lnet/minecraft/client/gui/screens/Overlay;)V"))
    private Overlay endfieldLogin$replaceStartupOverlay(Overlay overlay) {
        return LoginOverlay.replaceStartup((Minecraft) (Object) this, overlay);
    }
}
