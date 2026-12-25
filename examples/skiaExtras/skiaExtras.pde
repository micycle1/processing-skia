import static com.github.micycle1.skia.Skia.*;

// What the renderer adds to Processing. skia(g) gives access to the extra functions.

PShape star;

void setup() {
  size(900, 600, SKIA);
  textAlign(CENTER);
  star = createShape();
  star.beginShape();
  for (int i = 0; i < 10; i++) {
    float r = i % 2 == 0 ? 110 : 50;
    star.vertex(r * sin(i * PI / 5), -r * cos(i * PI / 5));
  }
  star.endShape(CLOSE);
}

void draw() {
  background(245);
  for (int i = 0; i < 6; i++) {
    push();
    translate(150 + i % 3 * 300, 130 + i / 3 * 300);
    example(i);
    pop();
  }
}

void example(int i) {
  float t = frameCount * 0.02;
  String label = "";
  noStroke();
  switch (i) {
  case 0:
    label = "Gradients";
    skia(g).fill(linearGradient(-100, -80, 100, 80, #FF5F6D, #FFC371));
    rect(-110, -90, 220, 180, 20);
    skia(g).fill(sweepGradient(0, 0, #12C2E9, #C471ED, #F64F59, #12C2E9));
    circle(0, 0, 120);
    break;

  case 1:
    label = "Dashed strokes";
    noFill();
    stroke(40, 90, 200);
    strokeWeight(6);
    strokeCap(SQUARE);
    skia(g).strokeDash(24, 12);
    skia(g).strokeDashOffset(-frameCount);
    circle(0, 0, 180);
    strokeCap(ROUND);
    skia(g).strokeDash(0, 14); // dots
    bezier(-70, 0, -20, -80, 20, 80, 70, 0);
    break;

  case 2:
    label = "Shadow and blur";
    skia(g).dropShadow(6, 10, 24, color(0, 120));
    fill(255);
    stroke(230);
    rect(-100, -80, 200, 110, 16);
    noStroke();
    fill(240, 80, 120);
    skia(g).blur(10 + 10 * sin(t));
    circle(0, 65, 50);
    break;

  case 3:
    label = "Clip to a shape";
    skia(g).clip(star);
    for (int y = -120; y < 120; y += 12) {
      fill(y % 24 == 0 ? #0F9B8E : #F9D423);
      rect(-120, y + 6 * sin(t * 2), 240, 12);
    }
    noClip();
    break;

  case 4:
    label = "Layer: fades as one";
    fill(60);
    rect(-120, -10, 240, 20);
    skia(g).beginLayer(127 + 100 * sin(t));
    rings();
    skia(g).endLayer();
    break;

  case 5:
    label = "Layer: one shadow";
    skia(g).dropShadow(8, 8, 12, color(0, 160));
    skia(g).beginLayer();
    rings();
    skia(g).endLayer();
    break;
  }
  skia(g).noEffect();
  fill(60);
  textSize(20);
  text(label, 0, 145);
}

void rings() {
  fill(#E94E77);
  circle(-40, -25, 110);
  fill(#3A86FF);
  circle(40, -25, 110);
  fill(#FFBE0B);
  circle(0, 40, 110);
}
