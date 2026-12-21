#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

out vec2 texCoord0;
out vec4 spellParams;
out vec3 viewPos;
out vec3 viewNormal;
out float coreMix;
// Flat integer mode: never interpolate across primitives or thresholds.
flat out float glowMode;

void main() {
    vec4 vp = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * vp;

    texCoord0 = UV0;
    spellParams = Color;
    viewPos = vp.xyz;
    viewNormal = length(Normal) > 0.001
        ? normalize(mat3(ModelViewMat) * Normal)
        : vec3(0.0, 0.0, 1.0);

    // UV1 is repurposed in custom-shader mode: x = coreMix * 255,
    // y = raw glowMode integer: 0 standard mesh, 1 textured additive glow,
    // 2 radial glow, 3 Fresnel sleeve, 4 helix ribbon, 5 3D hoop, 6 core,
    // 7 pixel-energy plane, 8 flipbook sheet, 9 ribbon, 10 ring, 11 glow core.
    // Only coreMix is normalized; glowMode is passed through unclamped.
    coreMix = clamp(float(UV1.x) / 255.0, 0.0, 1.0);
    glowMode = float(UV1.y);
}
