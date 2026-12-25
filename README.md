# processing-skia

**Skia** is an open source 2D graphics library which provides common APIs that work across a variety of hardware and software platforms.

**Skija** provides high-quality Java bindings for Skia.

**processing-skia** is a 2D renderer for Processing that draws with Skia, using Skija's [bindings](https://github.com/HumbleUI/Skija/blob/master/docs/Getting%20Started.md).

## Requirements
* Processing 4
* Windows, macOS or Linux (so far tested only on Windows)

## Installation
Unzip `skia.zip` into the `libraries` folder of your sketchbook and restart Processing. To build it from source, run `mvn package`, which creates `target/skia.zip`.

## Usage

```java
import static com.github.micycle1.skia.Skia.*;

void setup() {
  size(800, 800, SKIA);
}

void draw() {
  background(255);
  ellipse(mouseX, mouseY, 50, 50);
}
```

Import it by typing the line above: *Sketch → Import Library* adds a plain `import com.github.micycle1.skia.*;`, with which the renderer is called `Skia.SKIA`.

It supports the same drawing functions as the default renderer, and `createGraphics(w, h, SKIA)`. `g.getNative()` returns the Skija [`Canvas`](https://github.com/HumbleUI/Skija/), with the sketch's transformation applied, for blurs, gradients, path effects and so on. Call it again each frame and after changing the transformation.

Not supported: 3D, `texture()` and `PShader`.

As with the default renderer, strokes are offset by half a pixel so that thin lines are crisp. `hint(ENABLE_STROKE_PURE)` turns that off.
