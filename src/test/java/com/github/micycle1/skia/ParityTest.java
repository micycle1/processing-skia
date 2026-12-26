package com.github.micycle1.skia;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static processing.core.PConstants.*;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.function.Consumer;

import javax.imageio.ImageIO;

import org.junit.Test;

import processing.awt.PGraphicsJava2D;
import processing.core.PApplet;
import processing.core.PFont;
import processing.core.PGraphics;
import processing.core.PImage;
import processing.core.PMatrix2D;
import processing.core.PShape;
import processing.data.XML;

/**
 * Draws the same things with the default renderer and with Skia (in main memory, so
 * no window is needed) and compares the results. Images of any mismatch are written
 * to target/parity.
 */
public class ParityTest {

	private static final int W = 200, H = 160;

	/** Allowed difference per pixel, summed over the channels: for antialiased edges, and for flat colour. */
	private static final int EDGES = 150, FLAT = 12;

	private final PApplet sketch = new PApplet();

	private <T extends PGraphics> T prepare(T g, int w, int h) {
		g.setParent(sketch);
		g.setPrimary(false);
		g.setSize(w, h);
		g.beginDraw();
		return g;
	}

	/** Allows shapes to be off by a pixel, as antialiasing and stroke alignment differ. */
	private void compare(String name, Consumer<PGraphics> scene) {
		compare(name, 0.004, EDGES, scene);
	}

	private void compare(String name, double tolerance, int allowed, Consumer<PGraphics> scene) {
		PGraphics expected = prepare(new PGraphicsJava2D(), W, H);
		PGraphics actual = prepare(new PGraphicsSkia(), W, H);
		for (PGraphics g : new PGraphics[] { expected, actual }) {
			g.background(230);
			scene.accept(g);
			g.endDraw();
			g.loadPixels();
		}
		int bad = 0;
		for (int y = 1; y < H - 1; y++) {
			for (int x = 1; x < W - 1; x++) {
				if (!hasMatch(expected.pixels[y * W + x], actual.pixels, x, y, allowed) || !hasMatch(actual.pixels[y * W + x], expected.pixels, x, y, allowed)) {
					bad++;
				}
			}
		}
		if (bad > tolerance * W * H) {
			write(name + "-java2d", expected.pixels);
			write(name + "-skia", actual.pixels);
		}
		assertTrue(name + ": " + bad + " of " + W * H + " pixels differ", bad <= tolerance * W * H);
	}

	private static boolean hasMatch(int c, int[] pixels, int x, int y, int allowed) {
		for (int dy = -1; dy <= 1; dy++) {
			for (int dx = -1; dx <= 1; dx++) {
				if (difference(c, pixels[(y + dy) * W + x + dx]) <= allowed) {
					return true;
				}
			}
		}
		return false;
	}

	private static int difference(int a, int b) {
		int sum = 0;
		for (int shift = 0; shift < 32; shift += 8) {
			sum += Math.abs((a >>> shift & 0xFF) - (b >>> shift & 0xFF));
		}
		return sum;
	}

	private static void write(String name, int[] pixels) {
		try {
			new File("target/parity").mkdirs();
			BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
			image.setRGB(0, 0, W, H, pixels, 0, W);
			ImageIO.write(image, "png", new File("target/parity/" + name + ".png"));
		} catch (java.io.IOException e) {
			throw new RuntimeException(e);
		}
	}

	// SHAPES

	@Test
	public void primitives() {
		compare("primitives", g -> {
			g.fill(80, 160, 255);
			g.strokeWeight(3);
			g.rect(10, 10, 50, 30);
			g.rect(70, 10, 50, 30, 4, 12, 20, 0);
			g.ellipse(160, 25, 50, 30);
			g.triangle(10, 90, 35, 50, 60, 90);
			g.quad(70, 90, 80, 50, 120, 55, 115, 90);
			g.line(130, 50, 190, 90);
			g.strokeWeight(8);
			g.point(150, 80);
			g.noStroke();
			g.rect(10, 100, 50, 30);
			g.noFill();
			g.stroke(200, 0, 0);
			g.ellipse(100, 120, 40, 40);
		});
	}

