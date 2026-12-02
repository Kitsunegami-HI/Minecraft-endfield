package dev.endfieldlogin.client;

import com.mojang.blaze3d.platform.Window;
import dev.endfieldlogin.EndfieldLogin;
import dev.endfieldlogin.LoginConfig;
import dev.endfieldlogin.client.render.AlexRig;
import dev.endfieldlogin.client.render.GpuImage;
import dev.endfieldlogin.client.render.LoginScene;
import dev.endfieldlogin.client.render.TextBaker;
import dev.endfieldlogin.mixin.LoadingOverlayAccessor;
import dev.endfieldlogin.mixin.NeoForgeLoadingOverlayAccessor;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.gui.screens.Overlay;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.neoforged.fml.earlydisplay.DisplayWindow;
import net.neoforged.fml.loading.progress.ProgressMeter;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.jetbrains.annotations.Nullable;

/**
 * 游戏启动时的那块加载画面，换成终末地登录画面的样子。分四段：
 *
 * <ol>
 *   <li><b>加载</b>：坐着的 Alex 侧着身子，剪影里是缓缓横移的风景，右边一道光；左边 Mojang 的徽标，底下黑条里是进度。</li>
 *   <li><b>过场</b>（约 2 秒）：进度条和徽标退场，Alex 起身，镜头绕到正面拉远，他开始原地朝前走、地面往后退；黄色横条从两边扫进来，标题闪现。</li>
 *   <li><b>等待</b>：一直走着，右边提示"点击任意位置继续"（配置里可以改成自动继续）。</li>
 *   <li><b>退场</b>：点击之后才真正把加载结束的回调交给游戏（于是标题界面这时才出现），整个画面淡出，露出标题界面。</li>
 * </ol>
 *
 * <p>继承原版的 {@link LoadingOverlay}：游戏里有几处靠 "当前是不是加载画面" 来推迟别的资源重载，要让它们照旧认出来。
 * 加载出错时不等点击，直接交回原版的处理（回滚资源包，换上原版加载画面）。
 *
 * <p>1.21.1 的 NeoForge 启动时用的是它自己的 {@code NeoForgeLoadingOverlay}（在游戏窗口里接着画早期加载画面），
 * 它结束时要关掉早期窗口那一套（{@code DisplayWindow#close}）。换掉它以后由这里在退场时代为收尾。
 */
public final class LoginOverlay extends LoadingOverlay {
    /** 加载太快时也至少放这么久的加载段，免得一闪而过。 */
    private static final float MIN_LOADING = 1.2f;
    /** 进度条走满后停一下再开始过场。 */
    private static final float HOLD_FULL = 0.3f;
    /** 过场开始多久以后点击才算数（标题已经出来了）。 */
    private static final float CLICKABLE = 1.5f;
    private static final float AUTO_CONTINUE = 4.5f;
    private static final float FADE_OUT = 0.9f;
    private static final int BACKGROUND = 0xE8E9EB;
    private static final int YELLOW = 0xFFEE00;
    private static final int INK = 0x141414;
    private static final float SPEED = LoginDebug.speed();

    private final Minecraft mc;
    private final ReloadInstance reload;
    private final Consumer<Optional<Throwable>> onFinish;
    private final float minLoading;
    private final AlexRig rig;
    private final TextBaker text = new TextBaker();
    private final LoginText words;
    private @Nullable LoginScene scene;
    private boolean sceneFailed;
    private @Nullable LoginArt art;
    private @Nullable DisplayWindow earlyWindow;
    private @Nullable ProgressMeter earlyProgress;

    private long lastNanos = Util.getNanos();
    /** 从画面出现算起的秒数。 */
    private float time;
    private float shown;
    private float fullAt = -1, transitionAt = -1, exitAt = -1;
    private boolean continueRequested, finished, disposed;
    private float floorScroll;
    // 剪影的扰动：隔两三秒到八九秒随机来一下，每下零点一到零点四秒，偶尔连着两下
    private final RandomSource glitchRandom = RandomSource.create();
    private float nextGlitchAt = 4.0f, glitchUntil = -1, glitchStrength;
    private int glitchCount;
    private String progressLine = "";
    private float progressLineAt = -10;

