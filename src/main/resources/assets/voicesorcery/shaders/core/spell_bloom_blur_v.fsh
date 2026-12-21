#version 330

uniform sampler2D Sampler0; // half-res bloomPing or quarter-res bloomQuarterPing

in vec2 texCoord0;
out vec4 fragColor;

void main() {
    // Tight half-res pass uses spread 1.75; the wide quarter-res pass compiles
    // this shader with BLOOM_SPREAD = 2.2 for a softer, broader halo.
#ifdef BLOOM_SPREAD
    vec2 stepY = vec2(0.0, BLOOM_SPREAD / float(max(textureSize(Sampler0, 0).y, 1)));
#else
    vec2 stepY = vec2(0.0, 1.75 / float(max(textureSize(Sampler0, 0).y, 1)));
#endif

    vec3 sum = texture(Sampler0, texCoord0).rgb * 0.2270270270;
    sum += texture(Sampler0, texCoord0 + stepY * 1.3846153846).rgb * 0.3162162162;
    sum += texture(Sampler0, texCoord0 - stepY * 1.3846153846).rgb * 0.3162162162;
    sum += texture(Sampler0, texCoord0 + stepY * 3.2307692308).rgb * 0.0702702703;
    sum += texture(Sampler0, texCoord0 - stepY * 3.2307692308).rgb * 0.0702702703;

    fragColor = vec4(sum, 1.0);
}