	@Test
	public void negativeSizes() {
		compare("negativeSizes", g -> {
			g.rectMode(CORNERS);
			g.rect(80, 60, 20, 20);
			g.rectMode(CENTER);
			g.rect(130, 40, 40, 30);
			g.ellipseMode(RADIUS);
			g.ellipse(60, 110, 30, 20);
		});
	}

	@Test
	public void arcs() {
		int[] modes = { 0, OPEN, CHORD, PIE };
		compare("arcs", g -> {
			g.fill(255, 200, 0);
			g.strokeWeight(2);
			for (int i = 0; i < 4; i++) {
				if (modes[i] == 0) {
					g.arc(28 + i * 48, 40, 40, 50, 0.3f, 4);
				} else {
					g.arc(28 + i * 48, 40, 40, 50, 0.3f, 4, modes[i]);
				}
				g.arc(28 + i * 48, 110, 40, 40, -HALF_PI, TWO_PI, modes[i]);
			}
		});
	}

	@Test
	public void strokes() {
		compare("strokes", g -> {
			int[] caps = { ROUND, SQUARE, PROJECT }, joins = { MITER, BEVEL, ROUND };
			g.strokeWeight(12);
			g.noFill();
			for (int i = 0; i < 3; i++) {
				g.strokeCap(caps[i]);
				g.line(20, 20 + i * 20, 80, 20 + i * 20);
				g.strokeJoin(joins[i]);
				g.beginShape();
				g.vertex(110, 40 + i * 40);
				g.vertex(145, 15 + i * 40);
				g.vertex(180, 40 + i * 40);
				g.endShape();
			}
		});
	}

	@Test
	public void thinLinesAreCrisp() {
		PGraphics g = prepare(new PGraphicsSkia(), 20, 20);
		g.background(255);
		g.strokeCap(SQUARE);
		g.line(0, 10, 20, 10);
		assertEquals(0xFFFFFFFF, g.get(10, 9));
		assertEquals(0xFF000000, g.get(10, 10));
		assertEquals(0xFFFFFFFF, g.get(10, 11));
	}

	@Test
	public void vertexKinds() {
		int[] kinds = { POINTS, LINES, TRIANGLES, TRIANGLE_STRIP, TRIANGLE_FAN, QUADS, QUAD_STRIP };
		for (int kind : kinds) {
			compare("vertexKind" + kind, g -> {
				g.fill(120, 220, 120);
				g.beginShape(kind);
				for (int i = 0; i < 12; i++) {
					g.vertex(20 + i * 14, i % 2 == 0 ? 30 : 110 - i * 3);
				}
				g.endShape();
			});
		}
	}

	@Test
	public void curvesAndContours() {
		compare("curvesAndContours", g -> {
			g.fill(255, 150, 150);
			g.strokeWeight(2);
			g.beginShape();
			g.vertex(10, 10);
			g.vertex(90, 10);
			g.vertex(90, 70);
			g.vertex(10, 70);
			for (int i = 0; i < 2; i++) {
				g.beginContour();
				g.vertex(20 + i * 35, 25);
				g.vertex(20 + i * 35, 55);
				g.vertex(40 + i * 35, 55);
				g.vertex(40 + i * 35, 25);
				g.endContour();
			}
			g.endShape(CLOSE);
			g.beginShape();
			g.vertex(110, 20);
			g.bezierVertex(150, 0, 190, 40, 150, 70);
			g.quadraticVertex(100, 80, 110, 20);
			g.endShape();
			g.curveTightness(0.3f);
			g.beginShape();
			for (int i = 0; i < 7; i++) {
				g.curveVertex(10 + i * 28, i % 2 == 0 ? 100 : 145);
			}
			g.endShape();
			g.bezier(110, 90, 200, 90, 100, 150, 190, 150);
			g.curve(0, 0, 20, 90, 90, 90, 200, 0);
		});
	}

	@Test
	public void transformations() {
		compare("transformations", g -> {
			g.translate(60, 50);
			g.pushMatrix();
			g.rotate(0.5f);
			g.scale(1.5f, 0.8f);
			g.rect(-20, -20, 40, 40);
			g.popMatrix();
			g.translate(70, 0);
			g.shearX(0.4f);
			g.rect(-15, -15, 30, 30);
			g.setMatrix(new PMatrix2D(1, 0.2f, 40, -0.2f, 1, 110));
			g.shearY(-0.3f);
			g.ellipse(0, 0, 40, 30);
			g.applyMatrix(1, 0, 80, 0, 2, 0);
			g.rect(0, 0, 20, 10);
		});
	}

