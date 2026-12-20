#version 330

uniform sampler2D Sampler0; // half-res bloomPong

in vec2 texCoord0;
out vec4 fragColor;

void main() {
    vec3 bloom = texture(Sampler0, texCoord0).rgb;
    // Soft knee prevents pure white blowout while keeping saturated glow vivid
    vec3 toned = bloom / (vec3(1.0) + bloom * 0.35);
    vec3 finalGlow = toned * 0.92;
    if (max(finalGlow.r, max(finalGlow.g, finalGlow.b)) < 0.004) {
        discard;
    }
    fragColor = vec4(finalGlow, 1.0);
}