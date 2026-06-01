precision mediump float;
uniform sampler2D uTextureSampler;
varying vec2 vTextureCoord;

// Default values: brightness = 0.0 (-1.0 to 1.0), contrast = 1.0 (0.0 to 2.0)
const float brightness = 0.1;
const float contrast = 1.2;

void main()
{
    vec4 color = texture2D(uTextureSampler, vTextureCoord);

    // Apply brightness
    vec3 brightColor = color.rgb + brightness;

    // Apply contrast
    // contrast factor 1.0 is no change.
    // We shift by 0.5 so that the contrast adjustment happens around the middle gray.
    vec3 contrastColor = (brightColor - 0.5) * contrast + 0.5;

    // Clamp values to [0.0, 1.0]
    gl_FragColor = vec4(clamp(contrastColor, 0.0, 1.0), color.a);
}