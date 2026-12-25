uniform sampler2D texture;
uniform vec2 texOffset; // the size of a pixel
uniform float size;

varying vec4 vertTexCoord;

void main() {
  vec2 cell = texOffset * size;
  gl_FragColor = texture2D(texture, (floor(vertTexCoord.st / cell) + 0.5) * cell);
}