    public LoginOverlay(Minecraft mc, ReloadInstance reload, Consumer<Optional<Throwable>> onFinish, float minLoading) {
        super(mc, reload, onFinish, false);
        this.mc = mc;
        this.reload = reload;
        this.onFinish = onFinish;
        this.minLoading = Math.max(MIN_LOADING, minLoading);
        this.rig = new AlexRig(LoginConfig.slimArms());
        this.words = new LoginText(mc);
    }

    /** 由 {@code MinecraftMixin} 调：把原版启动时的那块加载画面换成这个。 */
    public static Overlay replaceStartup(Minecraft mc, Overlay overlay) {
        if (!LoginConfig.enabled() || !(overlay instanceof LoadingOverlayAccessor vanilla)) {
            EndfieldLogin.LOG.info("Keeping the vanilla startup screen (enabled={}, overlay={})", LoginConfig.enabled(), overlay.getClass().getName());
            return overlay;
        }
        EndfieldLogin.LOG.info("Replacing the startup loading screen with the Endfield login screen");
        try {
            LoginOverlay login = new LoginOverlay(mc, vanilla.endfieldLogin$reload(), vanilla.endfieldLogin$onFinish(), LoginDebug.minLoadingSeconds());
            if (overlay instanceof NeoForgeLoadingOverlayAccessor neo) {
                login.earlyWindow = neo.endfieldLogin$displayWindow();
                login.earlyProgress = neo.endfieldLogin$progressMeter();
            }
            return login;
        } catch (Throwable t) {
            EndfieldLogin.LOG.error("Could not set up the login screen, keeping the vanilla one", t);
            return overlay;
        }
    }

    // ------------------------------------------------------------------ 输入

    /** 点击（或回车、空格）：标题出来以后才算数；加载期间点了也吞掉，不让它落到后面的界面上。 */
    public void requestContinue() {
        if (transitionAt >= 0 && time - transitionAt >= CLICKABLE) continueRequested = true;
    }

    // ------------------------------------------------------------------ 逻辑

    /** 加载结束了没有；结束且点过继续（或者出错）就把结果交给游戏。1.21.1 的加载画面没有 tick，每帧画之前调。 */
    private void checkDone() {
        if (finished || !reload.isDone()) return;
        Throwable failure = null;
        try {
            reload.checkExceptions();
        } catch (Throwable t) {
            failure = t;
        }
        if (failure != null) {
            finish(Optional.of(failure));
        } else if (continueRequested) {
            finish(Optional.empty());
        }
    }

    private void finish(Optional<Throwable> result) {
        finished = true;
        exitAt = time;
        onFinish.accept(result);
        if (mc.screen != null) {
            Window window = mc.getWindow();
            mc.screen.init(mc, window.getGuiScaledWidth(), window.getGuiScaledHeight());
        }
        // 出错时原版会换上自己的加载画面，这块就用不到了
        if (mc.getOverlay() != this) {
            releaseEarlyWindow();
            LoginEvents.disposeLater(this);
        }
    }

    /** NeoForge 的早期加载画面：它的加载画面本来在退场时关掉它，换成这块以后由这里关。 */
    private void releaseEarlyWindow() {
        if (earlyProgress != null) earlyProgress.complete();
        if (earlyWindow != null) earlyWindow.close();
        earlyProgress = null;
        earlyWindow = null;
    }

