#version 150

// 启动画面的底层：浅灰的底、远去的点阵地面、光晕，和人形剪影里的风景。
// 风景用另一台只转不动的相机去采样全景图（和原版标题界面的全景图同一种），所以人怎么动、镜头怎么走，
// 剪影里的风景都只是缓缓横移，像透过人形的窗口看出去。

uniform sampler2D ModelSampler;     // 只用 A：人的蒙版，按 2 倍分辨率画的
// 全景图的六个面，和原版 1.21.1 的 CubeMap 一样是六张独立的贴图（panorama_0..5）
uniform sampler2D Face0;
uniform sampler2D Face1;
uniform sampler2D Face2;
uniform sampler2D Face3;
uniform sampler2D Face4;
uniform sampler2D Face5;

uniform mat4 InvViewProj;   // 人的镜头：裁剪空间 → 世界
uniform mat4 PanoRot;       // 风景相机的视线 → 立方体的方向（和原版画全景时顶点的坐标同一个空间）
uniform vec4 CamPos;        // xyz 镜头位置，w 时间（秒）
uniform vec4 Screen;        // xy 像素尺寸，zw 它们的倒数
uniform vec4 Pano;          // x 风景相机半视角的正切，y 宽高比，z 地面滚动，w 地面的不透明度
uniform vec4 Flare;         // xy 光晕中心（0..1，y 向上），z 光晕强度，w 标题阶段的程度
uniform vec4 Look;          // x 背景等高线，y 扫描线，z 近裁剪面的深度值（-1 或 0），w 逆光强度
uniform vec4 RimColor;      // 逆光和光晕的颜色
uniform vec4 Glitch;        // x 扰动强度（0 是没有），y 这一下的随机种子

// 按方向取全景：先看哪根轴最长决定是哪一面，再按原版 CubeMap 给每个面顶点的 UV 换算成面上的坐标
vec3 panorama(vec3 p) {
    vec3 a = abs(p);
    if (a.z >= a.x && a.z >= a.y) {
        vec3 q = p / a.z;
        return p.z > 0.0 ? texture(Face0, vec2((q.x + 1.0) * 0.5, (q.y + 1.0) * 0.5)).rgb
                         : texture(Face2, vec2((1.0 - q.x) * 0.5, (q.y + 1.0) * 0.5)).rgb;
    }
    if (a.x >= a.y) {
        vec3 q = p / a.x;
        return p.x > 0.0 ? texture(Face1, vec2((1.0 - q.z) * 0.5, (q.y + 1.0) * 0.5)).rgb
                         : texture(Face3, vec2((q.z + 1.0) * 0.5, (q.y + 1.0) * 0.5)).rgb;
    }
    vec3 q = p / a.y;
    return p.y < 0.0 ? texture(Face4, vec2((q.x + 1.0) * 0.5, (q.z + 1.0) * 0.5)).rgb
                     : texture(Face5, vec2((q.x + 1.0) * 0.5, (1.0 - q.z) * 0.5)).rgb;
}

in vec2 texCoord;
out vec4 fragColor;

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), u.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), u.x), u.y);
}

float fbm(vec2 p) {
    float s = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        s += a * noise(p);
        p = p * 2.03 + vec2(17.1, 9.2);
        a *= 0.5;
    }
    return s;
}

// 浅灰的底：上亮下暗一点，标题阶段叠上很淡的等高线和烟雾状的块
vec3 background(vec2 uv) {
    vec3 low = vec3(0.905, 0.912, 0.922);
    vec3 high = vec3(0.958, 0.961, 0.968);
    vec3 c = mix(low, high, smoothstep(0.2, 1.0, uv.y));

    vec2 p = vec2(uv.x * Pano.y, uv.y) * 1.35 + vec2(CamPos.w * 0.006, CamPos.w * 0.002);
    float n = fbm(p);
    c -= (n - 0.5) * 0.05 * Look.x;
    float bands = n * 11.0;
    float d = abs(fract(bands + 0.5) - 0.5);
    float line = 1.0 - smoothstep(0.0, fwidth(bands) * 1.3, d);
    c = mix(c, vec3(0.78, 0.79, 0.81), line * 0.22 * Look.x);
    return c;
}

