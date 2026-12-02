package dev.endfieldlogin.client;

import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.util.Mth;
import net.minecraft.util.Unit;
import net.minecraft.util.Util;

/**
 * 开发和调画面时用的开关，系统属性 {@code -Dendfield_login.debug=...}（逗号分隔）：
 *
 * <ul>
 *   <li>{@code minload=秒}：加载段至少放这么久（开发环境里加载太快，来不及看）；</li>
 *   <li>{@code replay}：在标题界面按 F9 重放一遍整个启动画面（用一个按时间走完的假加载）；</li>
 *   <li>{@code speed=倍数}：整个画面的时间流速，0.25 就是四倍慢放，看过场用。</li>
 * </ul>
 */
final class LoginDebug {
    private static final String FLAGS = System.getProperty("endfield_login.debug", "").toLowerCase(Locale.ROOT);

    private LoginDebug() {}

    static float minLoadingSeconds() {
        for (String flag : FLAGS.split(",")) {
            flag = flag.trim();
            if (flag.startsWith("minload=")) {
                try {
                    return Float.parseFloat(flag.substring("minload=".length()));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return 0;
    }

    static float speed() {
        for (String flag : FLAGS.split(",")) {
            flag = flag.trim();
            if (flag.startsWith("speed=")) {
                try {
                    return Math.max(0.01f, Float.parseFloat(flag.substring("speed=".length())));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return 1;
    }

    static boolean replayEnabled() {
        for (String flag : FLAGS.split(",")) {
            if (flag.trim().equals("replay")) return true;
        }
        return false;
    }

    static void replay(Minecraft mc) {
        float seconds = Math.max(6, minLoadingSeconds());
        mc.setOverlay(new LoginOverlay(mc, new TimedReload(seconds), result -> {}, seconds));
    }

    /** 按时间从 0 走到 1 的假加载。 */
    private static final class TimedReload implements ReloadInstance {
        private final long start = Util.getMillis();
        private final float seconds;
        private final CompletableFuture<Unit> done = new CompletableFuture<>();

        TimedReload(float seconds) {
            this.seconds = seconds;
        }

        @Override
        public CompletableFuture<?> done() {
            if (getActualProgress() >= 1) done.complete(Unit.INSTANCE);
            return done;
        }

        @Override
        public float getActualProgress() {
            return Mth.clamp((Util.getMillis() - start) / 1000f / seconds, 0, 1);
        }
    }
}
