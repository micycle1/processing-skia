import static com.github.micycle1.skia.Skia.*;
import io.github.humbleui.skija.*;

// Everything here is ordinary Processing, apart from the glow, which uses Skia directly.

Paint glow = new Paint().setMaskFilter(MaskFilter.makeBlur(FilterBlurMode.NORMAL, 20));

void setup() {
  size(800, 600, SKIA);
}

void draw() {
  background(20, 24, 40);

  Canvas canvas = (Canvas) g.getNative();
  canvas.drawCircle(mouseX, mouseY, 60, glow.setColor(#FFB020));

  noFill();
  strokeWeight(2);
  for (int i = 0; i < 40; i++) {
    stroke(120 + i * 3, 200 - i * 3, 255, 160);
    beginShape();
    for (int x = -50; x <= width + 50; x += 50) {
      curveVertex(x, height / 2 + (i - 20) * 6 + 60 * sin(x * 0.01 + i * 0.1 + frameCount * 0.02));
    }
    endShape();
  }

  fill(255);
  textAlign(CENTER);
  textSize(48);
  text("Processing + Skia", width / 2, 80);
}
