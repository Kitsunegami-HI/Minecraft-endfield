package dev.endfieldlogin.client.render;

import com.mojang.blaze3d.pipeline.CompiledRenderPipeline;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.endfieldlogin.EndfieldLogin;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * 启动画面出现时资源还在重载，着色器管理器手里还没有任何 mod 的着色器。原版自己的加载画面也是这样：
 * 它只把 GUI 用的两条管线按原版资源包预先编好（{@code GameRenderer#preloadUiShader}）。这里照做，
 * 着色器直接从本 mod 的 jar 里读，不经过资源系统。
 *
 * <p>重载结束时着色器管理器会清空管线缓存，所以每次用之前都再"预编译"一次：缓存里有就直接拿到，没有就按这里的源码重编。
 */
public final class ShaderFiles implements ShaderSource {
    public static final ShaderFiles INSTANCE = new ShaderFiles();
    private final Map<String, String> cache = new ConcurrentHashMap<>();

    private ShaderFiles() {}

    @Override
    public @Nullable String get(Identifier id, ShaderType type) {
        Identifier file = type.idConverter().idToFile(id);
        String path = "/assets/" + file.getNamespace() + "/" + file.getPath();
        String cached = cache.get(path);
        if (cached != null) return cached;
        String source = read(path);
        if (source != null) cache.put(path, source);
        return source;
    }

    private static @Nullable String read(String path) {
        try (InputStream in = open(path)) {
            if (in == null) {
                EndfieldLogin.LOG.error("Missing shader {}", path);
                return null;
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            EndfieldLogin.LOG.error("Failed to read shader {}", path, e);
            return null;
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

    /** 确保管线已经编好；编不出来返回 false，调用方退回不画这一层。 */
    public static boolean ensure(RenderPipeline pipeline) {
        CompiledRenderPipeline compiled = RenderSystem.getDevice().precompilePipeline(pipeline, INSTANCE);
        return compiled.isValid();
    }
}
