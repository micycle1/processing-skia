[![](https://jitpack.io/v/micycle1/processing-skia.svg)](https://jitpack.io/#micycle1/processing-skia)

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

It supports the same drawing functions as the default renderer, and `createGraphics(w, h, SKIA)`. `g.getNative()` returns the Skija [`Canvas`](https://github.com/HumbleUI/Skija/), with the sketch's transformation applied, for everything else. Call it again each frame and after changing the transformation.

On Windows and Linux, sketches open in a [GLFW](https://www.glfw.org/) window, which takes much less time than P2D's. `surface.getNative()` returns its handle as a `Long`, and `displayWidth` and `displayHeight` are in pixels, whatever the display's scale. macOS uses the same window as P2D, as do the others if GLFW can't start or Java is started with `-Dskia.window=jogl`.

GLSL shaders work as in P2D, with `loadShader()`, `filter(shader)`, and `shader()` for fills and images. They need a window, and these are different:
* Strokes and text are drawn without the shader.
* A vertex shader only gets the corners of a rectangle around each shape, so it can't be used to move vertices.
* `vertTexCoord` goes from 0 to 1 across the shape.
* `resolution` is always in pixels, like `gl_FragCoord`, whatever the `pixelDensity()`.

A shader is run once for every shape if it uses `vertTexCoord` or an image, or if its uniforms or the fill change in between. Otherwise shapes share the result. See the *skiaShaders* example.

Not supported: 3D, `texture()`, and shaders for points, lines and lights.

As with the default renderer, strokes are offset by half a pixel so that thin lines are crisp. `hint(ENABLE_STROKE_PURE)` turns that off.

### Extras
Skia can do more than Processing has functions for. `skia(g)` gives access to these, for the sketch or for a `PGraphics` made with `SKIA`:

| | |
|---|---|
| `fill(gradient)`, `stroke(gradient)` | Use a `linearGradient(x1, y1, x2, y2, colors...)`, `radialGradient(x, y, radius, colors...)` or `sweepGradient(x, y, colors...)` |
| `strokeDash(dash, gap, ...)`, `strokeDashOffset(offset)`, `noStrokeDash()` | Dashed strokes |
| `blur(radius)`, `dropShadow(x, y, radius, color)`, `noEffect()` | Blur, or give a shadow or glow to, whatever is drawn next |
| `clip(shape)`, `clip(shape, x, y)` | Draw only inside a `PShape`, until `noClip()` |
| `beginLayer()`, `beginLayer(alpha)`, `endLayer()` | Draw several things as if they were one image, with the blend mode, blur or shadow set beforehand |

```java
skia(g).fill(linearGradient(0, 0, width, 0, #FF5F6D, #FFC371));
skia(g).dropShadow(5, 5, 20, color(0, 100));
circle(200, 200, 100);
```

`pushStyle()` and `popStyle()` include gradients, dashes, blur and shadows. Pixel functions such as `get()` and `filter()` cannot be used within a layer. See the *skiaExtras* example.