	@Test
	public void matrixQueries() {
		PGraphics a = prepare(new PGraphicsJava2D(), W, H), b = prepare(new PGraphicsSkia(), W, H);
		for (PGraphics g : new PGraphics[] { a, b }) {
			g.translate(12, 30);
			g.rotate(0.7f);
			g.scale(2, 3);
		}
		assertEquals(a.screenX(5, 6), b.screenX(5, 6), 0.001);
		assertEquals(a.screenY(5, 6), b.screenY(5, 6), 0.001);
		assertArrayEquals(a.getMatrix().get(null), b.getMatrix().get(null), 0.001f);
	}

	@Test
	public void clipping() {
		compare("clipping", g -> {
			g.noStroke();
			g.translate(20, 10);
			g.clip(10, 10, 60, 60);
			g.fill(255, 0, 0);
			g.ellipse(50, 50, 90, 90);
			g.clip(90, 20, 50, 50); // replaces the previous clip
			g.fill(0, 0, 255);
			g.rect(0, 0, 200, 200);
			g.noClip();
			g.fill(0, 160, 0);
			g.rect(20, 100, 120, 20); // the transformation must survive
		});
	}

	@Test
	public void blendModes() {
		int[] modes = { BLEND, ADD, SUBTRACT, DARKEST, LIGHTEST, DIFFERENCE, EXCLUSION, MULTIPLY, SCREEN, OVERLAY, HARD_LIGHT,
				SOFT_LIGHT, DODGE, BURN };
		for (int mode : modes) {
			// In these modes PImage.blendColor() mistakenly uses the source's blue for all
			// channels, so they can only be compared using a grey
			boolean grey = mode == SOFT_LIGHT || mode == BURN;
			for (int alpha : new int[] { 255, 120 }) {
				compare("blendMode" + mode + "alpha" + alpha, 0, FLAT, g -> {
					g.noStroke();
					g.fill(40, 120, 200);
					g.rect(0, 0, 100, 160);
					g.blendMode(mode);
					g.fill(grey ? 110 : 200, grey ? 110 : 90, grey ? 110 : 60, alpha);
					g.rect(30, 30, 140, 100);
				});
			}
		}
	}

	@Test
	public void replaceKeepsTransparency() {
		PGraphics g = prepare(new PGraphicsSkia(), 10, 10);
		g.background(255);
		g.noStroke();
		g.blendMode(REPLACE);
		g.fill(255, 0, 0, 128);
		g.rect(0, 0, 10, 10);
		assertEquals(0x80FF0000, g.get(5, 5));
	}

	@Test
	public void noSmooth() {
		PGraphics g = new PGraphicsSkia();
		g.setParent(sketch);
		g.setSize(50, 50);
		g.noSmooth();
		g.beginDraw();
		g.background(255);
		g.noStroke();
		g.fill(0);
		g.ellipse(25, 25, 30, 30);
		g.loadPixels();
		for (int p : g.pixels) {
			assertTrue(p == 0xFFFFFFFF || p == 0xFF000000);
		}
	}

	// IMAGES AND PIXELS

	private PImage testImage(int format) {
		PImage img = new PImage(40, 40, format);
		for (int i = 0; i < img.pixels.length; i++) {
			int x = i % 40, y = i / 40;
			img.pixels[i] = format == ALPHA ? x * 6 : (y * 6 << 24 | x * 6 << 16 | y * 6 << 8 | 90);
		}
		return img;
	}

	@Test
	public void images() {
		for (int format : new int[] { RGB, ARGB, ALPHA }) {
			compare("images" + format, 0.002, 30, g -> {
				PImage img = testImage(format);
				g.tint(255); // ALPHA images need a tint
				g.image(img, 10, 10);
				g.image(img, 60, 10, 80, 60);
				g.tint(255, 100, 0, 180);
				g.image(img, 10, 90);
				g.image(img, 60, 90, 40, 40, 10, 10, 30, 30);
			});
		}
	}

