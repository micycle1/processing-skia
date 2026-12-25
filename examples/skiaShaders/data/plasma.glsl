#define PROCESSING_COLOR_SHADER

uniform vec2 resolution; // set by Processing
uniform float time;

void main() {
  vec2 p = gl_FragCoord.xy / resolution.y * 6.0;
  float v = sin(p.x + time) + sin(p.y * 1.3 - time) + sin(length(p - vec2(4.0, 3.0)) * 2.0 - time * 2.0);
  gl_FragColor = vec4(0.5 + 0.5 * cos(v + vec3(0.0, 2.0, 4.0)), 1.0);
}
