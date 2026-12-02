package dev.endfieldlogin.mixin;

import net.neoforged.fml.earlydisplay.DisplayWindow;
import net.neoforged.fml.loading.progress.ProgressMeter;
import net.neoforged.neoforge.client.loading.NeoForgeLoadingOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** NeoForge 的启动加载画面手里的早期窗口：换掉它以后，结束时要由我们来关。 */
@Mixin(NeoForgeLoadingOverlay.class)
public interface NeoForgeLoadingOverlayAccessor {
    @Accessor("displayWindow")
    DisplayWindow endfieldLogin$displayWindow();

    @Accessor("progressMeter")
    ProgressMeter endfieldLogin$progressMeter();
}