// 地面：y = 0 的平面上一格一个方点，加上极淡的网格线，越远越淡，到地平线融进底色
vec3 floorGrid(vec3 c, vec3 ro, vec3 rd) {
    if (rd.y > -0.0005) {
        // 地平线上方：只留一道很淡的亮线
        c += vec3(0.05) * exp(-abs(rd.y) * 60.0) * Pano.w;
        return c;
    }
    float t = -ro.y / rd.y;
    vec3 hit = ro + rd * t;
    float spacing = 1.2;
    vec2 g = vec2(hit.x, hit.z + Pano.z) / spacing;
    vec2 cell = g - floor(g + 0.5);
    vec2 fw = max(fwidth(g), vec2(1e-4));
    vec2 ad = abs(cell);

    float fade = exp(-t * 0.045) * smoothstep(0.0, 0.06, -rd.y);
    // 远处一个点不到一个像素时不画点，只留线：否则地平线附近全是闪烁的麻点
    float dotSize = 0.045;
    float dotVisible = smoothstep(dotSize * 2.0, dotSize * 0.7, max(fw.x, fw.y));
    vec2 dotEdge = smoothstep(vec2(dotSize) + fw * 0.75, vec2(dotSize) - fw * 0.75, ad);
    float dots = dotEdge.x * dotEdge.y * dotVisible;
    // 每 4 格一个大点
    vec2 major = floor(g + 0.5);
    if (mod(major.x, 4.0) == 0.0 && mod(major.y, 4.0) == 0.0) {
        vec2 bigEdge = smoothstep(vec2(dotSize * 1.6) + fw * 0.75, vec2(dotSize * 1.6) - fw * 0.75, ad);
        dots = max(dots, bigEdge.x * bigEdge.y * dotVisible);
    }
    vec2 lineEdge = 1.0 - smoothstep(vec2(0.006), vec2(0.006) + fw * 1.2, ad);
    float lines = max(lineEdge.x, lineEdge.y) * smoothstep(0.5, 0.05, max(fw.x, fw.y));

    c = mix(c, vec3(0.62, 0.64, 0.67), lines * 0.35 * fade * Pano.w);
    c = mix(c, vec3(0.30, 0.31, 0.33), dots * 0.75 * fade * Pano.w);
    // 地平线附近发白
    c = mix(c, vec3(0.975), exp(-(-rd.y) * 22.0) * 0.55 * Pano.w);
    return c;
}

// 加载时右边那道光：一条横向的亮带加一团柔光
vec3 flare(vec3 c, vec2 uv) {
    if (Flare.z <= 0.0) return c;
    vec2 d = (uv - Flare.xy) * vec2(Pano.y, 1.0);
    float streak = exp(-pow(d.y * 26.0, 2.0)) * smoothstep(-0.25, 0.02, d.x) * exp(-max(d.x, 0.0) * 0.9);
    float thin = exp(-pow(d.y * 180.0, 2.0)) * exp(-abs(d.x) * 0.8);
    float glow = exp(-dot(d, d) * 5.0);
    float core = exp(-dot(d, d) * 220.0);
    vec3 col = RimColor.rgb;
    c = mix(c, vec3(1.0), glow * 0.55 * Flare.z);
    c += col * (streak * 0.65 + thin * 0.8) * Flare.z;
    c += vec3(1.0) * core * Flare.z;
    return c;
}

