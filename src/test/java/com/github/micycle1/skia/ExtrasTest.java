package com.github.micycle1.skia;

import static com.github.micycle1.skia.Skia.linearGradient;
import static com.github.micycle1.skia.Skia.radialGradient;
import static com.github.micycle1.skia.Skia.skia;
import static com.github.micycle1.skia.Skia.sweepGradient;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static processing.core.PConstants.*;

import org.junit.Before;
import org.junit.Test;

import processing.awt.PGraphicsJava2D;
import processing.core.PApplet;
import processing.core.PImage;
import processing.core.PShape;

/** Checks what the renderer can do beyond Processing's own functions, drawing in main memory. */
public class ExtrasTest {

	private static final int WHITE = 0xFFFFFFFF, BLACK = 0xFF000000, RED = 0xFFFF0000, GREEN = 0xFF00FF00, BLUE = 0xFF0000FF;

	private PGraphicsSkia g;

	@Before
	public void prepare() {
		g = new PGraphicsSkia();
		g.setParent(new PApplet());
		g.setPrimary(false);
		g.setSize(100, 100);
		g.beginDraw();
		g.background(255);
		g.noStroke();
	}

	private void assertColor(int expected, int x, int y) {
		assertColor(expected, x, y, 6);
	}

	private void assertColor(int expected, int x, int y, int tolerance) {
		int actual = g.get(x, y);
		for (int shift = 0; shift < 32; shift += 8) {
			if (Math.abs((expected >>> shift & 0xFF) - (actual >>> shift & 0xFF)) > tolerance) {
				assertEquals("at " + x + "," + y, PApplet.hex(expected), PApplet.hex(actual));
			}
		}
	}

	// GRADIENTS

	@Test
	public void gradients() {
		g.fill(linearGradient(0, 0, 100, 0, RED, GREEN, BLUE));
		g.rect(0, 0, 100, 100);
		assertColor(RED, 0, 50);
		assertColor(GREEN, 50, 50);
		assertColor(BLUE, 99, 50);

		g.fill(radialGradient(50, 50, 40, WHITE, BLACK));
		g.rect(0, 0, 100, 100);
		assertColor(WHITE, 50, 50, 8);
		assertColor(0xFF808080, 70, 50, 8);
		assertColor(BLACK, 95, 50);

		g.fill(sweepGradient(50, 50, BLACK, WHITE));
		g.rect(0, 0, 100, 100);
		assertColor(0xFF404040, 50, 90, 8); // a quarter turn clockwise
		assertColor(0xFFC0C0C0, 50, 10, 8);
	}

	@Test
	public void degenerateGradients() {
		g.fill(linearGradient(0, 0, 0, 0, RED, BLUE));
		g.rect(0, 0, 10, 10);
		g.fill(radialGradient(50, 50, 0, RED, BLUE));
		g.rect(0, 0, 10, 10);
		assertColor(BLUE, 5, 5);
		g.fill(linearGradient(0, 0, 9, 0, GREEN));
		g.rect(0, 0, 10, 10);
		assertColor(GREEN, 5, 5);
		assertThrows(IllegalArgumentException.class, () -> linearGradient(0, 0, 1, 1));
	}

	@Test
	public void gradientsAreAStyle() {
		g.noFill();
		g.fill(linearGradient(0, 0, 100, 0, RED, RED)); // turns filling back on
		g.stroke(linearGradient(0, 0, 100, 0, GREEN, GREEN));
		g.strokeWeight(6);
		g.pushStyle();
		g.fill(BLUE);
		g.stroke(BLACK);
		g.rect(10, 10, 30, 30);
		g.popStyle();
		g.rect(60, 10, 30, 30);
		assertColor(BLUE, 25, 25);
		assertColor(BLACK, 10, 25);
		assertColor(RED, 75, 25);
		assertColor(GREEN, 60, 25);
		g.fill(BLUE);
		g.rect(60, 60, 30, 30);
		assertColor(BLUE, 75, 75);
	}

	// DASHES

	@Test
	public void dashes() {
		g.stroke(0);
		g.strokeCap(SQUARE);
		g.strokeWeight(5);
		g.strokeDash(20, 10);
		g.line(0, 10, 100, 10);
		assertColor(BLACK, 10, 10);
		assertColor(WHITE, 25, 10);
		assertColor(BLACK, 40, 10);

		g.strokeDashOffset(20);
		g.line(0, 30, 100, 30);
		assertColor(WHITE, 5, 30);
		assertColor(BLACK, 20, 30);
		g.strokeWeight(10);
		g.point(50, 80); // starts in a gap
		g.strokeCap(ROUND);
		g.point(80, 80);
		assertColor(BLACK, 80, 80);

		g.pushStyle();
		g.noStrokeDash();
		g.strokeCap(SQUARE);
		g.line(0, 50, 100, 50);
		g.popStyle();
		assertColor(BLACK, 5, 50);
		g.strokeCap(SQUARE);
		g.line(0, 65, 100, 65);
		assertColor(WHITE, 5, 65);
	}