	@Test
	public void changedImagesAreRedrawn() {
		PGraphics g = prepare(new PGraphicsSkia(), 10, 10);
		PImage img = new PImage(10, 10, RGB);
		for (int color : new int[] { 0xFFFF0000, 0xFF00FF00 }) {
			img.loadPixels();
			java.util.Arrays.fill(img.pixels, color);
			img.updatePixels();
			g.image(img, 0, 0);
			assertEquals(color, g.get(5, 5));
		}
	}

	@Test
	public void pixelsSurviveARoundTrip() {
		PGraphics g = prepare(new PGraphicsSkia(), 64, 64);
		g.loadPixels();
		int[] original = g.pixels.clone();
		for (int i = 0; i < original.length; i++) {
			original[i] = 0xFF000000 | i * 4099;
		}
		System.arraycopy(original, 0, g.pixels, 0, original.length);
		g.updatePixels();
		java.util.Arrays.fill(g.pixels, 0);
		g.loadPixels();
		assertArrayEquals(original, g.pixels);
		assertArrayEquals(original, g.get().pixels);
		assertEquals(original[64 * 3 + 7], g.get(7, 3));
		assertEquals(original[64 * 11 + 13], g.get(10, 10, 5, 5).pixels[5 + 3]);
	}

	@Test
	public void getSeesLaterDrawing() {
		PGraphics g = prepare(new PGraphicsSkia(), 20, 20);
		g.background(255);
		assertEquals(0xFFFFFFFF, g.get(5, 5));
		g.set(5, 5, 0xFF123456);
		assertEquals(0xFF123456, g.get(5, 5));
		assertEquals(0xFFFFFFFF, g.get(6, 5));
		g.noStroke();
		g.fill(0);
		g.rect(0, 0, 20, 20);
		assertEquals(0xFF000000, g.get(5, 5));
		g.background(255, 0, 0);
		assertEquals(0xFFFF0000, g.get(5, 5));
	}

	@Test
	public void setCopyBlendFilter() {
		compare("setCopyBlendFilter", g -> {
			PImage img = testImage(RGB);
			img.filter(OPAQUE);
			g.set(5, 5, img);
			g.set(180, 140, img); // partly outside
			g.copy(5, 5, 40, 40, 60, 5, 40, 40);
			g.copy(5, 5, 40, 40, 110, 5, 60, 60);
			g.copy(img, 0, 0, 20, 20, 5, 60, 40, 40);
			g.blend(img, 0, 0, 40, 40, 60, 80, 40, 40, MULTIPLY);
			g.filter(INVERT);
		});
	}

	@Test
	public void offscreenGraphicsAsImage() {
		PGraphics main = prepare(new PGraphicsSkia(), 40, 40), other = prepare(new PGraphicsSkia(), 20, 20);
		main.background(255);
		other.noStroke();
		other.fill(255, 0, 0);
		other.rect(0, 0, 10, 20); // the right half stays transparent
		other.endDraw();
		main.image(other, 10, 10);
		assertEquals(0xFFFF0000, main.get(15, 20));
		assertEquals(0xFFFFFFFF, main.get(25, 20));
		// A Skia surface must also work as an image in other renderers
		PGraphics java2d = prepare(new PGraphicsJava2D(), 40, 40);
		other.loadPixels();
		java2d.image(other, 10, 10);
		assertEquals(0xFFFF0000, java2d.get(15, 20));
	}

	@Test
	public void maskOffscreen() {
		PGraphics g = prepare(new PGraphicsSkia(), 20, 20);
		g.background(255, 0, 0);
		int[] mask = new int[400];
		java.util.Arrays.fill(mask, 200, 400, 255);
		g.mask(mask);
		assertEquals(0, g.get(5, 5) >>> 24);
		assertEquals(0xFFFF0000, g.get(5, 15));
	}

	// TEXT AND SVG

	@Test
	public void text() {
		compare("text", 0.03, EDGES, g -> {
			g.fill(0);
			g.textSize(28);
			g.text("Default", 10, 35);
			g.textFont(sketchFont(g, "Georgia", 22));
			g.textAlign(CENTER, CENTER);
			g.text("Centred", 100, 70);
			g.textAlign(RIGHT, TOP);
			g.text("two\nlines", 190, 95);
		});
	}

