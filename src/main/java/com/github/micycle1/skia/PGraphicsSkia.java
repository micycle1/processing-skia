package com.github.micycle1.skia;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;

import org.lwjgl.opengl.GL12C;

import io.github.humbleui.skija.Bitmap;
import io.github.humbleui.skija.BlendMode;
import io.github.humbleui.skija.Blender;
import io.github.humbleui.skija.Canvas;
import io.github.humbleui.skija.ClipMode;
import io.github.humbleui.skija.ColorAlphaType;
import io.github.humbleui.skija.ColorFilter;
import io.github.humbleui.skija.ColorSpace;
import io.github.humbleui.skija.ColorType;
import io.github.humbleui.skija.Data;
import io.github.humbleui.skija.DirectContext;
import io.github.humbleui.skija.FilterMipmap;
import io.github.humbleui.skija.FilterMode;
import io.github.humbleui.skija.FilterTileMode;
import io.github.humbleui.skija.Font;
import io.github.humbleui.skija.FontEdging;
import io.github.humbleui.skija.FontMgr;
import io.github.humbleui.skija.FontStyle;
import io.github.humbleui.skija.Image;
import io.github.humbleui.skija.ImageFilter;
import io.github.humbleui.skija.ImageInfo;
import io.github.humbleui.skija.Matrix33;
import io.github.humbleui.skija.MipmapMode;
import io.github.humbleui.skija.Paint;
import io.github.humbleui.skija.PaintMode;
import io.github.humbleui.skija.PaintStrokeCap;
import io.github.humbleui.skija.PaintStrokeJoin;
import io.github.humbleui.skija.Path;
import io.github.humbleui.skija.PathBuilder;
import io.github.humbleui.skija.PathEffect;
import io.github.humbleui.skija.PathFillMode;
import io.github.humbleui.skija.PathOp;
import io.github.humbleui.skija.RuntimeEffect;
import io.github.humbleui.skija.SamplingMode;
import io.github.humbleui.skija.Shader;
import io.github.humbleui.skija.Surface;
import io.github.humbleui.skija.TextBlob;
import io.github.humbleui.skija.TextLine;
import io.github.humbleui.skija.Typeface;
import io.github.humbleui.types.RRect;
import io.github.humbleui.types.Rect;
import processing.core.PApplet;
import processing.core.PFont;
import processing.core.PGraphics;
import processing.core.PImage;
import processing.core.PMatrix;
import processing.core.PMatrix2D;
import processing.core.PMatrix3D;
import processing.core.PShape;
import processing.core.PSurface;
import processing.opengl.PShader;

/**
 * A 2D renderer that draws with Skia. Behaviour follows Processing's default
 * renderer, PGraphicsJava2D, parts of which it is adapted from.
 */
public class PGraphicsSkia extends PGraphics {