	@Test
	public void oddAndInvalidDashes() {
		g.stroke(0);
		g.strokeCap(SQUARE);
		g.strokeWeight(5);
		g.strokeDash(10);
		g.line(0, 10, 100, 10);
		assertColor(BLACK, 5, 10);
		assertColor(WHITE, 15, 10);
		g.strokeDash(0, 0); // solid
		g.line(0, 30, 100, 30);
		assertColor(BLACK, 15, 30);
		assertThrows(IllegalArgumentException.class, () -> g.strokeDash(5, -1));
	}

	// EFFECTS

	@Test
	public void blurSoftensEdges() {
		g.fill(0);
		g.blur(10);
		g.rect(30, 30, 40, 40);
		assertColor(BLACK, 50, 50);
		assertColor(0xFF808080, 30, 50, 20);
		assertColor(WHITE, 10, 50);
		g.noEffect();
		g.rect(0, 0, 10, 10);
		assertColor(WHITE, 11, 5);
	}

	@Test
	public void shadowIsBehindFillAndStroke() {
		g.fill(RED);
		g.stroke(GREEN);
		g.strokeWeight(6);
		g.dropShadow(12, 12, 0, BLUE);
		g.rect(20, 20, 40, 40);
		assertColor(RED, 32, 40); // where the stroke's own shadow would be
		assertColor(GREEN, 60, 40);
		assertColor(BLUE, 70, 50);
		assertColor(WHITE, 80, 50);
	}

	@Test
	public void effectsApplyToTextAndImages() {
		PGraphicsSkia image = new PGraphicsSkia();
		image.setParent(new PApplet());
		image.setPrimary(false);
		image.setSize(20, 20);
		image.beginDraw();
		image.background(RED);
		image.endDraw();
		g.dropShadow(0, 30, 0, BLUE);
		g.image(image, 10, 10);
		assertColor(RED, 20, 20);
		assertColor(BLUE, 20, 50);
		g.fill(0);
		g.textSize(30);
		g.text("\u25A0", 50, 40); // a black square
		int blue = 0;
		for (int i = 0; i < 100 * 100; i++) {
			blue += i % 100 > 45 && g.get(i % 100, i / 100) == BLUE ? 1 : 0;
		}
		assertTrue("blue pixels: " + blue, blue > 50);
	}

	// CLIPPING

	@Test
	public void clipToShape() {
		PShape circle = g.createShape(ELLIPSE, 0, 0, 40, 40);
		g.translate(50, 50);
		g.clip(circle, 0, 0);
		g.fill(RED);
		g.rect(-50, -50, 100, 100);
		assertColor(RED, 50, 50);
		assertColor(RED, 67, 50);
		assertColor(WHITE, 67, 67); // inside the bounds but not the circle
		g.noClip();
		g.rect(30, 30, 10, 10); // the transformation must survive
		assertColor(RED, 85, 85);
	}

	@Test
	public void clipToGroupWithOwnTransformation() {
		PShape group = g.createShape(GROUP);
		PShape a = g.createShape(RECT, 0, 0, 20, 20), b = g.createShape(RECT, 0, 0, 20, 20);
		b.translate(50, 0);
		a.setFill(false); // makes no difference
		group.addChild(a);
		group.addChild(b);
		g.clip(group, 10, 10);
		assertColor(WHITE, 20, 20); // the shape itself isn't drawn
		g.fill(BLUE);
		g.rect(0, 0, 100, 100);
		assertColor(BLUE, 20, 20);
		assertColor(BLUE, 70, 20);
		assertColor(WHITE, 45, 20);
	}

	@Test
	public void clipKeepsHolesAndEmptyClipsAll() {
		PShape ring = g.createShape();
		ring.beginShape();
		ring.vertex(10, 10);
		ring.vertex(90, 10);
		ring.vertex(90, 90);
		ring.vertex(10, 90);
		ring.beginContour();
		ring.vertex(30, 30);
		ring.vertex(30, 70);
		ring.vertex(70, 70);
		ring.vertex(70, 30);
		ring.endContour();
		ring.endShape(CLOSE);
		g.clip(ring);
		g.fill(RED);
		g.rect(0, 0, 100, 100);
		assertColor(RED, 20, 50);
		assertColor(WHITE, 50, 50);
		g.clip(g.createShape(GROUP));
		g.fill(BLUE);
		g.rect(0, 0, 100, 100);
		assertColor(RED, 20, 50);
	}

	@Test
	public void clipToArcs() {
		g.fill(RED);
		g.clip(g.createShape(ARC, 50, 50, 80, 80, 0, HALF_PI)); // a pie, lower right
		g.rect(0, 0, 100, 100);
		assertColor(RED, 60, 60);
		assertColor(WHITE, 40, 40);
		assertColor(WHITE, 85, 85);
	}

	// LAYERS

	@Test
	public void layerIsBlendedAsOne() {
		g.beginLayer(127.5f);
		g.fill(0);
		g.rect(10, 10, 50, 50);
		g.rect(30, 30, 50, 50);
		g.endLayer();
		assertColor(0xFF808080, 20, 20);
		assertColor(0xFF808080, 45, 45); // the overlap is no darker
		g.rect(80, 0, 10, 10);
		assertColor(BLACK, 85, 5);
	}

