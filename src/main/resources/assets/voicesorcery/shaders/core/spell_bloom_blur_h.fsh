#version 330

uniform sampler2D Sampler0; // full-res bloomScene

in vec2 texCoord0;
out vec4 fragColor;

void main() {
    // Spread 1.75x on half-res target yields a smooth ~12px modern halo
    vec2 stepX = vec2(1.75 / float(max(textureSize(Sampler0, 0).x, 1)), 0.0);

    vec3 sum = texture(Sampler0, texCoord0).rgb * 0.2270270270;
    sum += texture(Sampler0, texCoord0 + stepX * 1.3846153846).rgb * 0.3162162162;
    sum += texture(Sampler0, texCoord0 - stepX * 1.3846153846).rgb * 0.3162162162;
    sum += texture(Sampler0, texCoord0 + stepX * 3.2307692308).rgb * 0.0702702703;
    sum += texture(Sampler0, texCoord0 - stepX * 3.2307692308).rgb * 0.0702702703;

    fragColor = vec4(sum, 1.0);
}