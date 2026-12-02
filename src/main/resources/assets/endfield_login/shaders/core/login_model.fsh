#version 150

// 只写蒙版：剪影是纯粹的形状，模型自己的纹理、明暗一概不要。
// 皮肤透明的地方（外层的帽子、外套）直接丢掉，不写深度，轮廓才和游戏里看到的一样。

uniform sampler2D Skin;

in vec2 texCoord;

out vec4 fragColor;

void main() {
    if (texture(Skin, texCoord).a < 0.1) {
        discard;
    }
    fragColor = vec4(0.0, 0.0, 0.0, 1.0);
}