void main() {
    vec2 uv = texCoord;
    vec2 ndc = uv * 2.0 - 1.0;

    // 人的镜头下这个像素的视线
    vec4 nearP = InvViewProj * vec4(ndc, Look.z, 1.0);
    vec4 farP = InvViewProj * vec4(ndc, 1.0, 1.0);
    vec3 ro = CamPos.xyz;
    vec3 rd = normalize(farP.xyz / farP.w - nearP.xyz / nearP.w);

    vec3 c = background(uv);
    c = floorGrid(c, ro, rd);
    c = flare(c, uv);

    // 扰动：偶尔有几条横带把剪影横向错开，带里再按几像素高的细行各自抖一下，像信号不稳。
    // 只动剪影（连同里面的风景），背景和地面不动。
    vec2 suv = uv;
    float band = 0.0;
    if (Glitch.x > 0.0) {
        for (int i = 0; i < 3; i++) {
            float fi = float(i);
            float centre = 0.08 + 0.84 * hash(vec2(Glitch.y, fi * 3.17));
            float halfHeight = 0.006 + 0.045 * hash(vec2(Glitch.y + 1.3, fi));
            if (abs(uv.y - centre) < halfHeight) {
                float rowHeight = 2.0 + floor(4.0 * hash(vec2(Glitch.y, fi + 9.1)));
                float row = floor(gl_FragCoord.y / rowHeight);
                float shift = (hash(vec2(Glitch.y + fi, 5.7)) - 0.5) * 0.0225;
                float jitter = (hash(vec2(row, Glitch.y + fi)) - 0.5) * 0.006;
                suv.x += (shift + jitter) * Glitch.x;
                band = 1.0;
            }
        }
    }

    // 剪影：四个点取平均，2 倍分辨率的蒙版正好缩回来，边缘是平滑的
    vec2 o = Screen.zw * 0.25;
    vec4 m = texture(ModelSampler, suv + vec2(-o.x, -o.y))
           + texture(ModelSampler, suv + vec2(o.x, -o.y))
           + texture(ModelSampler, suv + vec2(-o.x, o.y))
           + texture(ModelSampler, suv + vec2(o.x, o.y));
    m *= 0.25;
    float mask = m.a;
    if (band > 0.0) {
        // 错开以后原来位置上留下一道发白的残影
        float original = texture(ModelSampler, uv).a;
        c = mix(c, vec3(0.985), clamp(original - mask, 0.0, 1.0) * 0.45);
    }
    if (mask > 0.001) {
        vec2 sndc = suv * 2.0 - 1.0;
        vec3 vray = normalize(vec3(sndc.x * Pano.x * Pano.y, sndc.y * Pano.x, -1.0));
        vec3 dir = (PanoRot * vec4(vray, 0.0)).xyz;
        // 稍微糊一点：方块贴图太碎，剪影的形状会被吃掉
        vec3 side = normalize(cross(dir, vec3(0.0, 1.0, 0.0)) + vec3(1e-4));
        vec3 up = normalize(cross(side, dir));
        float blur = 0.0045;
        vec3 scenery = panorama(dir) * 0.4
                     + panorama(dir + side * blur) * 0.15
                     + panorama(dir - side * blur) * 0.15
                     + panorama(dir + up * blur) * 0.15
                     + panorama(dir - up * blur) * 0.15;
        // 偏冷、亮一点、稍微褪色：终末地那种发蓝的天光
        scenery = mix(scenery, scenery * vec3(0.88, 0.97, 1.08), 0.6);
        scenery = mix(scenery, vec3(dot(scenery, vec3(0.3, 0.59, 0.11))), 0.15);
        scenery = mix(scenery, vec3(0.93, 0.95, 0.99), 0.1);
        // 只有形状：剪影里不带模型自己的任何纹理和明暗，只按屏幕高度往下渐暗（脚边暗、头顶亮）
        float lower = mix(0.5, 1.0, smoothstep(0.04, 0.72, uv.y));
        vec3 inside = scenery * lower;
        // 全景图里接近白色的天空会和浅灰的底融成一片，剪影就看不出形状了：太亮的地方压暗一点、偏成天蓝
        float bright = dot(inside, vec3(0.2126, 0.7152, 0.0722));
        inside = mix(inside, inside * vec3(0.70, 0.82, 0.97), smoothstep(0.55, 0.92, bright));

        // 朝着光的那一侧描一道细亮边：往光源方向挪几个像素，那里已经出了剪影就是边
        vec2 toward = (Flare.xy - suv) * Screen.xy;
        float dist = length(toward);
        if (dist > 1.0 && Look.w > 0.0) {
            vec2 stepUv = toward / dist * Screen.zw;
            float ahead = texture(ModelSampler, suv + stepUv * 2.5).a;
            float ahead2 = texture(ModelSampler, suv + stepUv * 6.0).a;
            float rim = clamp(1.0 - ahead, 0.0, 1.0) + 0.35 * clamp(1.0 - ahead2, 0.0, 1.0);
            float near = exp(-dist / (Screen.y * 0.6));
            inside = mix(inside, RimColor.rgb * 1.05, clamp(rim * Look.w * (0.35 + 0.65 * near), 0.0, 1.0));
        }
        // 错开的带子里亮一点
        inside *= 1.0 + 0.18 * band * Glitch.x;
        c = mix(c, inside, mask);
    }

    // 横向的细扫描线
    float line = step(mod(gl_FragCoord.y, 3.0), 1.0);
    c *= 1.0 - Look.y * line;

    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