    private void advance() {
        long now = Util.getNanos();
        float dt = Mth.clamp((now - lastNanos) / 1.0e9f, 0, 0.1f) * SPEED;
        lastNanos = now;
        time += dt;

        boolean done = reload.isDone();
        float target = done ? 1 : reload.getActualProgress();
        target = Math.min(target, time / minLoading);
        shown += (target - shown) * (1 - (float) Math.exp(-dt * (done ? 5.0 : 2.5)));
        if (done && target >= 1 && shown > 0.9995f) shown = 1;
        if (fullAt < 0 && shown >= 1) fullAt = time;
        if (transitionAt < 0 && fullAt >= 0 && time - fullAt >= HOLD_FULL) transitionAt = time;
        if (transitionAt >= 0 && !LoginConfig.clickToContinue() && time - transitionAt >= AUTO_CONTINUE) continueRequested = true;

        float tt = transitionTime();
        rig.sit = 1 - AlexRig.smooth(0.15f, 0.85f, tt);
        rig.walk = AlexRig.smooth(0.55f, 1.3f, tt);
        rig.tick(dt);
        floorScroll += dt * AlexRig.GROUND_SPEED * rig.walk;
    }

    /** 过场开始后的秒数；还在加载时是 -1。 */
    private float transitionTime() {
        return transitionAt < 0 ? -1 : time - transitionAt;
    }

