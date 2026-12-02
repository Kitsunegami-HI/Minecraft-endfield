package dev.endfieldlogin.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * 坐着的 Alex。直接用原版的玩家模型（不经过实体渲染：加载时实体渲染器还没准备好），姿势全部在这里手动摆：
 *
 * <ul>
 *   <li>坐姿就是原版骑乘的姿势（腿平伸向前），身子放低；加载时镜头是侧面特写，坐的地方在画面外；</li>
 *   <li>坐着时隔几秒做个小动作：左右张望、抬头看天、晃腿、伸懒腰、挥手、挠头、往后撑着；</li>
 *   <li>加载完成后起身，原地朝前走（地面往后移，看起来就是在往前走）。</li>
 * </ul>
 *
 * <p>只看剪影，所以动作幅度要大到轮廓上看得出来。坐标：世界 Y 朝上，人站在原点、面朝 +Z，脚底在 y=0。
 */
public final class AlexRig {
    /** 玩家模型在世界里的缩放（原版玩家渲染器的 0.9375）。 */
    public static final float SCALE = 0.9375f;
    /** 站直时头顶的高度。 */
    public static final float HEIGHT = 2.0f * SCALE;
    private static final float SIT_DROP = 0.2f;
    /**
     * 原版走路动画的速度（0..1，疾跑接近 1）。取一个从容的步子；
     * 原版里它是每刻位移的 4 倍，所以对应的地面速度是 {@link #GROUND_SPEED}。
     */
    private static final float WALK_SPEED = 0.5f;
    /** 地面往后退的速度（格/秒），和步子对上，脚不会在地上打滑。 */
    public static final float GROUND_SPEED = WALK_SPEED / 4 * 20;

    private final PlayerModel<LivingEntity> model;
    private final RandomSource random = RandomSource.create();

    /** 1 坐着，0 站着。 */
    public float sit = 1;
    /** 0 不走，1 正常走。 */
    public float walk = 0;
    /** 原版的"走路动画位置"：每刻加上走路速度，腿和手按它的余弦摆。 */
    private float walkPos;

    // 头的朝向：慢慢追随机挑的目标
    private float headYaw, headPitch, headYawTarget, headPitchTarget;
    private float nextLookAt = 1.5f;

    // 当前的小动作
    private Action action = Action.NONE;
    private float actionStart, actionLength;
    private float nextActionAt = 3.5f;
    private float time;

    private enum Action {NONE, LOOK_UP, SWING_LEGS, STRETCH, WAVE, SCRATCH, LEAN_BACK}

    public AlexRig(boolean slim) {
        this.model = new PlayerModel<>(LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot(), slim);
        // 1.21.1 的模型默认按幼年体画（原版每帧由实体渲染器改），这里不经过实体渲染，要自己设成成年
        this.model.young = false;
        this.model.riding = false;
    }

    /** 往前推进 {@code dt} 秒。 */
    public void tick(float dt) {
        time += dt;
        walkPos += dt * 20 * WALK_SPEED * walk;

        // 张望：只在坐着时，走路时头朝正前方
        if (time >= nextLookAt) {
            float range = 1 - walk;
            headYawTarget = (random.nextFloat() * 2 - 1) * 0.75f * range;
            headPitchTarget = (random.nextFloat() * 0.5f - 0.2f) * range;
            if (random.nextFloat() < 0.3f) {
                headYawTarget = 0;
                headPitchTarget = 0;
            }
            nextLookAt = time + 1.8f + random.nextFloat() * 3.2f;
        }
        float follow = 1 - (float) Math.exp(-dt * 3.0);
        headYaw += (headYawTarget - headYaw) * follow;
        headPitch += (headPitchTarget - headPitch) * follow;

        // 小动作只在坐着时挑
        if (action == Action.NONE && time >= nextActionAt && sit > 0.99f) {
            Action[] pool = {Action.LOOK_UP, Action.SWING_LEGS, Action.STRETCH, Action.WAVE, Action.SCRATCH, Action.LEAN_BACK, Action.SWING_LEGS};
            action = pool[random.nextInt(pool.length)];
            actionStart = time;
            actionLength = 2.6f + random.nextFloat() * 1.6f;
        }
        if (action != Action.NONE && time - actionStart > actionLength) {
            action = Action.NONE;
            nextActionAt = time + 2.0f + random.nextFloat() * 3.5f;
        }
    }

    /** 小动作的进出：前后各 0.6 秒淡入淡出，起身时一起收掉。 */
    private float envelope() {
        if (action == Action.NONE) return 0;
        float t = time - actionStart;
        return smooth(0, 0.6f, t) * smooth(actionLength, actionLength - 0.6f, t) * sit;
    }

