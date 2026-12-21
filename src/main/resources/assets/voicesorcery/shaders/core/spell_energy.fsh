#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:globals.glsl>

uniform sampler2D Sampler0; // primary_mask (repeat); shared shape mask / flipbook in glow mode
uniform sampler2D Sampler1; // secondary_mask (repeat)
uniform sampler2D Sampler2; // 64x1 Effect 3-stop color ramp LUT (clamp)

in vec2 texCoord0;
in vec4 spellParams; // standard: r=dissolve, g=emissiveBoost, b=fresnelNorm, a=alpha; glow: rgb=tint, a=alpha
in vec3 viewPos;
in vec3 viewNormal;
in float coreMix;
// Must match the flat vertex output so mode integers never blend across
// primitives and fall through to another surface branch.
flat in float glowMode;

out vec4 fragColor;

// Texel-grid snapping keeps the 32x32 authored masks / 128x128 flipbook
// sheets razor sharp instead of bilinearly blurred.
vec2 snapUv(vec2 uv, float res) { return (floor(uv * res) + 0.5) / res; }

// 4-band palette quantization (0, 1/3, 2/3, 1) for crisp pixel-art cel steps.
float quantizeBand(float v) { return floor(clamp(v, 0.0, 0.999) * 4.0) / 3.0; }

// Ordered 4x4 Bayer threshold matrix normalized to [0, 1).
const float BAYER_4X4[16] = float[16](
    0.0, 8.0, 2.0, 10.0,
    12.0, 4.0, 14.0, 6.0,
    3.0, 11.0, 1.0, 9.0,
    15.0, 7.0, 13.0, 5.0
);

float bayer4x4(ivec2 p) {
    return BAYER_4X4[(p.y & 3) * 4 + (p.x & 3)] / 16.0;
}

