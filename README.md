# processing-skia

[![JitPack](https://jitpack.io/v/micycle1/processing-skia.svg)](https://jitpack.io/#micycle1/processing-skia)

A [Skia](https://skia.org/) renderer for Processing 4.

## Overview

*processing-skia* adds a renderer called `SKIA` to Processing. For most 2D sketches, you can use it instead of JAVA2D, FX2D or P2D. You still call the usual Processing drawing functions, but the drawing is done by Skia, through its Java bindings ([Skija](https://github.com/HumbleUI/Skija/)). Behaviour follows Processing's default renderer, `PGraphicsJava2D`.

The library also provides features of Skia that Processing does not have, such as gradients, dashed strokes, shadows and layers. You can also draw directly on the Skia canvas.

## Quick start

1. [Download skia.zip](https://github.com/micycle1/processing-skia/releases/latest/download/skia.zip). You can also build it yourself with `mvn package`, which creates `target/skia.zip`.
2. Unzip the file into the `libraries` folder in your sketchbook.
3. Restart Processing.

Then add the import to your sketch and pass `SKIA` to `size()`:

```java
import static com.github.micycle1.skia.Skia.*;

void setup() {
  size(800, 600, SKIA);  // was size(800, 600, P2D);
}

void draw() {
  background(255);
  circle(mouseX, mouseY, 50);
}
```

You can also use `fullScreen(SKIA)` and `createGraphics(w, h, SKIA)`. If you add the import through **Sketch → Import Library**, write `Skia.SKIA` instead of `SKIA`.

`SKIA` does not support 3D drawing, `texture()`, or shaders for points, lines and lights.

## Skia extras

You can reach the extra methods through `skia()`. Use `skia(g)` for the sketch itself, or `skia(pg)` for an offscreen buffer that was created with `SKIA`.

```java
skia(g).fill(linearGradient(0, 0, width, 0, #FF5F6D, #FFC371));
skia(g).dropShadow(5, 5, 20, color(0, 100));
circle(200, 200, 100);
```

![Six examples: gradients, dashed strokes, shadow and blur, clipping to a star, a faded layer and a layer with one shadow](images/extras.png)

<p align="center"><em>From the <a href="examples/skiaExtras/skiaExtras.pde">skiaExtras</a> example</em></p>

| Feature | Methods |
|---|---|
| Gradients for fills or strokes | Pass `linearGradient()`, `radialGradient()` or `sweepGradient()` to `fill()` or `stroke()` |
| Dashed strokes | `strokeDash(dash, gap, ...)`, `strokeDashOffset(offset)`, `noStrokeDash()` |
| Blur and shadows | `blur(radius)`, `dropShadow(x, y, radius, color)`, `noEffect()` |
| Clipping to a `PShape` | `clip(shape)` or `clip(shape, x, y)`, then `noClip()` |
| Layers, for blending a group of shapes or adding an effect to it | `beginLayer()` or `beginLayer(alpha)`, then `endLayer()` |

To apply a blend mode or an effect to a layer, set it before you call `beginLayer()`. You cannot use pixel operations, such as `get()` and `filter()`, inside a layer.

For anything else, you can draw on the Skija canvas, which you get with `(Canvas) g.getNative()`. The canvas has the current transformation applied to it. You should therefore get the canvas again in each frame, and again after you change the transformation. The [skiaRenderer](examples/skiaRenderer/skiaRenderer.pde) example uses the canvas to draw a glow.

## Shaders

You can use GLSL shaders in a `SKIA` window with `loadShader()`, `shader()` and `filter(shader)`, as you would with P2D. The [skiaShaders](examples/skiaShaders/skiaShaders.pde) example shows how.

There are some differences from P2D:

- `shader()` changes how fills and images are drawn, but not strokes or text.
- A vertex shader receives only the corners of the rectangle that surrounds each shape. It therefore cannot move the individual vertices of a shape.
- `vertTexCoord` goes from 0 to 1 across each shape.
- `resolution` is measured in physical pixels.

## The sketch window

On Windows and Linux, the sketch window is created with [GLFW](https://www.glfw.org/). GLFW starts faster than JOGL, which P2D uses, but it requires OpenGL 3.3. On macOS, the window is created with JOGL.

If the window cannot be created, you can switch to JOGL by starting Java with `-Dskia.window=jogl`.

When the window is created with GLFW, `displayWidth` and `displayHeight` are measured in physical pixels.
