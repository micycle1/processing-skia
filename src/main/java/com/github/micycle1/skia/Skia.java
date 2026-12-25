package com.github.micycle1.skia;

import io.github.humbleui.skija.Shader;
import processing.core.PGraphics;

/**
 * The name of the Skia renderer, for use with <code>size()</code>, and access to
 * what it can do beyond ordinary Processing:
 *
 * <pre>
 * import static com.github.micycle1.skia.Skia.*;
 *
 * void setup() {
 *   size(800, 800, SKIA);
 *   skia(g).fill(linearGradient(0, 0, width, 0, #FF0000, #0000FF));
 *   circle(400, 400, 300);
 * }
 * </pre>
 *
 * Sketches import all static members of this class, so there should be few. One with
 * the same name as any PApplet method would be hidden by it.
 */
public final class Skia {

	/** Processing loads renderers by class name, as with its own P2D constant. */
	public static final String SKIA = "com.github.micycle1.skia.PGraphicsSkia";

	private Skia() {
	}

	/** Gives access to the extra methods of a sketch's <code>g</code>, or of a PGraphics made with SKIA. */
	public static PGraphicsSkia skia(PGraphics g) {
		if (g instanceof PGraphicsSkia) {
			return (PGraphicsSkia) g;
		}
		throw new IllegalArgumentException("This needs the SKIA renderer: use size(w, h, SKIA) or createGraphics(w, h, SKIA)");
	}

	/** A gradient from one point to another, through evenly spaced colors. */
	public static Shader linearGradient(float x1, float y1, float x2, float y2, int... colors) {
		return colors.length == 1 ? Shader.makeColor(colors[0]) : Shader.makeLinearGradient(x1, y1, x2, y2, check(colors));
	}

	/** A gradient from the centre of a circle to its edge, through evenly spaced colors. */
	public static Shader radialGradient(float x, float y, float radius, int... colors) {
		return colors.length == 1 ? Shader.makeColor(colors[0])
				: Shader.makeRadialGradient(x, y, Math.max(radius, 0.001f), check(colors));
	}

	/** A gradient clockwise around a point, starting from the right, through evenly spaced colors. */
	public static Shader sweepGradient(float x, float y, int... colors) {
		return colors.length == 1 ? Shader.makeColor(colors[0]) : Shader.makeSweepGradient(x, y, check(colors));
	}

	private static int[] check(int[] colors) {
		if (colors.length == 0) {
			throw new IllegalArgumentException("A gradient needs at least one color");
		}
		return colors;
	}
}
