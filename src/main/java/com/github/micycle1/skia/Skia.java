package com.github.micycle1.skia;

/**
 * Holds the name of the Skia renderer, for use with <code>size()</code>:
 *
 * <pre>
 * import static com.github.micycle1.skia.Skia.*;
 *
 * void setup() {
 *   size(800, 800, SKIA);
 * }
 * </pre>
 *
 * Nothing else belongs in this class: sketches import all of its static members.
 */
public final class Skia {

	/** Processing loads renderers by class name, as with its own P2D constant. */
	public static final String SKIA = "com.github.micycle1.skia.PGraphicsSkia";

	private Skia() {
	}
}
