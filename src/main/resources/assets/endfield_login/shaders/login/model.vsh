#version 330

// 坐着的 Alex：顶点已经是世界坐标（姿势、转身、缩放在 Java 那边乘好了）

layout(std140) uniform LoginModel {
    mat4 ViewProj;
};

in vec3 Position;
in vec2 UV0;

out vec2 texCoord;

void main() {
    gl_Position = ViewProj * vec4(Position, 1.0);
    texCoord = UV0;
}
