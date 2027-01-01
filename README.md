# processing-skia

[![JitPack](https://jitpack.io/v/micycle1/processing-skia.svg)](https://jitpack.io/#micycle1/processing-skia)

**SKIA is a drop-in alternative to JAVA2D, FX2D and P2D for most 2D sketches in Processing 4.** It draws with [Skia](https://skia.org/) via [Skija](https://github.com/HumbleUI/Skija/).

## Switch an existing sketch

[Download skia.zip](https://github.com/micycle1/processing-skia/releases/latest/download/skia.zip), unzip it into your sketchbook’s `libraries` folder, and restart Processing. To build from source, run `mvn package` to create `target/skia.zip`.

Add the import below and pass `SKIA` as the third argument to `size()`. Standard Processing drawing calls stay the same.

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

- For fullscreen or offscreen drawing, use `fullScreen(SKIA)` or `createGraphics(w, h, SKIA)`.
- With the import from **Sketch → Import Library**, use `Skia.SKIA` instead of `SKIA`.
- Renderer-specific code may need changes. SKIA doesn’t support 3D, `texture()` or point, line and light shaders. See [P2D shaders](#p2d-shaders).

## Skia extras

With the static import above, use `skia(g)` for the sketch or `skia(pg)` for an offscreen SKIA buffer. See [skiaExtras](examples/skiaExtras/skiaExtras.pde).

```java
skia(g).fill(linearGradient(0, 0, width, 0, #FF5F6D, #FFC371));
skia(g).dropShadow(5, 5, 20, color(0, 100));
circle(200, 200, 100);
```

| Effect | API |
|---|---|
| Gradient fill or stroke | Pass `linearGradient(x1, y1, x2, y2, colors...)`, `radialGradient(x, y, radius, colors...)` or `sweepGradient(x, y, colors...)` to `fill()` or `stroke()` |
| Dashed strokes | `strokeDash(dash, gap, ...)`, `strokeDashOffset(offset)`, `noStrokeDash()` |
| Blur and shadows | `blur(radius)`, `dropShadow(x, y, radius, color)`, `noEffect()` |
| Clip to a PShape | `clip(shape)` or `clip(shape, x, y)`, then `noClip()` to reset |
| Apply a blend mode or effect to a group | Set it before `beginLayer()` or `beginLayer(alpha)`, draw the group, then call `endLayer()` |

`pushStyle()` and `popStyle()` preserve gradients, dashes, blur and shadows. Pixel operations such as `get()` and `filter()` are unavailable inside a layer.

For direct Skija access, `(Canvas) g.getNative()` returns the canvas with the current transformation applied. Call it each frame and after changing the transformation. See [skiaRenderer](examples/skiaRenderer/skiaRenderer.pde).

## P2D shaders

Use `loadShader()`, `filter(shader)` and `shader()` in a SKIA window. See [skiaShaders](examples/skiaShaders/skiaShaders.pde).

- `shader()` affects fills and images. Strokes and text keep their usual appearance.
- Vertex shaders receive only the corners of each shape’s bounding rectangle, so they can’t move individual vertices.
- `vertTexCoord` runs from 0 to 1 across each shape. `resolution` is in physical pixels, like `gl_FragCoord`, regardless of `pixelDensity()`.

Shapes share a shader result unless the shader uses `vertTexCoord` or an image, or the uniforms or fill change between shapes.

## Window and pixel behaviour

On Windows and Linux, SKIA uses [GLFW](https://www.glfw.org/) for faster startup. GLFW windows require OpenGL 3.3 or later. `surface.getNative()` returns the GLFW handle as a `Long`. `displayWidth` and `displayHeight` are in physical pixels.

macOS uses JOGL, as P2D does. SKIA also uses JOGL if GLFW fails to initialise. If window creation fails, start Java with `-Dskia.window=jogl` to force JOGL.

Like JAVA2D, SKIA offsets strokes by half a pixel to keep thin lines crisp. Use `hint(ENABLE_STROKE_PURE)` to disable this.
