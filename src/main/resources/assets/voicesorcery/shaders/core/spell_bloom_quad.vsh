#version 330

in vec3 Position;
in vec2 UV0;

out vec2 texCoord0;

void main() {
    // Expects fullscreen NDC quad vertices (-1,-1) to (1,1)
    gl_Position = vec4(Position.xy, 0.0, 1.0);
    texCoord0 = UV0;
}