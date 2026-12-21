#version 330

uniform sampler2D Sampler0; // full-res bloomScene or half-res bloomPong for the wide pass

in vec2 texCoord0;
out vec4 fragColor;

void main() {
    // Tight half-res pass uses spread 1.75; the wide quarter-res pass compiles
    // this shader with BLOOM_SPREAD = 2.2 for a softer, broader halo.
#ifdef BLOOM_SPREAD
    vec2 stepX = vec2(BLOOM_SPREAD / float(max(textureSize(Sampler0, 0).x, 1)), 0.0);
#else
    vec2 stepX = vec2(1.75 / float(max(textureSize(Sampler0, 0).x, 1)), 0.0);
#endif

    vec3 sum = texture(Sampler0, texCoord0).rgb * 0.2270270270;
    sum += texture(Sampler0, texCoord0 + stepX * 1.3846153846).rgb * 0.3162162162;
    sum += texture(Sampler0, texCoord0 - stepX * 1.3846153846).rgb * 0.3162162162;
    sum += texture(Sampler0, texCoord0 + stepX * 3.2307692308).rgb * 0.0702702703;
    sum += texture(Sampler0, texCoord0 - stepX * 3.2307692308).rgb * 0.0702702703;

    fragColor = vec4(sum, 1.0);
}
