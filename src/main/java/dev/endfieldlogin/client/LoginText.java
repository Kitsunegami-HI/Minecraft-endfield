package dev.endfieldlogin.client;

import java.util.Locale;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.ModList;

/**
 * 画面上的几行字。加载时语言文件还没读进来，所以直接按游戏的语言设置挑：简体、繁体中文，其余一律英文。
 */
final class LoginText {
    private enum Lang {ZH_HANS, ZH_HANT, EN}

    private final Lang lang;
    private final int mods;
    final String version;

    LoginText(Minecraft mc) {
        String code = mc.options.languageCode == null ? "" : mc.options.languageCode.toLowerCase(Locale.ROOT);
        lang = code.equals("zh_tw") || code.equals("zh_hk") ? Lang.ZH_HANT : code.startsWith("zh") || code.equals("lzh") ? Lang.ZH_HANS : Lang.EN;
        int count;
        String neo;
        try {
            count = ModList.get().size();
            neo = ModList.get().getModContainerById("neoforge").map(c -> c.getModInfo().getVersion().toString()).orElse("?");
        } catch (RuntimeException e) {
            count = 0;
            neo = "?";
        }
        mods = count;
        version = ("MC_" + SharedConstants.getCurrentVersion().getName() + "_NEOFORGE_" + neo + "_ENDFIELD_LOGIN").toUpperCase(Locale.ROOT);
    }

    String progress(int packs, float progress) {
        float pct = progress * 100f;
        return switch (lang) {
            case ZH_HANS -> String.format(Locale.ROOT, "//正在载入主世界数据…  模组：%d  资源包：%d（%.2f%%）", mods, packs, pct);
            case ZH_HANT -> String.format(Locale.ROOT, "//正在載入主世界資料…  模組：%d  資源包：%d（%.2f%%）", mods, packs, pct);
            case EN -> String.format(Locale.ROOT, "//Loading Overworld data…  Mods: %d  Packs: %d (%.2f%%)", mods, packs, pct);
        };
    }

    String done() {
        return switch (lang) {
            case ZH_HANS -> "//主世界数据载入完成（100.00%）";
            case ZH_HANT -> "//主世界資料載入完成（100.00%）";
            case EN -> "//Overworld data ready (100.00%)";
        };
    }

    String prompt() {
        return switch (lang) {
            case ZH_HANS -> "点击任意位置继续";
            case ZH_HANT -> "點擊任意位置繼續";
            case EN -> "CLICK ANYWHERE TO CONTINUE";
        };
    }
}
