package dev.endfieldlogin.client;

import dev.endfieldlogin.EndfieldLogin;
import dev.endfieldlogin.client.render.GpuImage;
import org.jetbrains.annotations.Nullable;

/**
 * 画面上的几张设计好的图（tools/GenAssets.java 生成）。都从 jar 里直接读：首次加载时资源还没载完。
 * 缺了哪张就不画哪张，不影响其余部分。
 */
final class LoginArt implements AutoCloseable {
    final @Nullable GpuImage logo;
    final @Nullable GpuImage title;
    final @Nullable GpuImage emblem;
    final @Nullable GpuImage power;
    final @Nullable GpuImage spinner;
    final @Nullable GpuImage proceed;

    LoginArt() {
        logo = load("logo_mojang.png");
        title = load("title_minecraft.png");
        emblem = load("emblem_small.png");
        power = load("icon_power.png");
        spinner = load("icon_spinner.png");
        proceed = load("icon_continue.png");
    }

    private static @Nullable GpuImage load(String name) {
        return GpuImage.fromJar("/assets/" + EndfieldLogin.ID + "/textures/gui/login/" + name, true);
    }

    @Override
    public void close() {
        for (GpuImage image : new GpuImage[]{logo, title, emblem, power, spinner, proceed}) {
            if (image != null) image.close();
        }
    }
}