    /** 摆好这一帧的姿势。 */
    public void pose() {
        PlayerModel<LivingEntity> m = model;
        for (ModelPart part : new ModelPart[]{m.head, m.hat, m.body, m.jacket, m.rightArm, m.leftArm, m.rightSleeve, m.leftSleeve,
                m.rightLeg, m.leftLeg, m.rightPants, m.leftPants}) {
            part.resetPose();
        }
        float s = sit, w = walk;
        float breathe = (float) Math.sin(time * Math.PI * 2 / 3.6);

        // ---- 坐着时手微微张开，呼吸；站起来就是原版的站姿
        m.rightArm.zRot = (0.06f + 0.02f * breathe) * s;
        m.leftArm.zRot = (-0.06f - 0.02f * breathe) * s;

        // ---- 坐姿：原版骑乘
        m.rightArm.xRot += -0.55f * s;
        m.leftArm.xRot += -0.55f * s;
        m.rightLeg.xRot = -1.4137167f * s;
        m.rightLeg.yRot = 0.31415927f * s;
        m.rightLeg.zRot = 0.07853982f * s;
        m.leftLeg.xRot = -1.4137167f * s;
        m.leftLeg.yRot = -0.31415927f * s;
        m.leftLeg.zRot = -0.07853982f * s;
        m.body.xRot = 0.08f * s;
        m.head.xRot = 0.05f * s;

        // ---- 走路：原版 HumanoidModel 的走路姿势，只有手脚前后摆
        if (w > 0) {
            float c = (float) Math.cos(walkPos * 0.6662f);
            m.rightArm.xRot -= c * WALK_SPEED * w;
            m.leftArm.xRot += c * WALK_SPEED * w;
            m.rightLeg.xRot += c * 1.4f * WALK_SPEED * w;
            m.leftLeg.xRot -= c * 1.4f * WALK_SPEED * w;
        }

        // ---- 头的张望
        m.head.yRot += headYaw;
        m.head.xRot += headPitch;

        // ---- 小动作
        float e = envelope();
        if (e > 0) {
            float t = time - actionStart;
            switch (action) {
                case LOOK_UP -> {
                    m.head.xRot += -0.55f * e;
                    m.head.yRot *= 1 - e;
                    m.body.xRot += -0.1f * e;
                }
                case SWING_LEGS -> {
                    float k = (float) Math.sin(t * 5.5);
                    m.rightLeg.xRot += 0.28f * k * e;
                    m.leftLeg.xRot -= 0.28f * k * e;
                }
                case STRETCH -> {
                    m.rightArm.xRot = Mth.lerp(e, m.rightArm.xRot, -2.9f);
                    m.leftArm.xRot = Mth.lerp(e, m.leftArm.xRot, -2.9f);
                    m.rightArm.zRot = Mth.lerp(e, m.rightArm.zRot, -0.25f);
                    m.leftArm.zRot = Mth.lerp(e, m.leftArm.zRot, 0.25f);
                    m.body.xRot += -0.12f * e;
                    m.head.xRot += -0.25f * e;
                }
                case WAVE -> {
                    m.rightArm.xRot = Mth.lerp(e, m.rightArm.xRot, -2.6f);
                    m.rightArm.zRot = Mth.lerp(e, m.rightArm.zRot, -0.35f + 0.35f * (float) Math.sin(t * 9));
                    m.head.yRot = Mth.lerp(e, m.head.yRot, -0.35f);
                }
                case SCRATCH -> {
                    m.rightArm.xRot = Mth.lerp(e, m.rightArm.xRot, -2.35f + 0.12f * (float) Math.sin(t * 14));
                    m.rightArm.yRot = Mth.lerp(e, m.rightArm.yRot, -0.55f);
                    m.rightArm.zRot = Mth.lerp(e, m.rightArm.zRot, 0.25f);
                    m.head.zRot += 0.12f * e;
                    m.head.xRot += 0.1f * e;
                }
                case LEAN_BACK -> {
                    m.rightArm.xRot = Mth.lerp(e, m.rightArm.xRot, 0.75f);
                    m.leftArm.xRot = Mth.lerp(e, m.leftArm.xRot, 0.75f);
                    m.rightArm.zRot = Mth.lerp(e, m.rightArm.zRot, 0.18f);
                    m.leftArm.zRot = Mth.lerp(e, m.leftArm.zRot, -0.18f);
                    m.body.xRot += -0.22f * e;
                    m.head.xRot += -0.3f * e;
                }
                default -> {}
            }
        }

        // 1.21.1 的外层（帽子、外套、袖子、裤腿）是独立的部件，原版在 setupAnim 里让它们跟着里层动，这里照做
        m.hat.copyFrom(m.head);
        m.jacket.copyFrom(m.body);
        m.rightSleeve.copyFrom(m.rightArm);
        m.leftSleeve.copyFrom(m.leftArm);
        m.rightPants.copyFrom(m.rightLeg);
        m.leftPants.copyFrom(m.leftLeg);
    }

    /** 人在世界里往上抬了多少：坐着时放低。 */
    public float rootY() {
        return -SIT_DROP * sit;
    }

    /**
     * 把模型的四边形写进 {@code buffer}，坐标已经是世界坐标（和原版实体渲染器一样：转身、上下翻转、缩放、抬到脚底贴地）。
     */
    public void emit(VertexConsumer buffer) {
        PoseStack pose = new PoseStack();
        pose.translate(0, rootY(), 0);
        pose.mulPose(Axis.YP.rotationDegrees(180));
        pose.scale(-1, -1, 1);
        pose.scale(SCALE, SCALE, SCALE);
        pose.translate(0, -1.501f, 0);
        model.renderToBuffer(pose, buffer, 0xF000F0, OverlayTexture.NO_OVERLAY, -1);
    }

    public ModelPart head() {
        return model.head;
    }

    public static float smooth(float edge0, float edge1, float x) {
        float t = Mth.clamp((x - edge0) / (edge1 - edge0), 0, 1);
        return t * t * (3 - 2 * t);
    }
}