	private static PFont sketchFont(PGraphics g, String name, float size) {
		if (PApplet.platform == LINUX) {
			// Java and Skia substitute different fonts for ones that aren't installed
			name = name.equals("Arial") ? "Liberation Sans" : name.equals("Georgia") ? "Liberation Serif" : "Liberation Mono";
		}
		return new PFont(new java.awt.Font(name, java.awt.Font.PLAIN, (int) size), true);
	}

	@Test
	public void textWidths() {
		PGraphics a = prepare(new PGraphicsJava2D(), W, H), b = prepare(new PGraphicsSkia(), W, H);
		for (String name : new String[] { "Arial", "Georgia", "Courier New" }) {
			for (int size : new int[] { 12, 40 }) {
				PFont font = sketchFont(a, name, size);
				a.textFont(font, size);
				b.textFont(font, size);
				for (String s : new String[] { "", "i", "Hello, World", "The quick brown fox" }) {
					float expected = a.textWidth(s);
					assertEquals(name + " " + size + " '" + s + "'", expected, b.textWidth(s), 1 + expected * 0.03);
				}
			}
		}
	}

	@Test
	public void missingCharactersUseAnotherFont() {
		PGraphics g = prepare(new PGraphicsSkia(), 60, 60);
		g.background(255);
		g.fill(0);
		g.textSize(40);
		assertTrue(g.textWidth("\u6f22") > 30); // not in the default font
	}

	@Test
	public void bitmapFonts() {
		// Without a native font, only the glyph images can be used
		PFont font = new PFont(new java.awt.Font("Arial", 0, 32), true, "Bitmap".toCharArray());
		font.setNative(null);
		compare("bitmapFonts", 0.01, EDGES, g -> {
			g.fill(0, 0, 200);
			g.textFont(font, 32);
			g.text("Bitmap", 20, 80);
		});
	}

	@Test
	public void svgWithGradients() throws Exception {
		XML svg = XML.parse("<svg xmlns='http://www.w3.org/2000/svg' width='200' height='160'><defs>"
				+ "<linearGradient id='a' gradientUnits='userSpaceOnUse' x1='10' y1='0' x2='90' y2='0'>"
				+ "<stop offset='0' style='stop-color:#ff0000'/><stop offset='1' style='stop-color:#0000ff'/></linearGradient>"
				+ "<radialGradient id='b' gradientUnits='userSpaceOnUse' cx='145' cy='50' r='40'>"
				+ "<stop offset='0' style='stop-color:#ffffff'/><stop offset='1' style='stop-color:#008800'/></radialGradient></defs>"
				+ "<rect x='10' y='10' width='80' height='80' fill='url(#a)'/><circle cx='145' cy='50' r='40' fill='url(#b)'/>"
				+ "<path d='M10 110 C 60 90 120 150 190 110 L 190 140 Z' fill='#ffcc00' stroke='#000000' stroke-width='3'/></svg>");
		compare("svgWithGradients", g -> {
			PShape shape = g instanceof PGraphicsSkia ? new PShapeSkia(svg) : new processing.awt.PShapeJava2D(svg);
			g.shape(shape, 0, 0);
			g.rect(100, 100, 10, 10); // must not inherit a gradient
		});
	}

	@Test
	public void createdShapes() {
		compare("createdShapes", g -> {
			PShape group = g.createShape(GROUP);
			PShape star = g.createShape();
			star.beginShape();
			star.fill(255, 220, 0);
			star.strokeWeight(2);
			for (int i = 0; i < 10; i++) {
				float r = i % 2 == 0 ? 45 : 20;
				star.vertex(60 + r * PApplet.cos(i * PI / 5), 60 + r * PApplet.sin(i * PI / 5));
			}
			star.endShape(CLOSE);
			group.addChild(star);
			group.addChild(g.createShape(ELLIPSE, 140, 60, 50, 50));
			g.shape(group);
			star.disableStyle();
			g.fill(0, 0, 255);
			g.shape(star, 60, 60, 60, 60);
		});
	}
}