void main() {
    // Soft additive bloom ribbons and one-shot impact glow overlays. Their
    // vertex color is a real RGB tint (edgeColor/midColor/coreColor) plus alpha.
    if (glowMode > 0.5 && glowMode < 2.5) {
        float glow;
        if (glowMode > 1.5) {
            // Procedural soft radial falloff (bright center -> zero at rim).
            vec2 p = texCoord0 - 0.5;
            float r = clamp(length(p) * 2.0, 0.0, 1.0);
            float t = 1.0 - r;
            glow = t * t * (3.0 - 2.0 * t);
        } else {
            // L-mode grayscale shared shape mask (beam_gradient / ring_mask):
            // only .r is valid; .a is 1.0 everywhere.
            glow = texture(Sampler0, texCoord0).r;
        }
        float glowAlpha = clamp(glow * spellParams.a, 0.0, 1.0);
        if (glowAlpha < 0.01) {
            discard;
        }
        // Modest tint lift: keep saturated dark edge/mid colors from bleaching.
        vec3 glowRgb = spellParams.rgb * 1.15;
        fragColor = vec4(glowRgb, glowAlpha) * ColorModulator;
        return;
    }

    float dissolve = spellParams.r;
    float emissiveBoost = spellParams.g;
    float fresnelNorm = spellParams.b;
    float alphaIn = spellParams.a;

    // Primary mask already scrolls via CPU UV0 at 14 FPS (beam pixel planes
    // map u along beam length and v across width); sparse secondary
    // counter-scrolls on the same 1:1 tile scale in crisp 14 FPS stepped time.
    float stepTime = floor((GameTime * 1200.0) * 14.0) / 14.0;
    vec2 uv2 = texCoord0 + vec2(0.17, -0.29) * stepTime;

    // Both masks are 8-bit L-mode grayscale: sample only .r (never .a, which
    // is 1.0 everywhere and would turn black valleys into opaque cut-outs).
    float m1 = texture(Sampler0, texCoord0).r;
    float m2 = texture(Sampler1, uv2).r;
    float rawEnergy = clamp(m1 * 0.72 + m2 * 0.48, 0.0, 1.0);
    // Lift mid/low flame-streak luminance without reviving exact-zero valleys.
    float energy = pow(rawEnergy, 0.58);

    // Saturated palette samples from the Effect ramp LUT. u=0 is edgeColor,
    // u=0.48 is close to midColor for both additive and non-additive ramps,
    // and u=1 is coreColor.
    vec3 edgeCol = texture(Sampler2, vec2(0.0, 0.5)).rgb;
    vec3 midCol = texture(Sampler2, vec2(0.48, 0.5)).rgb;
    vec3 coreCol = texture(Sampler2, vec2(1.0, 0.5)).rgb;

    // Scrolling noise grain used inside the Fresnel rim and old surface fades.
    float grain = clamp(m1 * 0.65 + m2 * 0.55, 0.0, 1.0);
    float noiseTex = 0.86 + 0.14 * grain;

    // Ordered 4x4 Bayer pixel-dither erode (replaces the old blurry smoothstep
    // dissolve erosion): hard-discard dissolved pixels in pixel-UV space.
    ivec2 p = ivec2(floor(texCoord0 * 32.0)) & 3;

    // SURFACE_PIXEL_ENERGY (glowMode == 7): crisp parallel pixel dashes.
    // u runs ALONG the beam length (32 texels per tile) and v spans the plane
    // width (16 chunky texels), so horizontal mask lanes become long,
    // Minecraft-scale forward dashes - no sub-pixel TV static. Only Sampler0
    // is sampled (no secondary 1x1 speckles in empty air) and scroll is purely
    // along u (forward down the beam) at 14 FPS. Strict hard cutout BEFORE
    // coloring discards background pixels (< 0.35) completely so no dark
    // brown/black slab ever renders; surviving streak pixels map cleanly to
    // edge -> mid -> core bands at alpha 0.90 with a <= 1.05 ceiling.
    if (glowMode > 6.5 && glowMode < 7.5) {
        vec2 laneUv = texCoord0 + vec2(-stepTime * 1.4, 0.0);
        vec2 pixelUv = vec2(
                (floor(laneUv.x * 32.0) + 0.5) / 32.0,
                (floor(texCoord0.y * 16.0) + 0.5) / 16.0);
        float pm1 = texture(Sampler0, pixelUv).r;
        float rawEnergy = pm1;
        if (rawEnergy < 0.35) {
            discard;
        }
        if (dissolve > 0.001
                && (rawEnergy * 0.65 + bayer4x4(p) * 0.35) < dissolve) {
            discard;
        }
        vec3 pixelCol = rawEnergy >= 0.85 ? coreCol
                : (rawEnergy >= 0.52 ? midCol : edgeCol);
        float pixelAlpha = clamp(alphaIn, 0.0, 1.0) * 0.90;
        if (pixelAlpha < 0.01) {
            discard;
        }
        vec3 pixelFinal = pixelCol * min(1.05, 1.0 + emissiveBoost * 0.05);
        fragColor = vec4(pixelFinal, pixelAlpha) * ColorModulator;
        return;
    }

    // SURFACE_FLIPBOOK (glowMode == 8): sample Sampler0 directly on the
    // snapped 128x128 4x2 atlas, read .r luminance, discard empty texels, map
    // through the 4-band quantized Effect LUT and apply Bayer dissolve.
    if (glowMode > 7.5 && glowMode < 8.5) {
        vec2 flipUv = snapUv(texCoord0, 128.0);
        float flipLum = texture(Sampler0, flipUv).r;
        if (flipLum < 0.08) {
            discard;
        }
        if (dissolve > 0.001
                && (flipLum * 0.65 + bayer4x4(p) * 0.35) < dissolve) {
            discard;
        }
        float bandU = quantizeBand(flipLum);
        vec3 flipCol = texture(Sampler2, vec2(bandU, 0.5)).rgb;
        // Highest band blooms into a white-hot peak instead of a flat shade.
        flipCol = mix(flipCol, vec3(1.0),
                smoothstep(0.78, 1.0, flipLum) * 0.50);
        float flipAlpha = clamp(alphaIn, 0.0, 1.0);
        if (flipAlpha < 0.01) {
            discard;
        }
        vec3 flipFinal = flipCol * (1.05 + emissiveBoost * 0.45);
        fragColor = vec4(flipFinal, flipAlpha) * ColorModulator;
        return;
    }

    // Global ordered 4x4 Bayer pixel-dither dissolve for the remaining
    // surface modes (hard discard; no blurry smoothstep erosion).
    if (dissolve > 0.001 && (energy * 0.65 + bayer4x4(p) * 0.35) < dissolve) {
        discard;
    }

    // Spell surface modes: 3 = Fresnel glass sleeve, 4 = helix ribbon,
    // 5 = 3D hoop, 6 = unmasked solid core / orb, 9 = feathered ribbon/trail,
    // 10 = feathered 3D ring band, 11 = additive-only glow core.
    if (glowMode > 2.5 && glowMode < 6.5) {
        if (glowMode < 3.5) {
            // Layer 2: Fresnel glass sleeve. Low center alpha keeps the core
            // visible straight through the tube; grazing silhouette edges flow
            // from midCol into bright coreCol (never near-black edgeCol).
            float ndotv = clamp(abs(dot(normalize(viewNormal), normalize(-viewPos))), 0.0, 1.0);
            float rim = pow(1.0 - ndotv, 2.0);
            vec3 sleeveCol = mix(midCol, coreCol, quantizeBand(rim * 0.85)) * (1.05 + 0.35 * rim);
            sleeveCol *= 0.88 + 0.12 * grain;
            float sleeveAlpha = mix(0.10, 0.78, rim) * noiseTex * alphaIn;
            sleeveAlpha = clamp(sleeveAlpha, 0.0, 1.0);
            if (sleeveAlpha < 0.01) {
                discard;
            }
            fragColor = vec4(sleeveCol, sleeveAlpha) * ColorModulator;
            return;
        }
        if (glowMode < 4.5) {
            // Layer 3: saturated additive helix ribbon. Feather across the
            // ribbon width (texCoord0.y) so polygon edges stay soft, and mix
            // midCol toward coreCol along the centerline.
            float edgeFade = pow(clamp(sin(texCoord0.y * 3.14159265), 0.0, 1.0), 1.4);
            vec3 helixCol = mix(midCol, coreCol, quantizeBand(edgeFade * 0.65));
            float helixAlpha = clamp(alphaIn * edgeFade * noiseTex, 0.0, 1.0);
            if (helixAlpha < 0.01) {
                discard;
            }
            fragColor = vec4(helixCol, helixAlpha) * ColorModulator;
            return;
        }
        if (glowMode < 5.5) {
            // Layer 5: world-oriented 3D hoop. Soft radial feathering across
            // the band width and a brighter mid/core mix keep rings clean.
            float hoopFeather = 0.35 + 0.65 * sin(texCoord0.y * 3.14159265);
            vec3 hoopCol = mix(midCol, coreCol, 0.55) * 1.25;
            hoopCol *= 0.92 + 0.10 * grain;
            float hoopAlpha = clamp(alphaIn * hoopFeather * (0.88 + 0.12 * grain), 0.0, 1.0);
            if (hoopAlpha < 0.01) {
                discard;
            }
            fragColor = vec4(hoopCol, hoopAlpha) * ColorModulator;
            return;
        }
        // Layer 1 / impact orb: unmasked solid color, never pushed to white.
#ifdef SPELL_ADDITIVE
        vec3 coreColOut = coreCol;
#else
        // Standard translucent dark core (vortex/rend): deep edgeColor mixed
        // toward obsidian/void #080410 so it punches through bright outer energy.
        vec3 coreColOut = mix(edgeCol, vec3(0.031, 0.016, 0.063), 0.72);
#endif
        float coreAlpha = clamp(alphaIn, 0.0, 1.0);
        if (coreAlpha < 0.01) {
            discard;
        }
        fragColor = vec4(coreColOut, coreAlpha) * ColorModulator;
        return;
    }
    if (glowMode > 8.5 && glowMode < 9.5) {
        // Feathered ribbon / tapered wake / lance streak. Smooth zero-edge
        // fade across the width (texCoord0.y) keeps polygon edges soft.
        float edgeFade = pow(clamp(sin(texCoord0.y * 3.14159265), 0.0, 1.0), 1.6);
        vec3 ribbonCol = mix(midCol, coreCol, quantizeBand(0.20 + 0.60 * edgeFade)) * (1.05 + 0.25 * edgeFade);
        ribbonCol *= 0.90 + 0.12 * grain;
        float ribbonAlpha = clamp(alphaIn * edgeFade * noiseTex, 0.0, 1.0);
        if (ribbonAlpha < 0.01) {
            discard;
        }
        fragColor = vec4(ribbonCol, ribbonAlpha) * ColorModulator;
        return;
    }
    if (glowMode > 9.5 && glowMode < 10.5) {
        // Feathered 3D ring band: smooth zero-edge falloff across radial width
        // (texCoord0.y) with a crisp bright center line.
        float ringFeather = pow(clamp(sin(texCoord0.y * 3.14159265), 0.0, 1.0), 1.7);
        vec3 ringCol = mix(midCol, coreCol, quantizeBand(0.42 + 0.42 * ringFeather)) * (1.12 + 0.28 * ringFeather);
        ringCol *= 0.92 + 0.10 * grain;
        float ringAlpha = clamp(alphaIn * ringFeather * (0.90 + 0.10 * grain), 0.0, 1.0);
        if (ringAlpha < 0.01) {
            discard;
        }
        fragColor = vec4(ringCol, ringAlpha) * ColorModulator;
        return;
    }
    if (glowMode > 10.5) {
        // Additive-only unmasked flare / spark core: always bright even when
        // the owning Effect is non-additive, so outer accents never smudge black.
        float glowCoreAlpha = clamp(alphaIn, 0.0, 1.0);
        if (glowCoreAlpha < 0.01) {
            discard;
        }
        vec3 glowCoreCol = mix(coreCol, vec3(1.0), 0.12) * 1.08;
        fragColor = vec4(glowCoreCol, glowCoreAlpha) * ColorModulator;
        return;
    }

    // Standard masked mesh mode (chain lightning and legacy helpers).
    // True 3D view-space Fresnel rim glow (0 when fresnelNorm == 0).
    float fresnel = 0.0;
    if (fresnelNorm > 0.005) {
        float ndotv = clamp(abs(dot(normalize(viewNormal), normalize(-viewPos))), 0.0, 1.0);
        float fresnelPower = mix(0.5, 6.0, fresnelNorm);
        fresnel = pow(1.0 - ndotv, fresnelPower);
    }

    float core = clamp(coreMix, 0.0, 1.0);
    float effectiveEnergy = mix(energy, 1.0, core);
    float effectiveFresnel = fresnel * (1.0 - core);
    vec3 incandescentCore = mix(coreCol, vec3(1.0), 0.25);

#ifdef SPELL_ADDITIVE
    // Additive: alpha is driven strictly by energy + fresnel; dissolve is the
    // hard Bayer pixel discard above. Exact-zero mask valleys discard.
    float maskAlpha = smoothstep(0.02, 0.30, effectiveEnergy + effectiveFresnel * 0.28);
    float finalAlpha = clamp(maskAlpha * alphaIn, 0.0, 1.0);
    if (finalAlpha < 0.01) {
        discard;
    }

    float lifted = smoothstep(0.02, 0.88, energy);
    float rampU = clamp(mix(0.28 + lifted * 0.72 + effectiveFresnel * 0.42, 1.0, core), 0.0, 1.0);
    vec3 rampColor = texture(Sampler2, vec2(quantizeBand(rampU), 0.5)).rgb;
    float hot = max(core, smoothstep(0.62, 0.98, rampU) * 0.35);
    rampColor = mix(rampColor, incandescentCore, hot);
    // Budgeted brightness: preserve color separation instead of white-out.
    vec3 finalRgb = rampColor * (1.05 + emissiveBoost * 0.55);
    fragColor = vec4(finalRgb, finalAlpha) * ColorModulator;
#else
    // Non-additive (vortex/rend): standard translucent blending, smooth fade
    // to zero at low energy so edges never look like black cutouts, blazing
    // bright Fresnel rim.
    float maskAlpha = smoothstep(0.03, 0.34, effectiveEnergy + effectiveFresnel * 0.34);
    float finalAlpha = clamp(maskAlpha * alphaIn, 0.0, 1.0);
    if (finalAlpha < 0.01) {
        discard;
    }
    float rampU = clamp(mix(energy * 0.42 + effectiveFresnel * 0.92, 1.0, core), 0.0, 1.0);
    vec3 rampColor = texture(Sampler2, vec2(quantizeBand(rampU), 0.5)).rgb;
    rampColor = mix(rampColor, coreCol, effectiveFresnel * 0.45);
    vec3 finalRgb = rampColor * (1.00 + emissiveBoost * 0.45 + effectiveFresnel * 0.55);
    fragColor = vec4(finalRgb, finalAlpha) * ColorModulator;
#endif
}
