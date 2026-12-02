package dev.endfieldlogin;

import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import org.slf4j.Logger;

/** 只在客户端加载：整个 mod 就是一块启动画面。 */
@Mod(value = EndfieldLogin.ID, dist = Dist.CLIENT)
public final class EndfieldLogin {
    public static final String ID = "endfield_login";
    public static final Logger LOG = LogUtils.getLogger();

    public EndfieldLogin(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, LoginConfig.SPEC);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(ID, path);
    }
}