    // ------------------------------------------------------------------ 绘制

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float a) {
        if (disposed) return;
        advance();
        checkDone();
        if (mc.getOverlay() != this) return;
        text.beginFrame();
        if (art == null) art = new LoginArt();

        float exit = exitAt < 0 ? 0 : (time - exitAt) / FADE_OUT;
        if (exit >= 1) {
            if (mc.screen != null) mc.screen.render(graphics, mouseX, mouseY, a);
            mc.setOverlay(null);
            releaseEarlyWindow();
            LoginEvents.disposeLater(this);
            return;
        }
        float alpha = 1;
        if (exitAt >= 0) {
            if (mc.screen != null) mc.screen.render(graphics, 0, 0, a);
            alpha = 1 - ease(exit);
        }
        // 界面的东西是攒着画的，先画掉，下面立即画的才会盖在上面
        graphics.flush();

        Window window = mc.getWindow();
        Ui ui = new Ui(graphics, window.getGuiScale(), window.getWidth(), window.getHeight());
        float tt = transitionTime();
        drawScene(ui, alpha, tt);
        drawLoading(ui, alpha, tt);
        drawTitle(ui, alpha, tt);
        ui.end();
    }

    // ---- 场景

    /** 镜头：绕人转的角度、距离、高度、对准的点、对准点往画面右边挪多少（人就偏左）、竖直视角。 */
    private record Orbit(float azimuth, float distance, float height, Vector3f focus, float lateral, float fov) {
        static Orbit lerp(Orbit a, Orbit b, float k) {
            return new Orbit(Mth.lerp(k, a.azimuth, b.azimuth), Mth.lerp(k, a.distance, b.distance), Mth.lerp(k, a.height, b.height),
                    new Vector3f(a.focus).lerp(b.focus, k), Mth.lerp(k, a.lateral, b.lateral), Mth.lerp(k, a.fov, b.fov));
        }
    }

    /** 加载时：侧面特写坐着的人，上半身占满画面左边，脸朝右边的光；坐的地方落在画面外。镜头慢慢呼吸。 */
    private Orbit loadingShot() {
        return new Orbit(-80 + 2.5f * (float) Math.sin(time * 0.11), 2.35f + 0.06f * (float) Math.sin(time * 0.17), 1.22f,
                new Vector3f(0, 1.2f, 0), 0.72f, 34);
    }

    /** 标题阶段：正对着人，他在画面中间朝镜头走；镜头稍低往上一点看，地平线落在画面中线下面。 */
    private Orbit titleShot() {
        return new Orbit(0.8f * (float) Math.sin(time * 0.23), 4.7f, 0.62f, new Vector3f(0, 1.0f, 0), 0, 30);
    }

    private void drawScene(Ui ui, float alpha, float tt) {
        // 窗口最小化时帧缓冲是 0x0，什么都不画
        if (ui.w < 2 || ui.h < 2) return;
        float k = ease(Mth.clamp((tt - 0.1f) / 1.9f, 0, 1));
        Orbit o = Orbit.lerp(loadingShot(), titleShot(), k);
        // 过场中途多拉远一点，绕过去的时候有个弧线
        float distance = o.distance + (float) Math.sin(Math.PI * k) * 0.8f;
        double az = Math.toRadians(o.azimuth);
        Vector3f eye = new Vector3f((float) Math.sin(az) * distance, o.height, (float) Math.cos(az) * distance).add(o.focus.x, 0, o.focus.z);
        Vector3f forward = new Vector3f(o.focus).sub(eye);
        forward.y = 0;
        forward.normalize();
        Vector3f right = new Vector3f(-forward.z, 0, forward.x);
        Vector3f target = new Vector3f(o.focus).add(new Vector3f(right).mul(o.lateral));

        float aspect = ui.w / ui.h;
        Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(o.fov), aspect, 0.05f, 300f, false);
        Matrix4f view = new Matrix4f().lookAt(eye, target, new Vector3f(0, 1, 0));

        float flare = (1 - AlexRig.smooth(0, 0.9f, tt)) * (0.92f + 0.08f * (float) Math.sin(time * 1.3));
        // 光晕放在他脸前面一点：把脸前方的一个点投到屏幕上
        org.joml.Vector4f face = new Matrix4f(projection).mul(view).transform(new org.joml.Vector4f(0, 1.5f + rig.rootY(), 1.5f, 1));
        float flareX = 0.7f, flareY = 0.62f;
        if (face.w > 0.01f) {
            flareX = Mth.clamp(face.x / face.w * 0.5f + 0.5f, 0.3f, 0.95f);
            flareY = Mth.clamp(face.y / face.w * 0.5f + 0.5f, 0.3f, 0.9f);
        }
        float titleBlend = AlexRig.smooth(0.9f, 1.9f, tt);
        float panoramaYaw = time * LoginConfig.panoramaSpeed() + 30;

        LoginScene.Frame frame = new LoginScene.Frame(projection, view, eye, time,
                panoramaYaw, 8, 72,
                floorScroll, Mth.lerp(k, 0.75f, 1f),
                flareX, flareY, flare,
                titleBlend, Mth.lerp(titleBlend, 0.25f, 1f), 0.022f,
                0.85f * flare,
                glitch(tt), glitchCount * 17.31f + (float) Math.floor(time * 18) * 0.731f);

        int output = 0;
        if (scene == null && !sceneFailed) {
            try {
                scene = new LoginScene(mc, rig);
            } catch (Throwable t) {
                sceneFailed = true;
                EndfieldLogin.LOG.error("Login scene could not be created; showing a plain background", t);
            }
        }
        if (scene != null) {
            try {
                scene.render(frame, (int) ui.w, (int) ui.h);
                output = scene.output();
            } catch (Throwable t) {
                sceneFailed = true;
                scene.close();
                scene = null;
                EndfieldLogin.LOG.error("Login scene failed to render; showing a plain background", t);
            }
        }
        if (output != 0) {
            ui.image(output, 0, 0, ui.w, ui.h, 0, 1, 1, 0, Ui.argb(alpha, 0xFFFFFF));
        } else {
            ui.rect(0, 0, ui.w, ui.h, Ui.argb(alpha, BACKGROUND));
        }
    }

    /** 这一帧剪影扰动的强度，0 是没有。标题闪现时也跟着抖一下。 */
    private float glitch(float tt) {
        if (time >= nextGlitchAt && time > glitchUntil) {
            glitchCount++;
            glitchUntil = time + 0.08f + glitchRandom.nextFloat() * 0.32f;
            glitchStrength = 0.4f + glitchRandom.nextFloat() * 0.6f;
            nextGlitchAt = glitchRandom.nextFloat() < 0.3f
                    ? glitchUntil + 0.1f + glitchRandom.nextFloat() * 0.15f
                    : glitchUntil + 2.4f + glitchRandom.nextFloat() * 6.6f;
        }
        float g = time <= glitchUntil ? glitchStrength : 0;
        if (tt >= 1.2f && tt <= 1.45f) g = Math.max(g, 0.75f);
        return g;
    }

    // ---- 加载段的界面：左边徽标，底部黑条里的进度

    private void drawLoading(Ui ui, float alpha, float tt) {
        float a = alpha * (1 - AlexRig.smooth(0, 0.45f, tt));
        if (a <= 0.001f) return;
        float s = ui.s, w = ui.w, h = ui.h;
        LoginArt art = this.art;

        // 徽标：一开始从下往上浮出来
        float intro = AlexRig.smooth(0.1f, 1.1f, time);
        if (art.logo != null) {
            float lw = Math.min(w * 0.31f, h * 0.75f);
            float lh = lw * art.logo.height / art.logo.width;
            float lx = w * 0.12f, ly = h * 0.6f - lh / 2 + (1 - intro) * 18 * s;
            ui.image(art.logo, lx + 3 * s, ly + 4 * s, lw, lh, Ui.argb(a * intro * 0.28f, 0x000000));
            ui.image(art.logo, lx, ly, lw, lh, Ui.argb(a * intro, 0xFFFFFF));
        }

        // 底部黑条
        float barH = 68 * s, top = h - barH;
        ui.rect(0, top, w, h, Ui.argb(a * 0.97f, 0x050505));

        // 进度文字：每 0.08 秒换一次字，不然每帧都在烤新的字图
        if (time - progressLineAt >= 0.08f || progressLine.isEmpty()) {
            progressLine = shown >= 1 ? words.done() : words.progress(packCount(), shown);
            progressLineAt = time;
        }
        ui.text(text.get(progressLine, 17 * s, false, 0.02f), w / 2, top + 27 * s, 0.5f, Ui.argb(a, 0xF2F2F2));

        // 进度线：走过的是实线，没走到的是点线，两头一对括号
        float x0 = w * 0.115f, x1 = w * 0.885f, y = top + 44 * s, th = Math.max(1, 2 * s);
        float filled = x0 + (x1 - x0) * shown;
        ui.rect(x0, y, filled, y + th, Ui.argb(a, 0xFFFFFF));
        float step = 6 * s, dot = Math.max(1, 1.6f * s);
        for (float x = filled + step; x < x1; x += step) ui.rect(x, y, x + dot, y + th, Ui.argb(a * 0.45f, 0xBFBFBF));
        bracket(ui, x0 - 10 * s, y + th / 2, s, true, a);
        bracket(ui, x1 + 10 * s, y + th / 2, s, false, a);

        if (art.power != null) ui.image(art.power, 22 * s, top + barH / 2 - 12 * s, 24 * s, 24 * s, Ui.argb(a * 0.92f, 0xFFFFFF));
        if (art.spinner != null) ui.imageRotated(art.spinner, w - 46 * s, top + barH / 2, 24 * s, time * 4.2f, Ui.argb(a * 0.9f, 0xFFFFFF));
        ui.text(text.get(words.version, 10 * s, false, 0.04f), 8 * s, h - 5 * s, 0, Ui.argb(a * 0.45f, 0xFFFFFF));
    }

    private int packCount() {
        try {
            return mc.getResourcePackRepository().getSelectedIds().size();
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static void bracket(Ui ui, float x, float cy, float s, boolean left, float a) {
        float hh = 6 * s, t = Math.max(1, 1.5f * s), arm = 4 * s;
        int c = Ui.argb(a * 0.8f, 0xFFFFFF);
        ui.rect(x - t / 2, cy - hh, x + t / 2, cy + hh, c);
        float ax = left ? x : x - arm;
        ui.rect(ax, cy - hh, ax + arm, cy - hh + t, c);
        ui.rect(ax, cy + hh - t, ax + arm, cy + hh, c);
    }

    // ---- 标题段：黄色横条、标题、准星、点击继续

    private void drawTitle(Ui ui, float alpha, float tt) {
        if (tt < 0) return;
        float s = ui.s, w = ui.w, h = ui.h;
        float band = AlexRig.smooth(1.05f, 1.6f, tt);
        float title = AlexRig.smooth(1.25f, 1.8f, tt);
        float deco = AlexRig.smooth(1.55f, 2.2f, tt);
        float prompt = AlexRig.smooth(1.9f, 2.4f, tt);
        float cy = h * 0.5f;
        LoginArt art = this.art;

        // 黄色横条从两边往中间扫
        if (band > 0) {
            float bh = 12 * s;
            int yellow = Ui.argb(alpha * 0.93f, YELLOW);
            ui.rect(0, cy - bh / 2, w * 0.5f * band, cy + bh / 2, yellow);
            ui.rect(w - w * 0.5f * band, cy - bh / 2, w, cy + bh / 2, yellow);
            glitchBlocks(ui, alpha * band, cy, tt);
        }

        // 标题：切成横条错位闪进来
        if (art.title != null && title > 0) {
            float tw = Math.min(w * 0.44f, h * 0.17f * art.title.width / art.title.height);
            float th = tw * art.title.height / art.title.width;
            float tx = (w - tw) / 2, ty = h * 0.475f - th / 2;
            float glitch = 1 - title;
            int slices = 12;
            int seed = (int) (time * 24);
            for (int i = 0; i < slices; i++) {
                float r = hash(i * 31 + seed);
                if (glitch > 0.35f && r < glitch * 0.5f) continue;
                float off = (hash(i * 17 + seed * 7) - 0.5f) * 90 * s * glitch * glitch;
                float v0 = i / (float) slices, v1 = (i + 1) / (float) slices;
                ui.image(art.title, tx + off, ty + th * v0, tw, th * (v1 - v0), 0, 1, v0, v1,
                        Ui.argb(alpha * Math.min(1, title * 1.6f), 0xFFFFFF));
            }
            // 标题外面一圈细框
            if (deco > 0) {
                float pad = 20 * s, lt = Math.max(1, 1.2f * s);
                int line = Ui.argb(alpha * deco * 0.45f, 0x2A2A2A);
                float bx0 = tx - pad, bx1 = tx + tw + pad, by0 = ty - pad * 0.6f, by1 = ty + th + pad * 0.6f;
                ui.rect(bx0, by0, bx1, by0 + lt, line);
                ui.rect(bx0, by1 - lt, bx1, by1, line);
                ui.rect(bx0, by0, bx0 + lt, by1, line);
                ui.rect(bx1 - lt, by0, bx1, by1, line);
            }
        }

        // 四角的准星和小字
        if (deco > 0) {
            int ink = Ui.argb(alpha * deco * 0.8f, 0x2B2B2B);
            float dx = w * 0.215f, dy = h * 0.2f;
            cross(ui, w / 2 - dx, cy - dy, s, ink);
            cross(ui, w / 2 + dx, cy - dy, s, ink);
            cross(ui, w / 2 - dx, cy + dy, s, ink);
            cross(ui, w / 2 + dx, cy + dy, s, ink);
            ui.text(text.get("SPAWN 0/64/0", 10 * s, true, 0.06f), w / 2 - dx + 14 * s, cy - dy + 4 * s, 0, ink);
            ui.text(text.get("OVERWORLD", 10 * s, true, 0.06f), w / 2 + dx - 14 * s, cy + dy + 4 * s, 1, ink);
        }

        // 点击继续：在横条右端，轻轻呼吸
        if (prompt > 0) {
            float pulse = continueRequested ? 1 : 0.72f + 0.28f * (float) Math.sin(time * 3.2);
            int ink = Ui.argb(alpha * prompt * pulse, INK);
            float icon = 18 * s, right = w - 24 * s;
            if (art.proceed != null) ui.image(art.proceed, right - icon, cy - icon / 2, icon, icon, Ui.argb(alpha * prompt, 0xFFFFFF));
            ui.text(text.get(words.prompt(), 14 * s, true, 0.04f), right - icon - 8 * s, cy + 5 * s, 1, ink);
        }

        // 底部：中间小徽标，左下角开关和版本号
        if (deco > 0) {
            if (art.emblem != null) {
                float ew = 120 * s, eh = ew * art.emblem.height / art.emblem.width;
                ui.image(art.emblem, (w - ew) / 2, h - 34 * s - eh, ew, eh, Ui.argb(alpha * deco * 0.85f, INK));
            }
            if (art.power != null) ui.image(art.power, 22 * s, h - 58 * s, 26 * s, 26 * s, Ui.argb(alpha * deco * 0.9f, INK));
            ui.text(text.get(words.version, 10 * s, false, 0.04f), 8 * s, h - 8 * s, 0, Ui.argb(alpha * deco * 0.5f, INK));
        }
    }

    /** 横条左端那堆错位的色块，像信号不稳。 */
    private void glitchBlocks(Ui ui, float a, float cy, float tt) {
        float s = ui.s;
        int seed = (int) (time * 9);
        float[][] blocks = {
                // x, y（相对横条中线）, 宽, 高, 颜色 0 黄 1 灰, 不透明度
                {0, -48, 240, 10, 1, 0.35f},
                {0, -36, 165, 24, 0, 0.95f},
                {165, -30, 70, 8, 0, 0.8f},
                {0, -10, 300, 7, 0, 0.9f},
                {30, 9, 140, 5, 1, 0.5f},
                {0, 16, 95, 15, 0, 0.6f},
                {120, 18, 45, 4, 1, 0.45f},
        };
        for (int i = 0; i < blocks.length; i++) {
            float[] b = blocks[i];
            float jitter = hash(i * 13 + seed) < 0.3f ? (hash(i * 7 + seed * 3) - 0.5f) * 24 : 0;
            float grow = AlexRig.smooth(1.05f + i * 0.04f, 1.45f + i * 0.04f, tt);
            float x0 = (b[0] + jitter) * s, y0 = cy + b[1] * s;
            int color = Ui.argb(a * b[5], b[4] == 0 ? YELLOW : 0x9C9C9C);
            ui.rect(x0, y0, x0 + b[2] * s * grow, y0 + b[3] * s, color);
        }
        // 色块里几道细的暗线
        for (int i = 0; i < 4; i++) {
            float y = cy + (-33 + i * 5) * s;
            ui.rect(0, y, 150 * s, y + Math.max(1, s), Ui.argb(a * 0.35f, 0x6B6200));
        }
        ui.text(text.get("SYNC // 1.21.1", 9 * s, true, 0.08f), 10 * s, cy - 56 * s, 0, Ui.argb(a * 0.7f, 0x3A3A3A));
    }

    private static void cross(Ui ui, float x, float y, float s, int color) {
        float arm = 9 * s, t = Math.max(1, 1.5f * s);
        ui.rect(x - arm, y - t / 2, x + arm, y + t / 2, color);
        ui.rect(x - t / 2, y - arm, x + t / 2, y + arm, color);
    }

    // ------------------------------------------------------------------ 收尾

    /** 释放所有显存里的东西。由 {@link LoginEvents} 在这一帧画完之后调。 */
    void dispose() {
        if (disposed) return;
        disposed = true;
        releaseEarlyWindow();
        text.close();
        if (scene != null) scene.close();
        if (art != null) art.close();
        scene = null;
        art = null;
    }

    private static float ease(float t) {
        t = Mth.clamp(t, 0, 1);
        return t < 0.5f ? 4 * t * t * t : 1 - (float) Math.pow(-2 * t + 2, 3) / 2;
    }

    private static float hash(int n) {
        n = (n << 13) ^ n;
        n = n * (n * n * 15731 + 789221) + 1376312589;
        return (n & 0x7fffffff) / (float) 0x7fffffff;
    }
}
