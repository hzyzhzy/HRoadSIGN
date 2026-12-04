#version 150

uniform sampler2D Sampler0;

in vec4 vColor;
in vec2 vUv;

out vec4 fragColor;

void main() {
    vec4 c = texture(Sampler0, vUv) * vColor;
    // 灯箱贴图是「黑底 + 白边」，alpha test 掉透明部分
    if (c.a < 0.1) {
        discard;
    }
    fragColor = c;
}
