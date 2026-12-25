import static com.github.micycle1.skia.Skia.*;

// GLSL shaders, used as with P2D: for fills, for images and as a filter.
// Hold the mouse button to see the filter.

PShader plasma, ripple, pixelate;
PImage picture;

void setup() {
  size(900, 600, SKIA);
  plasma = loadShader("plasma.glsl");
  ripple = loadShader("ripple.glsl");
  pixelate = loadShader("pixelate.glsl");

  picture = createImage(300, 300, RGB);
  for (int i = 0; i < picture.pixels.length; i++) {
    int x = i % 300, y = i / 300;
    picture.pixels[i] = (x / 30 + y / 30) % 2 == 0 ? color(255, 190, x * 0.8) : color(30, 90, y * 0.8);
  }
  picture.updatePixels();
}

void draw() {
  background(24);
  noStroke();

  // Any shape can be filled with a shader, and keeps its smooth edges
  plasma.set("time", frameCount * 0.02);
  shader(plasma);
  beginShape();
  for (int i = 0; i < 10; i++) {
    float r = i % 2 == 0 ? 200 : 90;
    vertex(230 + r * sin(i * PI / 5 + frameCount * 0.005), 300 - r * cos(i * PI / 5 + frameCount * 0.005));
  }
  endShape(CLOSE);
  circle(450, 90, 120);
  circle(450, 510, 120);

  ripple.set("time", frameCount * 0.05);
  shader(ripple);
  image(picture, 540, 150);
  resetShader();

  if (mousePressed) {
    pixelate.set("size", 12.0);
    filter(pixelate);
  }
}