	@Test
	public void layerUsesBlendModeAndEffect() {
		g.background(255, 255, 0);
		g.blendMode(MULTIPLY);
		g.dropShadow(20, 0, 0, BLUE);
		g.beginLayer();
		g.fill(0, 255, 255);
		g.rect(10, 10, 20, 20);
		g.rect(10, 30, 20, 20);
		g.endLayer();
		assertColor(GREEN, 20, 20);
		assertColor(BLACK, 40, 40); // blue times yellow
		g.rect(10, 70, 20, 20); // both are back in use
		assertColor(GREEN, 20, 80);
		assertColor(BLACK, 40, 80);
	}

	@Test
	public void layersNestAndKeepClipAndTransformation() {
		g.clip(0, 0, 50, 100);
		g.beginLayer();
		g.translate(10, 0);
		g.beginLayer(127.5f);
		g.clip(0, 0, 10, 10);
		g.noClip(); // only removes clips made in this layer
		g.fill(0);
		g.rect(0, 0, 90, 20);
		g.endLayer();
		g.rect(0, 50, 90, 20);
		g.endLayer();
		g.rect(0, 80, 90, 10);
		assertColor(WHITE, 5, 10);
		assertColor(0xFF808080, 20, 10);
		assertColor(BLACK, 20, 60);
		assertColor(BLACK, 20, 85);
		for (int y : new int[] { 10, 60, 85 }) {
			assertColor(WHITE, 60, y);
		}
		g.noClip();
		g.rect(80, 0, 10, 10);
		assertColor(BLACK, 95, 5);
	}

	@Test
	public void unfinishedLayerIsDrawn() {
		g.beginLayer();
		g.fill(RED);
		g.rect(0, 0, 50, 50);
		g.endDraw();
		assertColor(RED, 20, 20);
		g.endLayer(); // only a warning
	}

	@Test
	public void unusedExtrasChangeNothing() {
		int[] before = scene();
		g.blur(5);
		g.strokeDash(5);
		g.beginLayer();
		g.endLayer();
		g.noEffect();
		g.noStrokeDash();
		assertArrayEquals(before, scene());
	}

	private int[] scene() {
		g.background(255);
		g.fill(RED);
		g.stroke(0);
		g.ellipse(50, 50, 60, 40);
		g.arc(50, 50, 30, 30, 0, 2);
		g.loadPixels();
		return g.pixels.clone();
	}

	// DIFFERENCES FROM THE DEFAULT RENDERER

	@Test
	public void adjoiningPiecesHaveNoSeams() {
		g.fill(0);
		g.beginShape(TRIANGLE_STRIP);
		for (float x = 10.37f; x < 90; x += 5) {
			g.vertex(x, 10);
			g.vertex(x, 90);
		}
		g.endShape();
		for (int x = 12; x < 84; x++) {
			assertColor(BLACK, x, 50);
		}
	}

	@Test
	public void overlappingPiecesDoNotCancelOut() {
		g.fill(0);
		g.beginShape(TRIANGLES);
		g.vertex(10, 10);
		g.vertex(90, 10);
		g.vertex(10, 90);
		g.vertex(10, 10);
		g.vertex(10, 90);
		g.vertex(90, 10);
		g.endShape();
		assertColor(BLACK, 30, 30);
	}

	@Test
	public void piecesKeepTheirOwnFill() {
		g.beginShape(QUADS);
		int[] colors = { RED, GREEN, BLUE };
		for (int i = 0; i < 3; i++) {
			g.fill(colors[i]);
			g.vertex(i * 30, 0);
			g.vertex(i * 30 + 30, 0);
			g.vertex(i * 30 + 30, 30);
			g.vertex(i * 30, 30);
		}
		g.endShape();
		for (int i = 0; i < 3; i++) {
			assertColor(colors[i], i * 30 + 15, 15);
		}
	}

	@Test
	public void pointsWithoutRoundCapsAreUprightSquares() {
		g.stroke(0);
		g.strokeWeight(20);
		for (int cap : new int[] { SQUARE, PROJECT }) {
			g.background(255);
			g.strokeCap(cap);
			g.point(50, 50);
			assertColor(BLACK, 42, 42);
			assertColor(BLACK, 58, 58);
			assertColor(WHITE, 50, 37);
		}
	}

	@Test
	public void shrunkImagesAreAveraged() {
		PImage checks = new PImage(800, 800, RGB);
		for (int i = 0; i < checks.pixels.length; i++) {
			checks.pixels[i] = (i % 800 / 3 + i / 800 / 3) % 2 == 0 ? BLACK : WHITE;
		}
		g.image(checks, 0, 0, 100, 100);
		for (int i = 10; i < 90; i++) {
			assertColor(0xFF808080, i, 50, 40);
		}
	}

	@Test
	public void otherRenderersAreRefused() {
		assertThrows(IllegalArgumentException.class, () -> skia(new PGraphicsJava2D()));
	}
}
