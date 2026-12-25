#define PROCESSING_TEXTURE_SHADER

uniform sampler2D texture;
uniform float time;

varying vec4 vertColor;
varying vec4 vertTexCoord;

void main() {
  vec2 p = vertTexCoord.st - 0.5;
  float d = length(p);
  vec2 offset = p / max(d, 0.001) * 0.02 * sin(d * 40.0 - time);
  gl_FragColor = texture2D(texture, vertTexCoord.st + offset) * vertColor;
}
