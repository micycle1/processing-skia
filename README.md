# processing-skia

**Skia** is an open source 2D graphics library which provides common APIs that work across a variety of hardware and software platforms.

**Skija** provides high-quality Java bindings for Skia.

**processing-skia** brings Skia to Processing sketches, using Skija's [bindings](https://github.com/HumbleUI/Skija/blob/master/docs/Getting%20Started.md).

It can be used in two ways: as a renderer in its own right, or to add Skia drawing to a `P2D` or `P3D` sketch.

## Requirements
* Processing 4
* Windows, macOS or Linux (so far tested only on Windows)

## Installation
Unzip `skia.zip` into the `libraries` folder of your sketchbook and restart Processing. To build it from source, run `mvn package`, which creates `target/skia.zip`.

## The Skia renderer

```java
import static micycle.processingSkia.Skia.*;

void setup() {
  size(800, 800, SKIA);
}

void draw() {
  background(255);
  ellipse(mouseX, mouseY, 50, 50);
}
```

Import it by typing the line above: *Sketch → Import Library* adds a plain `import micycle.processingSkia.*;`, with which the renderer is called `Skia.SKIA`.

It supports the same drawing functions as the default renderer, and `createGraphics(w, h, SKIA)`. `g.getNative()` returns the Skija [`Canvas`](https://github.com/HumbleUI/Skija/), with the sketch's transformation applied, for blurs, gradients, path effects and so on. Call it again each frame and after changing the transformation.

Not supported: 3D, `texture()` and `PShader`.

As with the default renderer, strokes are offset by half a pixel so that thin lines are crisp. `hint(ENABLE_STROKE_PURE)` turns that off.

## Skia inside P2D and P3D

```java
import micycle.processingSkia.SkiaCanvas;
import io.github.humbleui.skija.*;

Canvas skiaCanvas;

void setup() {
  size(800, 800, P2D);
  skiaCanvas = SkiaCanvas.getSkiaCanvas(this);
}

void draw() {
  background(255);
  Paint fill = new Paint().setShader(Shader.makeLinearGradient(400, 300, 400, 500, new int[] {0xFFFFA500, 0xFF4CA387}));
  skiaCanvas.drawCircle(400, 400, 200, fill);
}
```

Skija has moved since version 1.0 of this library. In existing sketches, change `org.jetbrains.skija` to `io.github.humbleui.skija`, import `Point` and `Rect` from `io.github.humbleui.types`, and build paths with `PathBuilder`.

<p align="center">
<img src="resources/result_example.png" alt="Example" width="400"/></p>

## More examples

A number of example Processing sketches are provided in [examples](https://github.com/micycle1/processing-skia/tree/main/examples).

<table>
  <tr>
    <td align="center" valign="center"><b>Dash Stroke</td>
    <td align="center" valign="center"><b>Text on Path</td>
    <td align="center" valign="center"><b></td>
  </tr>
  <tr>
    <td valign="top" width = 33%><img src="resources/dashStroke.gif"></td>
    <td valign="top" width = 33%><img src="resources/textOnPath.gif"></td>
    <td valign="top" width = 33%><img src="resources/squares_example.gif"></td>
  </tr>
</table>
