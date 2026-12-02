package dev.endfieldlogin;

import java.util.function.Supplier;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 客户端配置 {@code config/endfield_login-client.toml}。启动画面出现时 mod 已经加载完，配置已经读进来了；
 * 万一没读到（文件坏了之类），一律按默认值走，不让启动画面因为配置出错。
 */
public final class LoginConfig {
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue ENABLED;
    private static final ModConfigSpec.BooleanValue CLICK_TO_CONTINUE;
    private static final ModConfigSpec.DoubleValue PANORAMA_SPEED;
    private static final ModConfigSpec.ConfigValue<String> SKIN;
    private static final ModConfigSpec.BooleanValue SLIM;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        ENABLED = b.comment("Replace the startup loading screen. 是否替换启动时的加载画面。")
                .define("enabled", true);
        CLICK_TO_CONTINUE = b.comment("Wait for a click after loading. 加载完成后等待点击再进入标题界面；关掉则自动进入。")
                .define("clickToContinue", true);
        PANORAMA_SPEED = b.comment("How fast the scenery inside the silhouette scrolls, degrees per second. 剪影里风景横向滚动的速度（度/秒）。",
                        "The scenery is config/endfield_login/panorama_0..5.png if present, else the resource-pack/vanilla title panorama.",
                        "风景图优先读 config/endfield_login/panorama_0..5.png，没有就用资源包或原版的标题全景图。")
                .defineInRange("panoramaSpeed", 4.0, 0.0, 60.0);
        SKIN = b.comment("Skin texture of the sitting character. 坐着的角色用的皮肤贴图。")
                .define("skin", "minecraft:textures/entity/player/slim/alex.png");
        SLIM = b.comment("Use the slim (Alex) arm model. 是否用细手臂模型。")
                .define("slimArms", true);
        SPEC = b.build();
    }

    private LoginConfig() {}

    public static boolean enabled() {
        return read(ENABLED::get, true);
    }

    public static boolean clickToContinue() {
        return read(CLICK_TO_CONTINUE::get, true);
    }

    public static float panoramaSpeed() {
        return read(() -> PANORAMA_SPEED.get().floatValue(), 4f);
    }

    public static String skin() {
        return read(SKIN::get, "minecraft:textures/entity/player/slim/alex.png");
    }

    public static boolean slimArms() {
        return read(SLIM::get, true);
    }

    private static <T> T read(Supplier<T> value, T fallback) {
        try {
            return SPEC.isLoaded() ? value.get() : fallback;
        } catch (RuntimeException e) {
            return fallback;
        }
    }
}
