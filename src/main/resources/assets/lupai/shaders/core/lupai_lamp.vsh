#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec4 vColor;
out vec2 vUv;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    // 灯箱本身是自发光面板，直接用顶点色（不依赖 lightmap，省掉 Sampler2 绑定）
    vColor = Color;
    vUv = UV0;
}