	private static final SamplingMode MIPMAPS = new FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR);

	/** Skia typefaces for fonts made with createFont(), shared by all Skia renderers. */
	private static final Map<PFont, Typeface> TYPEFACES = Collections.synchronizedMap(new WeakHashMap<>());

	private static Typeface defaultTypeface;

	/** Blends as max(B - A, 0), which none of Skia's built-in modes do. */
	private static Blender subtractBlender;

	private Surface skSurface;
	/** The GPU context that skSurface belongs to, or null if it is in main memory. */
	private DirectContext gpuContext;
	private Canvas canvas;
	private boolean ownsSurface;
	/** Canvas save depth to return to when the clip is removed. */
	private int baseSaveCount;

	private final Paint fillPaint = new Paint();
	private final Paint strokePaint = new Paint().setMode(PaintMode.STROKE);
	private final Paint imagePaint = new Paint();
	/** Overwrites pixels, whatever the current style. */
	private final Paint copyPaint = new Paint().setBlendMode(BlendMode.SRC);
	private Shader fillShader, strokeShader;
	private int filteredTint;
	private boolean hasTintFilter;

	/** Style that Processing doesn't have, so which PStyle can't hold. */
	private record SkiaStyle(Shader fillShader, Shader strokeShader, float[] dash, float dashOffset, Effect effect) {
	}

	private final Deque<SkiaStyle> skiaStyles = new ArrayDeque<>();
	private float[] dash;
	private float dashOffset;
	/** Blur or shadow for everything that is drawn, or null. */
	private Effect effect;

	/** A filter, the same for only the shadow if it is one, and how far beyond a shape its result can reach. */
	private record Effect(ImageFilter filter, ImageFilter shadow, float reach) {
	}

	/** What to go back to when a layer ends. */
	private record Layer(int baseSaveCount, int blendMode, Effect effect) {
	}

	private final Deque<Layer> layers = new ArrayDeque<>();

	/** While clip(PShape) is collecting the outline of a shape, that outline. Nothing is drawn then. */
	private Path outline;

	private final PMatrix2D matrix = new PMatrix2D();
	private final PMatrix2D[] matrixStack = new PMatrix2D[MATRIX_STACK_DEPTH];
	private int matrixStackDepth;
	private boolean matrixChanged;
	private boolean strokeShifted;

	private PathBuilder path;
	private PathBuilder auxPath;
	private boolean openContour, breakShape;
	/** Triangles or quads of the current shape that are yet to be drawn, or null. */
	private PathBuilder pieces;
	private float[] curveCoordX, curveCoordY, curveDrawX, curveDrawY;

	private Font font;
	private Typeface fontTypeface;

	/** The shader for fills and images, or null. */
	private PShaderSkia glslShader;
	private int textureWrap = CLAMP;
	/** The canvas as the last frame left it, kept only once a shader has asked for it. */
	private Image previousFrame;
	private boolean keepPreviousFrame;

	/** What was last read from the surface, kept so that loops over get() are fast. */
	private int[] readback;
	private boolean readbackValid;

	private record TextKey(Typeface typeface, float size, boolean smooth, String text) {
	}

	/** Recently drawn or measured text, since shaping it is slow. */
	private final Map<TextKey, TextLine> textLines = new LinkedHashMap<>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<TextKey, TextLine> eldest) {
			if (size() > 1000) {
				eldest.getValue().close();
				return true;
			}
			return false;
		}
	};

	// FRAME

	@Override
	public PSurface createSurface() {
		return surface = PSurfaceGLFW.isUsable() ? new PSurfaceGLFW(this) : new PSurfaceSkia(this);
	}

	@Override
	public void setSize(int w, int h) {
		// JOGL reports the initial size again after the first frame. Reapplying the
		// settings then would repaint the background over what has been drawn.
		if (w != width || h != height) {
			super.setSize(w, h);
		}
	}

	/** Returns the Skia canvas, set up with the sketch's current transformation. */
	@Override
	public Object getNative() {
		return canvas == null ? null : canvas();
	}

	@Override
	public void beginDraw() {
		Surface current = acquireSurface();
		if (current != skSurface) {
			skSurface = current;
			canvas = skSurface.getCanvas();
			canvas.save();
			baseSaveCount = canvas.getSaveCount();
			layers.clear();
		}
		readbackValid = false;
		if (keepPreviousFrame) {
			takePreviousFrame();
		}
		boolean antialias = smooth != 0;
		fillPaint.setAntiAlias(antialias);
		strokePaint.setAntiAlias(antialias);

		checkSettings();
		resetMatrix();
		vertexCount = 0;
	}

	private Surface acquireSurface() {
		if (primaryGraphics && surface instanceof SkiaWindow) {
			ownsSurface = false;
			GpuTarget gpu = ((SkiaWindow) surface).gpu();
			gpuContext = gpu.context();
			return gpu.acquire(pixelWidth, pixelHeight);
		}
		if (skSurface != null && skSurface.getWidth() == pixelWidth && skSurface.getHeight() == pixelHeight) {
			return skSurface;
		}
		if (skSurface != null) {
			skSurface.close();
		}
		ownsSurface = true;
		ImageInfo info = new ImageInfo(pixelWidth, pixelHeight, ColorType.RGBA_8888, ColorAlphaType.PREMUL, ColorSpace.getSRGB());
		GpuTarget gpu = windowGpu();
		if (gpu != null && gpu.isRenderThread()) {
			gpuContext = gpu.context();
			return gpu.makeOffscreen(this, info);
		}
		gpuContext = null;
		return Surface.makeRaster(info);
	}

	/** What the sketch's window draws with, or null if that isn't Skia. */
	private GpuTarget windowGpu() {
		PSurface main = parent == null ? null : parent.getSurface();
		return main instanceof SkiaWindow ? ((SkiaWindow) main).gpu() : null;
	}

	@Override
	public void endDraw() {
		if (!layers.isEmpty()) {
			showWarning("Missing endLayer() before the end of drawing");
			while (!layers.isEmpty()) {
				endLayer();
			}
		}
		if (!primaryGraphics) {
			setModified();
		}
	}

	@Override
	public void dispose() {
		if (previousFrame != null) {
			previousFrame.close();
			previousFrame = null;
		}
		if (ownsSurface && skSurface != null) {
			skSurface.close();
			skSurface = null;
			canvas = null;
		}
		super.dispose();
	}

	/** The canvas, with the current transformation applied. */
	private Canvas canvas() {
		return canvas(false);
	}

	/**
	 * The canvas, set up for filling or stroking. Strokes are moved by half a pixel so
	 * that a 1 pixel line at whole coordinates covers one row of pixels instead of
	 * half covering two. The default renderer does the same, and also has
	 * ENABLE_STROKE_PURE to prevent it.
	 */
	private Canvas canvas(boolean forStroke) {
		readbackValid = false;
		boolean shift = forStroke && smooth != 0 && !hints[ENABLE_STROKE_PURE];
		if (matrixChanged || shift != strokeShifted) {
			float d = pixelDensity, offset = shift ? 0.5f : 0;
			canvas.setMatrix(new Matrix33(d * matrix.m00, d * matrix.m01, d * matrix.m02 + offset, d * matrix.m10, d * matrix.m11,
					d * matrix.m12 + offset, 0, 0, 1));
			matrixChanged = false;
			strokeShifted = shift;
		}
		return canvas;
	}

	// STYLE

	@Override
	protected void fillFromCalc() {
		drawPieces(); // they have the previous colour
		super.fillFromCalc();
		fillPaint.setColor(fillColor);
		setFillShader(null);
	}

	@Override
	public void noFill() {
		super.noFill();
		setFillShader(null);
	}

	@Override
	public void noStroke() {
		super.noStroke();
		setStrokeShader(null);
	}

	/** Fills with a shader until the fill is next changed. */
	void setFillShader(Shader shader) {
		if (shader != fillShader) {
			drawPieces();
			fillPaint.setShader(shader);
			fillPaint.setColor(shader == null ? fillColor : 0xFF000000);
			fillShader = shader;
		}
	}

	/** Strokes with a shader until the stroke is next changed. */
	void setStrokeShader(Shader shader) {
		if (shader != strokeShader) {
			strokePaint.setShader(shader);
			strokePaint.setColor(shader == null ? strokeColor : 0xFF000000);
			strokeShader = shader;
		}
	}

	@Override
	protected void strokeFromCalc() {
		super.strokeFromCalc();
		strokePaint.setColor(strokeColor);
		setStrokeShader(null);
	}

	@Override
	public void strokeWeight(float weight) {
		super.strokeWeight(weight);
		strokePaint.setStrokeWidth(weight);
	}

	@Override
	public void strokeCap(int cap) {
		super.strokeCap(cap);
		strokePaint.setStrokeCap(
				cap == ROUND ? PaintStrokeCap.ROUND : cap == PROJECT ? PaintStrokeCap.SQUARE : PaintStrokeCap.BUTT);
	}

	@Override
	public void strokeJoin(int join) {
		super.strokeJoin(join);
		strokePaint.setStrokeJoin(
				join == ROUND ? PaintStrokeJoin.ROUND : join == MITER ? PaintStrokeJoin.MITER : PaintStrokeJoin.BEVEL);
		strokePaint.setStrokeMiter(10); // the java.awt.BasicStroke default
	}

	/** Fills with a gradient, or any other Skia shader, until the fill is next changed. */
	public void fill(Shader shader) {
		fill = true;
		setFillShader(shader);
	}

	/** Strokes with a gradient, or any other Skia shader, until the stroke is next changed. */
	public void stroke(Shader shader) {
		stroke = true;
		setStrokeShader(shader);
	}

	/**
	 * Makes strokes dashed. Unless strokeCap() is SQUARE, the caps lengthen each dash
	 * by the stroke weight.
	 *
	 * @param lengths of the dashes and gaps in turn: one number makes them all the same
	 */
	public void strokeDash(float... lengths) {
		float total = 0;
		for (float length : lengths) {
			if (!(length >= 0)) {
				throw new IllegalArgumentException("strokeDash() lengths can't be negative");
			}
			total += length;
		}
		if (total == 0) {
			noStrokeDash();
			return;
		}
		// Skia needs an even number. Repeating an odd number is what SVG does.
		int n = lengths.length;
		dash = new float[n % 2 == 0 ? n : 2 * n];
		for (int i = 0; i < dash.length; i++) {
			dash[i] = lengths[i % n];
		}
		updateDash();
	}

	/** Sets how far into the pattern of dashes a stroke starts. Animate it to make them move. */
	public void strokeDashOffset(float offset) {
		dashOffset = offset;
		updateDash();
	}

	public void noStrokeDash() {
		dash = null;
		updateDash();
	}

	private void updateDash() {
		try (PathEffect dashes = dash == null ? null : PathEffect.makeDash(dash, dashOffset)) {
			strokePaint.setPathEffect(dashes);
		}
	}

	/**
	 * Blurs everything drawn from now on, by about the given distance. Replaces any
	 * shadow. To blur several things as one, call this before beginLayer().
	 */
	public void blur(float radius) {
		// As in CSS and canvas shadows, the standard deviation is half the radius
		setEffect(radius > 0 ? new Effect(ImageFilter.makeBlur(radius / 2, radius / 2, FilterTileMode.DECAL), null, radius * 1.5f) : null);
	}

	/**
	 * Adds a shadow to everything drawn from now on, or a glow if it isn't offset.
	 * Replaces any blur. The offset follows the current transformation. To give several
	 * things one shadow, call this before beginLayer().
	 */
	public void dropShadow(float offsetX, float offsetY, float radius, int color) {
		float sigma = Math.max(radius, 0) / 2;
		float reach = Math.max(Math.abs(offsetX), Math.abs(offsetY)) + 3 * sigma;
		setEffect(new Effect(ImageFilter.makeDropShadow(offsetX, offsetY, sigma, sigma, color),
				ImageFilter.makeDropShadowOnly(offsetX, offsetY, sigma, sigma, color), reach));
	}

	/** Turns off blur() and dropShadow(). */
	public void noEffect() {
		setEffect(null);
	}

	private void setEffect(Effect newEffect) {
		if (newEffect != effect) {
			effect = newEffect;
			ImageFilter filter = effect == null ? null : effect.filter;
			fillPaint.setImageFilter(filter);
			strokePaint.setImageFilter(filter);
			imagePaint.setImageFilter(filter);
		}
	}

	@Override
	public void pushStyle() {
		super.pushStyle();
		skiaStyles.push(new SkiaStyle(fillShader, strokeShader, dash, dashOffset, effect));
	}

	@Override
	public void popStyle() {
		super.popStyle();
		SkiaStyle s = skiaStyles.pop();
		setFillShader(s.fillShader);
		setStrokeShader(s.strokeShader);
		if (dash != s.dash || dashOffset != s.dashOffset) {
			dash = s.dash;
			dashOffset = s.dashOffset;
			updateDash();
		}
		setEffect(s.effect);
	}

	@Override
	protected void blendModeImpl() {
		BlendMode mode;
		switch (blendMode) {
			case BLEND : mode = BlendMode.SRC_OVER; break;
			case ADD : mode = BlendMode.PLUS; break;
			case DARKEST : mode = BlendMode.DARKEN; break;
			case LIGHTEST : mode = BlendMode.LIGHTEN; break;
			case DIFFERENCE : mode = BlendMode.DIFFERENCE; break;
			case EXCLUSION : mode = BlendMode.EXCLUSION; break;
			case MULTIPLY : mode = BlendMode.MULTIPLY; break;
			case SCREEN : mode = BlendMode.SCREEN; break;
			case OVERLAY : mode = BlendMode.OVERLAY; break;
			case HARD_LIGHT : mode = BlendMode.HARD_LIGHT; break;
			case SOFT_LIGHT : mode = BlendMode.SOFT_LIGHT; break;
			case DODGE : mode = BlendMode.COLOR_DODGE; break;
			case BURN : mode = BlendMode.COLOR_BURN; break;
			case SUBTRACT :
				fillPaint.setBlender(subtractBlender());
				strokePaint.setBlender(subtractBlender());
				imagePaint.setBlender(subtractBlender());
				return;
			case REPLACE : mode = BlendMode.SRC; break;
			default :
				showMissingWarning("blendMode");
				return;
		}
		fillPaint.setBlendMode(mode);
		strokePaint.setBlendMode(mode);
		imagePaint.setBlendMode(mode);
	}

	private static synchronized Blender subtractBlender() {
		if (subtractBlender == null) {
			try (RuntimeEffect effect = RuntimeEffect.makeForBlender(
					"half4 main(half4 a, half4 b) { return half4(max(b.rgb - a.rgb, 0), min(a.a + b.a, 1)); }")) {
				subtractBlender = effect.makeBlender(null);
			}
		}
		return subtractBlender;
	}

	@Override
	protected void backgroundImpl() {
		readbackValid = false;
		// clear() respects the clip but ignores the transformation and blend mode,
		// which is also how the default renderer behaves.
		canvas.clear(backgroundAlpha ? backgroundColor : backgroundColor | 0xFF000000);
	}

	// CLIP

	@Override
	protected void clipImpl(float x1, float y1, float x2, float y2) {
		noClip();
		canvas().clipRect(Rect.makeLTRB(x1, y1, x2, y2));
	}

	@Override
	public void noClip() {
		canvas.restoreToCount(baseSaveCount);
		canvas.save();
		matrixChanged = true; // restoring also reverts the canvas transformation
	}

	/**
	 * Limits drawing to the inside of a shape, placed as by shape(). As with the other
	 * clip(), this replaces the current clip and ends with noClip(). Whether the shape
	 * is filled doesn't matter, and any lines, images and text in it are ignored.
	 */
	public void clip(PShape shape, float x, float y) {
		Path clip;
		outline = new Path();
		try {
			shape(shape, x, y);
		} finally {
			clip = outline;
			outline = null;
		}
		noClip();
		canvas.setMatrix(Matrix33.makeScale(pixelDensity));
		canvas.clipPath(clip, ClipMode.INTERSECT, smooth != 0);
		clip.close();
	}

	public void clip(PShape shape) {
		clip(shape, 0, 0);
	}

	/** Adds to the outline being collected, which has the sketch's transformation applied. */
	private void addToOutline(Path p) {
		try (Path transformed = p.makeTransform(
				new Matrix33(matrix.m00, matrix.m01, matrix.m02, matrix.m10, matrix.m11, matrix.m12, 0, 0, 1))) {
			Path union = Path.makeCombining(outline, transformed, PathOp.UNION);
			if (union != null) {
				outline.close();
				outline = union;
			}
		}
	}

	// LAYERS

	/** Starts a layer that is drawn opaquely. */
	public void beginLayer() {
		beginLayer(colorModeA);
	}

	/**
	 * Starts a layer: what is drawn until endLayer() is combined first and then drawn
	 * as if it were a single image, using the given alpha and the current blend mode,
	 * blur or shadow, and clip. The layer itself starts out transparent, with the
	 * normal blend mode and no blur or shadow. Pixel functions such as get() and
	 * filter() can't be used within a layer.
	 */
	public void beginLayer(float alpha) {
		try (Paint composite = compositePaint(PApplet.constrain(alpha / colorModeA, 0, 1))) {
			canvas().saveLayer((Rect) null, composite);
		}
		layers.push(new Layer(baseSaveCount, blendMode, effect));
		baseSaveCount = canvas.getSaveCount();
		blendMode(BLEND);
		noEffect();
	}

	/** Draws the layer, and restores the blend mode, blur or shadow, and clip it started with. */
	public void endLayer() {
		if (layers.isEmpty()) {
			showWarning("Need to call beginLayer() first");
			return;
		}
		canvas.restoreToCount(baseSaveCount - 1);
		matrixChanged = true;
		readbackValid = false;
		Layer layer = layers.pop();
		baseSaveCount = layer.baseSaveCount;
		blendMode(layer.blendMode);
		setEffect(layer.effect);
	}

	private void warnIfInLayer() {
		if (!layers.isEmpty()) {
			showWarning("Pixels can't be read or written between beginLayer() and endLayer()");
		}
	}

	// PRIMITIVES

	@Override
	public void point(float x, float y) {
		if (!stroke || outline != null) {
			return;
		}
		if (dash != null) {
			strokePaint.setPathEffect(null); // a point could fall in a gap
		}
		// A circle, or an upright square if the stroke cap isn't ROUND
		drawStroke(Rect.makeXYWH(x, y, 0, 0), (c, paint) -> c.drawPoint(x, y, paint));
		if (dash != null) {
			updateDash();
		}
	}

	@Override
	public void line(float x1, float y1, float x2, float y2) {
		if (stroke && outline == null) {
			drawStroke(orderedRect(x1, y1, x2, y2), (c, paint) -> c.drawLine(x1, y1, x2, y2, paint));
		}
	}

	@Override
	public void triangle(float x1, float y1, float x2, float y2, float x3, float y3) {
		drawPolygon(x1, y1, x2, y2, x3, y3);
	}

	@Override
	public void quad(float x1, float y1, float x2, float y2, float x3, float y3, float x4, float y4) {
		drawPolygon(x1, y1, x2, y2, x3, y3, x4, y4);
	}

	private void drawPolygon(float... coords) {
		try (PathBuilder builder = new PathBuilder()) {
			builder.moveTo(coords[0], coords[1]);
			for (int i = 2; i < coords.length; i += 2) {
				builder.lineTo(coords[i], coords[i + 1]);
			}
			drawPath(builder.closePath());
		}
	}

	/**
	 * Draws one triangle or quad of a shape. Without a stroke they are collected and
	 * drawn together, or the background would show through where their edges meet.
	 */
	private void drawPiece(float... coords) {
		if (stroke || !fill || outline != null || glslShader != null) {
			drawPieces();
			drawPolygon(coords);
			return;
		}
		if (pieces == null) {
			pieces = new PathBuilder(PathFillMode.WINDING);
		}
		// Wind them all the same way, or overlapping ones would cancel out
		int n = coords.length;
		float area = 0;
		for (int i = 0; i < n; i += 2) {
			area += coords[i] * coords[(i + 3) % n] - coords[(i + 2) % n] * coords[i + 1];
		}
		pieces.moveTo(coords[0], coords[1]);
		for (int i = 2; i < n; i += 2) {
			int j = area < 0 ? n - i : i;
			pieces.lineTo(coords[j], coords[j + 1]);
		}
		pieces.closePath();
	}

	private void drawPieces() {
		if (pieces != null) {
			try (PathBuilder builder = pieces; Path p = builder.detach()) {
				pieces = null;
				if (effect == null) {
					canvas().drawPath(p, fillPaint);
				} else {
					drawWithEffect(p.getBounds(), true, false, (c, paint) -> c.drawPath(p, paint));
				}
			}
		}
	}

	private void drawPath(PathBuilder builder) {
		try (Path p = builder.detach()) {
			if (outline != null) {
				addToOutline(p);
			} else {
				draw(p.getBounds(), (c, paint) -> c.drawPath(p, paint));
			}
		}
	}

	/** Fills and strokes something, given its bounds and how to draw it with a paint. */
	private void draw(Rect bounds, BiConsumer<Canvas, Paint> shape) {
		if (!fill || glslShader == null || !canUse(glslShader, false)) {
			drawStyled(bounds, shape);
			return;
		}
		try (Shader result = shaderRunner().paint(this, shaderPass(bounds, new float[] { 0, 0, 1, 1 }, null, fillColor))) {
			if (result != null) {
				fillPaint.setShader(result).setColor(0xFF000000);
				drawStyled(bounds, shape);
				fillPaint.setShader(fillShader).setColor(fillShader == null ? fillColor : 0xFF000000);
			}
		}
	}

	private void drawStyled(Rect bounds, BiConsumer<Canvas, Paint> shape) {
		if (effect != null) {
			drawWithEffect(bounds, fill, stroke, shape);
			return;
		}
		if (fill) {
			shape.accept(canvas(), fillPaint);
		}
		if (stroke) {
			shape.accept(canvas(true), strokePaint);
		}
	}

	/** Strokes something that is never filled. */
	private void drawStroke(Rect bounds, BiConsumer<Canvas, Paint> shape) {
		if (effect != null) {
			drawWithEffect(bounds, false, true, shape);
		} else {
			shape.accept(canvas(true), strokePaint);
		}
	}

	/**
	 * Applies the effect to the fill and stroke as one, or the stroke's shadow would fall on
	 * the fill. A shadow is drawn by itself, with the shape on top. Skia can draw both at once,
	 * but on a GPU that leaves parts of earlier shapes around later ones.
	 */
	private void drawWithEffect(Rect bounds, boolean fills, boolean strokes, BiConsumer<Canvas, Paint> shape) {
		float reach = effect.reach + (strokes ? 1 + strokeWeight * 5 : 1); // half the weight, times the miter limit
		boolean grouped = effect.shadow != null && blendMode != BLEND;
		try (Paint composite = compositePaint(1);
				Paint plainFill = fillPaint.makeClone().setImageFilter(null).setBlendMode(BlendMode.SRC_OVER);
				Paint plainStroke = strokePaint.makeClone().setImageFilter(null).setBlendMode(BlendMode.SRC_OVER)) {
			int count = canvas().save();
			canvas.clipRect(Rect.makeLTRB(bounds.getLeft() - reach, bounds.getTop() - reach, bounds.getRight() + reach,
					bounds.getBottom() + reach));
			if (grouped) { // blend the shape and its shadow as one
				composite.setImageFilter(null);
				canvas.saveLayer((Rect) null, composite);
				composite.setBlendMode(BlendMode.SRC_OVER);
			}
			if (effect.shadow != null) {
				composite.setImageFilter(effect.shadow);
			}
			int inner = canvas.saveLayer((Rect) null, composite);
			fillAndStroke(shape, fills ? plainFill : null, strokes ? plainStroke : null);
			canvas.restoreToCount(inner);
			matrixChanged = true; // restoring also reverts the canvas transformation
			if (effect.shadow != null) {
				fillAndStroke(shape, fills ? plainFill : null, strokes ? plainStroke : null);
			}
			canvas.restoreToCount(count);
			matrixChanged = true;
		}
		if (grouped && gpuContext != null) {
			gpuContext.flush(); // or parts of this layer can show up in the next
		}
	}

	private void fillAndStroke(BiConsumer<Canvas, Paint> shape, Paint fillWith, Paint strokeWith) {
		if (fillWith != null) {
			shape.accept(canvas(), fillWith);
		}
		if (strokeWith != null) {
			shape.accept(canvas(true), strokeWith);
		}
	}

	/** For drawing a layer, with the current blend mode and effect. */
	private Paint compositePaint(float opacity) {
		return imagePaint.makeClone().setColorFilter(null).setAlphaf(opacity);
	}

	@Override
	protected void rectImpl(float x1, float y1, float x2, float y2) {
		Rect r = orderedRect(x1, y1, x2, y2);
		if (outline != null) {
			addToOutline(Path.makeRect(r));
		} else {
			draw(r, (c, paint) -> c.drawRect(r, paint));
		}
	}

	@Override
	protected void rectImpl(float x1, float y1, float x2, float y2, float tl, float tr, float br, float bl) {
		RRect r = RRect.makeComplexLTRB(x1, y1, x2, y2, new float[] { tl, tr, br, bl });
		if (outline != null) {
			addToOutline(Path.makeRRect(r));
		} else {
			draw(r, (c, paint) -> c.drawRRect(r, paint));
		}
	}

	@Override
	protected void ellipseImpl(float x, float y, float w, float h) {
		Rect r = orderedRect(x, y, x + w, y + h);
		if (outline != null) {
			addToOutline(Path.makeOval(r));
		} else {
			draw(r, (c, paint) -> c.drawOval(r, paint));
		}
	}

	@Override
	protected void arcImpl(float x, float y, float w, float h, float start, float stop, int mode) {
		float from = start * RAD_TO_DEG;
		float sweep = (stop - start) * RAD_TO_DEG;
		// By default, arcs are filled as a pie but only stroked along the curve.
		if (mode == CHORD || outline != null) {
			try (PathBuilder builder = new PathBuilder()) {
				if (mode == 0 || mode == PIE) {
					builder.moveTo(x + w / 2, y + h / 2).arcTo(Rect.makeXYWH(x, y, w, h), from, sweep, false);
				} else {
					builder.addArc(Rect.makeXYWH(x, y, w, h), from, sweep);
				}
				drawPath(builder.closePath());
			}
			return;
		}
		draw(Rect.makeXYWH(x, y, w, h), (c, paint) -> {
			boolean toCentre = mode == PIE || mode == 0 && paint.getMode() == PaintMode.FILL;
			c.drawArc(x, y, x + w, y + h, from, sweep, toCentre, paint);
		});
	}

	private static Rect orderedRect(float x1, float y1, float x2, float y2) {
		return Rect.makeLTRB(Math.min(x1, x2), Math.min(y1, y2), Math.max(x1, x2), Math.max(y1, y2));
	}

	// SHAPES

	@Override
	protected PShape createShapeFamily(int type) {
		return new PShape(this, type);
	}

	@Override
	protected PShape createShapePrimitive(int kind, float... p) {
		return new PShape(this, kind, p);
	}

	@Override
	public PShape loadShape(String filename, String options) {
		String extension = PApplet.getExtension(filename);
		if (extension.equals("svg") || extension.equals("svgz")) {
			return new PShapeSkia(parent.loadXML(filename));
		}
		showWarning("Unsupported format: " + filename);
		return null;
	}

	@Override
	public void beginShape(int kind) {
		shape = kind;
		vertexCount = 0;
		curveVertexCount = 0;
		path = null;
		auxPath = null;
		breakShape = false;
	}

	@Override
	public void texture(PImage image) {
		showMethodWarning("texture");
	}

	@Override
	public void vertex(float x, float y) {
		curveVertexCount = 0;
		if (shape == POLYGON) {
			vertexCount++;
			if (path == null || breakShape) {
				moveTo(x, y);
				breakShape = false;
			} else {
				path.lineTo(x, y);
			}
			return;
		}

		if (vertexCount == vertices.length) {
			float[][] temp = new float[vertexCount << 1][VERTEX_FIELD_COUNT];
			System.arraycopy(vertices, 0, temp, 0, vertexCount);
			vertices = temp;
		}
		vertices[vertexCount][X] = x;
		vertices[vertexCount][Y] = y;
		vertexCount++;

		switch (shape) {
			case POINTS :
				point(x, y);
				break;
			case LINES :
				if (vertexCount % 2 == 0) {
					line(vx(2), vy(2), x, y);
				}
				break;
			case TRIANGLES :
				if (vertexCount % 3 == 0) {
					drawPiece(vx(3), vy(3), vx(2), vy(2), x, y);
				}
				break;
			case TRIANGLE_STRIP :
				if (vertexCount >= 3) {
					drawPiece(vx(2), vy(2), x, y, vx(3), vy(3));
				}
				break;
			case TRIANGLE_FAN :
				if (vertexCount >= 3) {
					drawPiece(vertices[0][X], vertices[0][Y], vx(2), vy(2), x, y);
				}
				break;
			case QUAD :
			case QUADS :
				if (vertexCount % 4 == 0) {
					drawPiece(vx(4), vy(4), vx(3), vy(3), vx(2), vy(2), x, y);
				}
				break;
			case QUAD_STRIP :
				if (vertexCount >= 4 && vertexCount % 2 == 0) {
					drawPiece(vx(4), vy(4), vx(2), vy(2), x, y, vx(3), vy(3));
				}
				break;
			default :
				break;
		}
	}

	/** X coordinate of the nth most recent vertex. */
	private float vx(int n) {
		return vertices[vertexCount - n][X];
	}

	/** Y coordinate of the nth most recent vertex. */
	private float vy(int n) {
		return vertices[vertexCount - n][Y];
	}

	private void moveTo(float x, float y) {
		if (path == null) {
			// java.awt.geom.GeneralPath, used by the default renderer, also winds non-zero
			path = new PathBuilder(PathFillMode.WINDING);
		}
		path.moveTo(x, y);
	}


	@Override
	public void vertex(float x, float y, float z) {
		showDepthWarningXYZ("vertex");
	}

	@Override
	public void vertex(float[] v) {
		vertex(v[X], v[Y]);
	}

	@Override
	public void vertex(float x, float y, float u, float v) {
		showVariationWarning("vertex(x, y, u, v)");
	}

	@Override
	public void vertex(float x, float y, float z, float u, float v) {
		showDepthWarningXYZ("vertex");
	}

	@Override
	public void beginContour() {
		if (openContour) {
			showWarning("Already called beginContour()");
			return;
		}
		// Contours build up on a second path so that the main one can still be closed.
		PathBuilder contours = auxPath;
		auxPath = path;
		path = contours;
		breakShape = contours != null;
		openContour = true;
	}

	@Override
	public void endContour() {
		if (!openContour) {
			showWarning("Need to call beginContour() first");
			return;
		}
		if (path != null) {
			path.closePath();
		}
		PathBuilder contours = path;
		path = auxPath;
		auxPath = contours;
		openContour = false;
	}

	@Override
	public void endShape(int mode) {
		if (openContour) {
			endContour();
			showWarning("Missing endContour() before endShape()");
		}
		if (path != null && shape == POLYGON) {
			if (mode == CLOSE) {
				path.closePath();
			}
			if (auxPath != null) {
				try (Path contours = auxPath.detach()) {
					path.addPath(contours);
				}
			}
			drawPath(path);
		}
		if (path != null) {
			path.close();
			path = null;
		}
		if (auxPath != null) {
			auxPath.close();
			auxPath = null;
		}
		drawPieces();
		shape = 0;
	}

	@Override
	public void bezierVertex(float x1, float y1, float x2, float y2, float x3, float y3) {
		bezierVertexCheck();
		path.cubicTo(x1, y1, x2, y2, x3, y3);
	}

	@Override
	public void bezierVertex(float x2, float y2, float z2, float x3, float y3, float z3, float x4, float y4, float z4) {
		showDepthWarningXYZ("bezierVertex");
	}

	@Override
	public void quadraticVertex(float cx, float cy, float x, float y) {
		bezierVertexCheck();
		path.quadTo(cx, cy, x, y);
	}

	@Override
	public void quadraticVertex(float x2, float y2, float z2, float x4, float y4, float z4) {
		showDepthWarningXYZ("quadVertex");
	}

	@Override
	protected void curveVertexCheck() {
		super.curveVertexCheck();
		if (curveCoordX == null) {
			curveCoordX = new float[4];
			curveCoordY = new float[4];
			curveDrawX = new float[4];
			curveDrawY = new float[4];
		}
	}

	@Override
	protected void curveVertexSegment(float x1, float y1, float x2, float y2, float x3, float y3, float x4, float y4) {
		curveCoordX[0] = x1;
		curveCoordX[1] = x2;
		curveCoordX[2] = x3;
		curveCoordX[3] = x4;
		curveCoordY[0] = y1;
		curveCoordY[1] = y2;
		curveCoordY[2] = y3;
		curveCoordY[3] = y4;
		curveToBezierMatrix.mult(curveCoordX, curveDrawX);
		curveToBezierMatrix.mult(curveCoordY, curveDrawY);
		if (path == null || breakShape) {
			moveTo(curveDrawX[0], curveDrawY[0]);
			breakShape = false;
		}
		path.cubicTo(curveDrawX[1], curveDrawY[1], curveDrawX[2], curveDrawY[2], curveDrawX[3], curveDrawY[3]);
	}

	@Override
	public void curveVertex(float x, float y, float z) {
		showDepthWarningXYZ("curveVertex");
	}

	// IMAGES

	@Override
	protected void imageImpl(PImage img, float x1, float y1, float x2, float y2, int u1, int v1, int u2, int v2) {
		if (img.width <= 0 || img.height <= 0 || outline != null) {
			return;
		}
		if (glslShader != null && canUse(glslShader, true)) {
			Rect dest = Rect.makeLTRB(Math.min(x1, x2), Math.min(y1, y2), Math.max(x1, x2), Math.max(y1, y2));
			float w = img.width, h = img.height;
			// From corners given in any order to left, top, right and bottom
			float[] uv = { (x1 <= x2 ? u1 : u2) / w, (y1 <= y2 ? v1 : v2) / h, (x1 <= x2 ? u2 : u1) / w, (y1 <= y2 ? v2 : v1) / h };
			try (Shader shader = shaderRunner().paint(this, shaderPass(dest, uv, img, tint ? tintColor : 0xFFFFFFFF));
					Paint paint = compositePaint(1).setShader(shader)) {
				if (shader != null) {
					canvas().drawRect(dest, paint);
				}
			}
			return;
		}
		updateTintFilter();
		int d = img.pixelDensity;
		drawImage(img, Rect.makeLTRB(u1 * d, v1 * d, u2 * d, v2 * d), Rect.makeLTRB(x1, y1, x2, y2), imagePaint);
	}

	private void drawImage(PImage img, Rect source, Rect dest, Paint paint) {
		// Mipmaps blend in pixels from outside the source, so they only suit whole images
		boolean mipmap = smooth != 0 && isWhole(img, source) && isShrunk(source, dest);
		SamplingMode sampling = smooth == 0 ? SamplingMode.DEFAULT : mipmap ? MIPMAPS : SamplingMode.LINEAR;
		if (img instanceof PGraphicsSkia) {
			PGraphicsSkia pg = (PGraphicsSkia) img;
			if (pg.skSurface == null) {
				return; // not drawn to yet
			}
			// Drawing directly from another surface avoids reading it back, but isn't
			// possible if it belongs to a different GPU context (another window)
			if (pg.gpuContext == null || pg.gpuContext == gpuContext) {
				try (Image snapshot = pg.skSurface.makeImageSnapshot()) {
					canvas().drawImageRect(snapshot, source, dest, sampling, paint, !mipmap);
				}
				return;
			}
		}
		canvas().drawImageRect(toSkia(img), source, dest, sampling, paint, !mipmap);
	}

	private static boolean isWhole(PImage img, Rect source) {
		return source.getLeft() == 0 && source.getTop() == 0 && source.getRight() == img.pixelWidth
				&& source.getBottom() == img.pixelHeight;
	}

	/** Whether an image will cover fewer pixels than it has, in either direction. */
	private boolean isShrunk(Rect source, Rect dest) {
		float w = Math.abs(dest.getWidth()) * pixelDensity * PApplet.mag(matrix.m00, matrix.m10);
		float h = Math.abs(dest.getHeight()) * pixelDensity * PApplet.mag(matrix.m01, matrix.m11);
		return w < source.getWidth() || h < source.getHeight();
	}

	@Override
	public void copy(int sx, int sy, int sw, int sh, int dx, int dy, int dw, int dh) {
		copy(this, sx, sy, sw, sh, dx, dy, dw, dh);
	}

	@Override
	public void copy(PImage src, int sx, int sy, int sw, int sh, int dx, int dy, int dw, int dh) {
		if (src == this) {
			warnIfInLayer();
		}
		int d = src.pixelDensity;
		try (Paint plain = new Paint()) {
			drawImage(src, Rect.makeXYWH(sx * d, sy * d, sw * d, sh * d), Rect.makeXYWH(dx, dy, dw, dh), plain);
		}
	}

	@Override
	public void mask(int[] alpha) {
		if (primaryGraphics) {
			showWarning("mask() cannot be used on the main drawing surface");
		} else {
			super.mask(alpha);
		}
	}

	@Override
	public void mask(PImage alpha) {
		if (primaryGraphics) {
			showWarning("mask() cannot be used on the main drawing surface");
		} else {
			super.mask(alpha);
		}
	}

	private void updateTintFilter() {
		if (tint != hasTintFilter || (tint && tintColor != filteredTint)) {
			if (tint) {
				try (ColorFilter filter = ColorFilter.makeBlend(tintColor, BlendMode.MODULATE)) {
					imagePaint.setColorFilter(filter);
				}
			} else {
				imagePaint.setColorFilter(null);
			}
			hasTintFilter = tint;
			filteredTint = tintColor;
		}
	}

	/**
	 * Returns a Skia copy of the image, cached until its pixels change. The copy is
	 * held in main memory: Skia uploads it as needed, and it can be garbage
	 * collected on any thread.
	 */
	Image toSkia(PImage img) {
		Object cached = getCache(img);
		if (cached instanceof Image && !img.isModified() && !(img instanceof PGraphics)) {
			Image image = (Image) cached;
			if (image.getWidth() == img.pixelWidth && image.getHeight() == img.pixelHeight) {
				return image;
			}
		}
		if (img.pixels == null || img instanceof PGraphics) {
			img.loadPixels();
		}
		int[] source = argb(img);
		ColorAlphaType alpha = img.format == RGB ? ColorAlphaType.OPAQUE : ColorAlphaType.UNPREMUL;
		Image image = Image.makeRasterFromBytes(argbInfo(img.pixelWidth, img.pixelHeight, alpha), toBytes(source),
				img.pixelWidth * 4L);
		setCache(img, image);
		img.setModified(false);
		return image;
	}

	/** The image's pixels as ARGB, whatever its format. */
	static int[] argb(PImage img) {
		if (img.format == ALPHA) {
			int[] result = img.pixels.clone();
			for (int i = 0; i < result.length; i++) {
				result[i] = result[i] << 24 | 0xFFFFFF;
			}
			return result;
		}
		return img.format == RGB ? opaque(img.pixels) : img.pixels;
	}

	// GLSL SHADERS

	/**
	 * Loads a fragment shader written in GLSL, as for P2D. It can be used with
	 * shader() on fills and images, and with filter().
	 */
	@Override
	public PShader loadShader(String fragFilename) {
		return loadShader(fragFilename, null);
	}

	@Override
	public PShader loadShader(String fragFilename, String vertFilename) {
		if (!(parent.getSurface() instanceof SkiaWindow)) {
			showWarning("Shaders need a window opened with size(w, h, SKIA)");
			return null;
		}
		if (vertFilename != null) {
			showWarning("With SKIA, a vertex shader only gets the corners of a rectangle around each shape. Use P2D to move vertices.");
		}
		return PShaderSkia.load(parent, fragFilename, vertFilename);
	}

	/** Uses a shader for fills and images from now on. Strokes and text aren't affected. */
	@Override
	public void shader(PShader shader) {
		if (shader == null || shader instanceof PShaderSkia) {
			PShaderSkia s = (PShaderSkia) shader;
			if (s != null && !s.forShapes && !s.forImages) {
				showWarning("Point, line and light shaders aren't supported by SKIA");
				return;
			}
			glslShader = s;
		} else {
			showWarning("This shader belongs to another renderer. Use loadShader() to load it.");
		}
	}

	@Override
	public void shader(PShader shader, int kind) {
		if (kind == TRIANGLES) {
			shader(shader);
		} else {
			showWarning("Point, line and light shaders aren't supported by SKIA");
		}
	}

	@Override
	public void resetShader() {
		glslShader = null;
	}

	@Override
	public void resetShader(int kind) {
		if (kind == TRIANGLES) {
			resetShader();
		}
	}

	@Override
	public void textureWrap(int wrap) {
		textureWrap = wrap;
	}

	@Override
	public void filter(PShader shader) {
		if (!(shader instanceof PShaderSkia)) {
			showWarning("This shader belongs to another renderer. Use loadShader() to load it.");
			return;
		}
		boolean begin = skSurface == null;
		if (begin) {
			beginDraw();
		}
		PShaderSkia s = (PShaderSkia) shader;
		if (!s.forShapes && !s.forImages) {
			showWarning("Point, line and light shaders aren't supported by SKIA");
		} else if (!layers.isEmpty()) {
			warnIfInLayer();
		} else if (canRunShaders()) {
			ShaderRunner.Pass pass = new ShaderRunner.Pass(s, new PMatrix2D(), null, new float[] { 0, 0, 1, 1 }, this,
					tint ? tintColor : 0xFFFFFFFF, glWrap(), primaryGraphics);
			try (Image result = shaderRunner().run(this, pass)) {
				canvas.resetMatrix();
				matrixChanged = true;
				readbackValid = false;
				canvas.drawImage(result, 0, 0, copyPaint.setColor(0xFF000000));
			}
		}
		if (begin) {
			endDraw();
		}
	}

	private boolean canRunShaders() {
		GpuTarget gpu = windowGpu();
		if (gpuContext != null && gpu != null && gpu.isRenderThread() && gpu.context() == gpuContext) {
			return true;
		}
		showWarning("Shaders only work while drawing in, or to a PGraphics created in, setup() or draw() of a SKIA sketch");
		return false;
	}

	private boolean canUse(PShaderSkia shader, boolean forImage) {
		if (!(forImage ? shader.forImages : shader.forShapes)) {
			showWarning(forImage ? "Your shader needs to be of TEXTURE type to draw images, so they are drawn without it"
					: "Your shader needs to be of COLOR type to draw shapes, so they are drawn without it");
			return false;
		}
		return canRunShaders();
	}

	private ShaderRunner shaderRunner() {
		return windowGpu().shaderRunner();
	}

	/** Describes how to run the current shader for something about to be drawn. */
	private ShaderRunner.Pass shaderPass(Rect area, float[] uv, PImage image, int color) {
		PMatrix2D toPixels = new PMatrix2D();
		toPixels.scale(pixelDensity);
		toPixels.apply(matrix);
		return new ShaderRunner.Pass(glslShader, toPixels, area, uv, image, color, glWrap(), false);
	}

	private int glWrap() {
		return textureWrap == REPEAT ? GL12C.GL_REPEAT : GL12C.GL_CLAMP_TO_EDGE;
	}

	/** The canvas as the last frame left it, which is kept from now on. */
	Image previousFrame() {
		keepPreviousFrame = true;
		if (previousFrame == null) {
			takePreviousFrame();
		}
		return previousFrame;
	}

	private void takePreviousFrame() {
		if (previousFrame != null) {
			previousFrame.close();
		}
		previousFrame = skSurface.makeImageSnapshot();
	}

	/** The current contents of a graphics object that can be used directly, or null for other images. */
	Image snapshotOf(PImage img) {
		if (img instanceof PGraphicsSkia) {
			PGraphicsSkia pg = (PGraphicsSkia) img;
			if (pg.skSurface != null && (pg.gpuContext == null || pg.gpuContext == gpuContext)) {
				return pg.skSurface.makeImageSnapshot();
			}
		}
		return null;
	}

	// PIXELS

	/** Layout of Processing's ARGB ints when stored little-endian. */
	private static ImageInfo argbInfo(int width, int height, ColorAlphaType alpha) {
		return new ImageInfo(width, height, ColorType.BGRA_8888, alpha, ColorSpace.getSRGB());
	}

	/** RGB images may have anything in their alpha bits, but Skia needs them set. */
	private static int[] opaque(int[] rgb) {
		int[] result = new int[rgb.length];
		for (int i = 0; i < rgb.length; i++) {
			result[i] = rgb[i] | 0xFF000000;
		}
		return result;
	}

	private static byte[] toBytes(int[] argb) {
		byte[] bytes = new byte[argb.length * 4];
		ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(argb);
		return bytes;
	}

	@Override
	public void loadPixels() {
		if (pixels == null || pixels.length != pixelWidth * pixelHeight) {
			pixels = new int[pixelWidth * pixelHeight];
		}
		if (skSurface != null) {
			System.arraycopy(readback(), 0, pixels, 0, pixels.length);
		}
	}

	/** Current contents of the surface, which callers must not modify. */
	private int[] readback() {
		warnIfInLayer();
		int w = skSurface.getWidth(), h = skSurface.getHeight();
		if (!readbackValid || readback.length != w * h) {
			if (readback == null || readback.length != w * h) {
				readback = new int[w * h];
			}
			try (Bitmap bitmap = new Bitmap()) {
				bitmap.allocPixels(argbInfo(w, h, ColorAlphaType.UNPREMUL));
				skSurface.readPixels(bitmap, 0, 0);
				ByteBuffer.wrap(bitmap.readPixels()).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(readback);
			}
			readbackValid = true;
		}
		return readback;
	}

	/** Overwrites part of the surface, ignoring the clip, transformation and blend mode. */
	private void writePixels(int[] argb, int w, int h, int x, int y) {
		warnIfInLayer();
		readbackValid = false;
		try (Bitmap bitmap = new Bitmap()) {
			bitmap.installPixels(argbInfo(w, h, ColorAlphaType.UNPREMUL), toBytes(argb), w * 4L);
			skSurface.writePixels(bitmap, x, y);
		}
	}

	@Override
	public void updatePixels(int x, int y, int w, int h) {
		if (pixels != null && skSurface != null) {
			writePixels(pixels, pixelWidth, pixelHeight, 0, 0);
		}
		modified = true;
	}

	@Override
	public int get(int x, int y) {
		if (x < 0 || y < 0 || x >= pixelWidth || y >= pixelHeight || skSurface == null) {
			return 0;
		}
		return readback()[y * pixelWidth + x];
	}

	@Override
	protected void getImpl(int sourceX, int sourceY, int sourceWidth, int sourceHeight, PImage target, int targetX, int targetY) {
		if (skSurface == null) {
			return;
		}
		int[] source = readback();
		for (int row = 0; row < sourceHeight; row++) {
			System.arraycopy(source, (sourceY + row) * pixelWidth + sourceX, target.pixels,
					(targetY + row) * target.pixelWidth + targetX, sourceWidth);
		}
	}

	@Override
	public void set(int x, int y, int argb) {
		if (x < 0 || y < 0 || x >= pixelWidth || y >= pixelHeight) {
			return;
		}
		// Drawn as a rectangle because, unlike pixel writes, Skia can batch those
		readbackValid = false;
		canvas.resetMatrix();
		matrixChanged = true;
		copyPaint.setColor(argb);
		canvas.drawRect(Rect.makeXYWH(x, y, 1, 1), copyPaint);
	}

	@Override
	protected void setImpl(PImage source, int sourceX, int sourceY, int sourceWidth, int sourceHeight, int targetX, int targetY) {
		if (source instanceof PGraphics) {
			source.loadPixels();
		}
		int[] region = source.pixels;
		if (sourceWidth != source.pixelWidth || sourceHeight != source.pixelHeight) {
			region = new int[sourceWidth * sourceHeight];
			for (int row = 0; row < sourceHeight; row++) {
				System.arraycopy(source.pixels, (sourceY + row) * source.pixelWidth + sourceX, region, row * sourceWidth, sourceWidth);
			}
		}
		writePixels(source.format == RGB ? opaque(region) : region, sourceWidth, sourceHeight, targetX, targetY);
	}

	// TEXT

	/** The font Processing uses when a sketch doesn't choose one. */
	static synchronized Typeface defaultTypeface() {
		if (defaultTypeface == null) {
			try (InputStream input = PApplet.class.getResourceAsStream("/font/ProcessingSansPro-Regular.ttf")) {
				defaultTypeface = input == null ? null : load(input.readAllBytes());
			} catch (java.io.IOException e) {
				showWarning("Could not read the default font: " + e.getMessage());
			}
		}
		return defaultTypeface;
	}

	@Override
	protected PFont createDefaultFont(float size) {
		PFont created = super.createDefaultFont(size);
		if (defaultTypeface() != null) {
			TYPEFACES.put(created, defaultTypeface());
		}
		return created;
	}

	@Override
	protected PFont createFont(String name, float size, boolean smooth, char[] charset) {
		PFont created = super.createFont(name, size, smooth, charset);
		String lower = name.toLowerCase();
		if (created != null && (lower.endsWith(".ttf") || lower.endsWith(".otf"))) {
			Typeface typeface = load(parent.loadBytes(name));
			if (typeface != null) {
				TYPEFACES.put(created, typeface);
			}
		}
		return created;
	}

	private static Typeface load(byte[] file) {
		try (Data data = Data.makeFromBytes(file)) {
			return FontMgr.getDefault().makeFromData(data);
		}
	}

	/** Finds the Skia equivalent of a font, or null if it only has bitmap glyphs. */
	private static Typeface typefaceFor(PFont pfont) {
		Typeface typeface = TYPEFACES.get(pfont);
		if (typeface == null && pfont.getNative() instanceof java.awt.Font) {
			java.awt.Font awt = (java.awt.Font) pfont.getNative();
			String face = awt.getFontName().toLowerCase();
			FontStyle style = face.contains("bold") ? (face.contains("italic") ? FontStyle.BOLD_ITALIC : FontStyle.BOLD)
					: face.contains("italic") ? FontStyle.ITALIC : FontStyle.NORMAL;
			typeface = FontMgr.getDefault().matchFamilyStyle(awt.getFamily(), style);
			if (typeface != null) {
				TYPEFACES.put(pfont, typeface);
			}
		}
		return typeface;
	}

	@Override
	protected boolean textModeCheck(int mode) {
		return mode == MODEL;
	}

	@Override
	protected void handleTextSize(float size) {
		Typeface typeface = fontTypeface = typefaceFor(textFont);
		if (font != null) {
			font.close();
			font = null;
		}
		if (typeface != null) {
			font = new Font(typeface, size).setSubpixel(true)
					.setEdging(textFont.isSmooth() ? FontEdging.ANTI_ALIAS : FontEdging.ALIAS);
		}
		super.handleTextSize(size);
	}

	@Override
	protected float textWidthImpl(char[] buffer, int start, int stop) {
		if (textFont == null) {
			defaultFontOrDeath("textWidth");
		}
		if (font == null) {
			return super.textWidthImpl(buffer, start, stop);
		}
		return start == stop ? 0 : textLine(buffer, start, stop).getWidth();
	}

	@Override
	protected void textLineImpl(char[] buffer, int start, int stop, float x, float y) {
		if (font == null) {
			super.textLineImpl(buffer, start, stop, x, y);
		} else if (start != stop && outline == null) {
			TextLine line = textLine(buffer, start, stop);
			if (effect == null) {
				canvas().drawTextLine(line, x, y, fillPaint);
				return;
			}
			try (TextBlob blob = line.getTextBlob()) {
				if (blob != null) { // it is null for spaces
					drawWithEffect(blob.getBounds().offset(x, y), true, false, (c, paint) -> c.drawTextLine(line, x, y, paint));
				}
			}
		}
	}

	/** Shapes text, with kerning and substitutes for characters missing from the font. */
	private TextLine textLine(char[] buffer, int start, int stop) {
		String text = new String(buffer, start, stop - start);
		return textLines.computeIfAbsent(new TextKey(fontTypeface, textSize, textFont.isSmooth(), text),
				key -> TextLine.make(text, font));
	}

	// TRANSFORMATIONS

	@Override
	public void pushMatrix() {
		if (matrixStackDepth == matrixStack.length) {
			throw new RuntimeException(ERROR_PUSHMATRIX_OVERFLOW);
		}
		if (matrixStack[matrixStackDepth] == null) {
			matrixStack[matrixStackDepth] = new PMatrix2D();
		}
		matrixStack[matrixStackDepth++].set(matrix);
	}

	@Override
	public void popMatrix() {
		if (matrixStackDepth == 0) {
			throw new RuntimeException(ERROR_PUSHMATRIX_UNDERFLOW);
		}
		matrix.set(matrixStack[--matrixStackDepth]);
		matrixChanged = true;
	}

	@Override
	public void translate(float tx, float ty) {
		matrix.translate(tx, ty);
		matrixChanged = true;
	}

	@Override
	public void rotate(float angle) {
		matrix.rotate(angle);
		matrixChanged = true;
	}

	@Override
	public void scale(float s) {
		scale(s, s);
	}

	@Override
	public void scale(float sx, float sy) {
		matrix.scale(sx, sy);
		matrixChanged = true;
	}

	@Override
	public void shearX(float angle) {
		applyMatrix(1, (float) Math.tan(angle), 0, 0, 1, 0);
	}

	@Override
	public void shearY(float angle) {
		applyMatrix(1, 0, 0, (float) Math.tan(angle), 1, 0);
	}

	@Override
	public void resetMatrix() {
		matrix.reset();
		matrixChanged = true;
	}

	@Override
	public void applyMatrix(float n00, float n01, float n02, float n10, float n11, float n12) {
		matrix.apply(n00, n01, n02, n10, n11, n12);
		matrixChanged = true;
	}

	@Override
	public PMatrix getMatrix() {
		return matrix.get();
	}

	@Override
	public PMatrix2D getMatrix(PMatrix2D target) {
		if (target == null) {
			target = new PMatrix2D();
		}
		target.set(matrix);
		return target;
	}

	@Override
	public PMatrix3D getMatrix(PMatrix3D target) {
		showVariationWarning("getMatrix");
		return target;
	}

	@Override
	public void setMatrix(PMatrix2D source) {
		matrix.set(source);
		matrixChanged = true;
	}

	@Override
	public void setMatrix(PMatrix3D source) {
		showVariationWarning("setMatrix");
	}

	@Override
	public void printMatrix() {
		matrix.print();
	}

	@Override
	public float screenX(float x, float y) {
		return matrix.multX(x, y);
	}

	@Override
	public float screenY(float x, float y) {
		return matrix.multY(x, y);
	}
}
