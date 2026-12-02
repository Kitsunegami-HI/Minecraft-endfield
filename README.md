# Endfield Login Screen

整活 mod：把 Minecraft 启动时的加载画面换成《明日方舟：终末地》登录画面的样子。

**这是 1.21.1 分支（NeoForge 21.1.x，Java 21）。** 26.1.2 版在 `main` 分支。

- **加载时**：侧面特写坐着的 Alex，剪影是纯粹的形状（看不出模型本身的纹理），里面是缓缓横移的全景风景，脸前一道光；左边是终末地风格的 Mojang 徽标，底部黑条里是加载进度。坐着时隔几秒会做个小动作（张望、抬头、晃腿、伸懒腰、挥手、挠头、往后撑）。
- **加载完成**：进度条和徽标退场，Alex 起身，镜头绕到正面拉远，他开始原地朝前走、地面往后退；黄色横条扫进来，`MINECRAFT / JAVA EDITION` 标题闪现。
- 剪影隔两三秒到八九秒会随机扰动一下：几条横带把剪影横向错开，带里按细行抖动，原位置留下发白的残影；标题闪现时也跟着抖。
- **点击任意位置继续**（回车、空格也行）之后，画面淡出，才进入真正的标题界面。
- 只替换启动时那一次。F3+T、切换资源包时的加载画面保持原版。

## 配置

`config/endfield_login-client.toml`：

| 项 | 默认 | 说明 |
| --- | --- | --- |
| `enabled` | `true` | 关掉就是原版加载画面 |
| `clickToContinue` | `true` | 关掉则标题出现几秒后自动进入 |
| `panoramaSpeed` | `4.0` | 剪影里风景横移的速度（度/秒） |
| `skin` | `minecraft:textures/entity/player/slim/alex.png` | 坐着的角色用的皮肤 |
| `slimArms` | `true` | 细手臂模型（Alex）还是粗手臂（Steve） |

## 换风景（整合包作者）

剪影里的风景是一张立方体全景图，和原版标题界面的全景图格式一样（6 张正方形图 `panorama_0.png` … `panorama_5.png`）。按下面顺序找，第一个找齐 6 张的生效：

1. `config/endfield_login/panorama_0.png` … `panorama_5.png`：直接放文件，最省事；
2. 资源包里的 `assets/endfield_login/textures/gui/login/panorama_N.png`：想让登录画面和标题界面用不同风景时用；
3. 资源包里的 `assets/minecraft/textures/gui/title/background/panorama_N.png`：也就是标题界面的全景图。

## 1.21.1 版和 26.1 版的不同

- 1.21.1 的 NeoForge 启动时用的是它自己的 `NeoForgeLoadingOverlay`（在游戏窗口里接着画早期加载画面），替换的是它；它在结束时要关掉早期窗口（`DisplayWindow#close`），换掉以后由 `LoginOverlay` 在退场时代为关掉。
- 1.21.1 的游戏事件总线要等模组全部加载完才开始派发，而那要等启动画面把结果交出去，所以"点击继续"不靠输入事件，由 `InputMixins` 在原版处理鼠标、键盘的入口接住。
- 渲染用 1.21.1 的 `ShaderInstance` 和 `TextureTarget`：着色器在 `shaders/core/login_*.json`（GLSL 150，没有 uniform block）；全景图是原版 1.21.1 `CubeMap` 那样的六张独立贴图，合成着色器按方向自己挑面采样。
- 模型要手动设成成年体（1.21.1 的 `EntityModel.young` 默认是 `true`），外层部件（帽子、外套、袖子、裤腿）要跟着里层的姿势走。
- 剪影里接近白色的天空会压暗一点、偏成天蓝：1.21 原版全景图的天空很亮，不处理的话剪影上半截会和浅灰的底融成一片。

## 实现

- `MinecraftMixin`：`Minecraft` 构造函数里只有一处 `setOverlay`，就是首次加载那块；在这里换成 `LoginOverlay`。
- `LoginOverlay` 继承原版 `LoadingOverlay`，加载完成的回调要等点击后才交给游戏，标题界面那时才出现。
- 加载时游戏的着色器、实体渲染、字体都还没准备好，所以全部自己来：
  - 着色器的 json 和源码从 jar 里直接读，自己建 `ShaderInstance`（`ShaderFiles`）；
  - Alex 用原版玩家模型手动摆姿势，只画进一张 2 倍分辨率的离屏贴图当蒙版，不带任何纹理和明暗（`AlexRig`、`LoginScene`）；
  - 一个全屏通道合成底色、点阵地面、光晕，以及剪影里的全景（`login_composite.fsh`）；
  - 文字用 Java2D 画成贴图（`TextBaker`）。
- 徽标、标题、图标由 `tools/GenAssets.java` 生成（大字是自己用折线骨架画的，不依赖字体），`./gradlew genAssets` 可重新生成。

## 开发

```powershell
./gradlew runClient "-PloginDebug=minload=10,speed=0.5,replay"
```

`loginDebug` 的开关，逗号分隔：

- `minload=秒`：加载段至少放这么久；
- `speed=倍数`：整个画面的时间流速，0.25 就是四倍慢放；
- `replay`：在标题界面按 F9 重放一遍。
