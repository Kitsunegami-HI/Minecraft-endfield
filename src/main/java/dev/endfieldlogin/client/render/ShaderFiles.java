package dev.endfieldlogin.client.render;

import com.mojang.blaze3d.vertex.VertexFormat;
import dev.endfieldlogin.EndfieldLogin;
import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceProvider;
import org.jetbrains.annotations.Nullable;

/**
 * 启动画面出现时资源还在重载，游戏的着色器表里还没有任何 mod 的着色器（mod 的着色器要等 RegisterShadersEvent）。
 * 原版自己的加载画面也是这样：它只把 GUI 用的几个着色器按原版资源包预先编好（{@code GameRenderer#preloadUiShader}）。
 * 这里照做：着色器的 json 和源码直接从本 mod 的 jar 里读，不经过资源系统，自己建 {@link ShaderInstance}。
 */
public final class ShaderFiles {
    private ShaderFiles() {}

    /** 读 {@code assets/endfield_login/shaders/core/<name>.json} 和它引用的源码。 */
    public static ShaderInstance load(String name, VertexFormat format) throws IOException {
        Minecraft mc = Minecraft.getInstance();
        ResourceProvider jar = location -> {
            String path = "/assets/" + location.getNamespace() + "/" + location.getPath();
            if (!exists(path)) return Optional.empty();
            return Optional.of(new Resource(mc.getVanillaPackResources(), () -> {
                InputStream in = open(path);
                if (in == null) throw new IOException("Missing " + path);
                return in;
            }));
        };
        return new ShaderInstance(jar, ResourceLocation.fromNamespaceAndPath(EndfieldLogin.ID, name), format);
    }

    private static boolean exists(String path) {
        try (InputStream in = open(path)) {
            return in != null;
        } catch (IOException e) {
            return false;
        }
    }

    /** 本 mod jar 里的文件（路径以 / 开头）。 */
    public static @Nullable InputStream open(String path) {
        InputStream in = ShaderFiles.class.getResourceAsStream(path);
        if (in == null) {
            ClassLoader loader = Thread.currentThread().getContextClassLoader();
            if (loader != null) in = loader.getResourceAsStream(path.startsWith("/") ? path.substring(1) : path);
        }
        return in;
    }
}
