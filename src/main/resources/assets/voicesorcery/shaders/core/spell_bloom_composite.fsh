#version 330

uniform sampler2D Sampler0; // half-res bloomPong or quarter-res bloomQuarterPong

in vec2 texCoord0;
out vec4 fragColor;

void main() {
    vec3 bloom = texture(Sampler0, texCoord0).rgb;
    // bloomScene captures ONLY bloom-eligible spell geometry, so preserve the
    // full Gaussian tail instead of crushing blurred energy with a post-blur
    // high-pass. A soft knee prevents pure-white blowout while keeping
    // saturated glow vivid. Pipeline shader defines override this calibrated
    // default per pass (tight half-res 0.65, wide quarter-res 0.55).
    vec3 toned = bloom / (vec3(1.0) + bloom * 0.25);
#ifdef BLOOM_GAIN
    vec3 finalGlow = toned * BLOOM_GAIN;
#else
    vec3 finalGlow = toned * 0.78;
#endif
    if (max(finalGlow.r, max(finalGlow.g, finalGlow.b)) < 0.004) {
        discard;
    }
    fragColor = vec4(finalGlow, 1.0);
}
