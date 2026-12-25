package com.github.micycle1.skia;

import static com.github.micycle1.skia.Skia.SKIA;
import static com.github.micycle1.skia.Skia.skia;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.IntConsumer;

import processing.core.PApplet;
import processing.core.PGraphics;
import processing.core.PImage;

/**
 * Draws many small things with a shadow or blur in a window, and compares them with the
 * same things drawn in main memory. Run it by hand, optionally with a pixel density, as
 * it needs a GPU: there, parts of one shadow could once show up in the next.
 */
public class EffectsCheck extends PApplet {

	private static final int ITEMS = 120, PER_FRAME = 60;

	/** How many more pixels may differ with an effect than without one, when some edges already do. */
	private static final int ALLOWED = 30;

	private static int density = 1;

	private final Map<String, IntConsumer> kinds = new LinkedHashMap<>();
	private PImage picture;
	/** What is being drawn to. */
	private PGraphics t;
	private float x, y, w, h;

	public static void main(String[] args) {
		if (args.length > 0) {
			density = Integer.parseInt(args[0]);
		}
		Thread watchdog = new Thread(() -> {
			try {
				Thread.sleep(60000);
			} catch (InterruptedException e) {
				return;
			}
			System.out.println("FAIL  timed out");
			Runtime.getRuntime().halt(2);
		});
		watchdog.setDaemon(true);
		watchdog.start();
		PApplet.main(EffectsCheck.class);
	}

	@Override
	public void settings() {
		size(700, 600, SKIA);
		pixelDensity(density);
	}

	@Override
	public void setup() {
		picture = createImage(20, 20, RGB);
		java.util.Arrays.fill(picture.pixels, 0xFFFF8800);
		picture.updatePixels();

		kinds.put("fill and stroke", this::simpleShape);
		kinds.put("fill", i -> {
			t.noStroke();
			simpleShape(i);
		});
		kinds.put("stroke", i -> {
			t.noFill();
			simpleShape(i);
		});
		kinds.put("translucent", i -> {
			t.fill(0, 90, 200, 120);
			t.stroke(200, 0, 0, 120);
			simpleShape(i);
		});
		kinds.put("multiplied", i -> {
			t.blendMode(MULTIPLY);
			simpleShape(i);
			t.blendMode(BLEND);
		});
		kinds.put("layer", i -> {
			skia(t).beginLayer();
			simpleShape(i);
			skia(t).endLayer();
		});
		kinds.put("path", i -> t.triangle(x, y, x + w, y + h / 3, x + w / 4, y + h));
		kinds.put("triangle strip", i -> {
			t.noStroke();
			t.beginShape(TRIANGLE_STRIP);
			t.vertex(x, y);
			t.vertex(x, y + h);
			t.vertex(x + w, y);
			t.vertex(x + w, y + h);
			t.endShape();
		});
		kinds.put("line", i -> t.line(x, y, x + w, i % 2 == 0 ? y : y + h));
		kinds.put("point", i -> {
			t.strokeWeight(3 + i % 20);
			t.point(x + 20, y + 20);
		});
		kinds.put("text", i -> {
			t.textSize(8 + i % 30);
			t.text("Ag" + i, x, y + 30);
		});
		kinds.put("image", i -> t.image(picture, x, y, w, h));
	}

	private void simpleShape(int i) {
		if (i % 3 == 0) {
			t.rect(x, y, w, h);
		} else if (i % 3 == 1) {
			t.ellipse(x + w / 2, y + h / 2, w, h);
		} else {
			t.arc(x + w / 2, y + h / 2, w, h, 0.3f, 4, CHORD);
		}
	}

	@Override
	public void draw() {
		PGraphicsSkia memory = new PGraphicsSkia();
		memory.setParent(new PApplet()); // without a window, so it can't use the GPU
		memory.setPrimary(false);
		memory.pixelDensity = density;
		memory.setSize(width, height);
		memory.beginDraw();
		boolean ok = true;
		Map<String, Integer> usual = new HashMap<>();
		for (String effect : new String[] { "none", "shadow", "blur" }) {
			for (boolean rotated : new boolean[] { false, true }) {
				for (Map.Entry<String, IntConsumer> kind : kinds.entrySet()) {
					int wrong = 0;
					for (int first = 0; first < ITEMS; first += PER_FRAME) {
						int[] actual = render(g, kind.getValue(), first, effect, rotated);
						int[] expected = render(memory, kind.getValue(), first, effect, rotated);
						wrong += countDifferences(actual, expected);
					}
					int found = wrong;
					String name = kind.getKey() + (rotated ? ", rotated" : "");
					int allowed = usual.computeIfAbsent(name, n -> found) + ALLOWED;
					ok &= wrong <= allowed;
					System.out.printf("%s  %s, %s: %d pixels differ%n", wrong <= allowed ? "ok  " : "FAIL", effect, name, wrong);
				}
			}
		}
		Runtime.getRuntime().halt(ok ? 0 : 1);
	}

	private int[] render(PGraphics target, IntConsumer kind, int first, String effect, boolean rotated) {
		t = target;
		t.background(255);
		for (int i = first; i < first + PER_FRAME; i++) {
			x = i % 10 * 68 + 12;
			y = i / 10 % 6 * 95 + 20;
			w = 12 + i * 31 % 40;
			h = 10 + i * 17 % 50;
			t.push();
			if (rotated) {
				t.translate(60, -20);
				t.rotate(0.15f);
			}
			t.stroke(200, 0, 0);
			t.strokeWeight(1 + i % 8);
			t.fill(0, 90, 200);
			if (effect.equals("shadow")) {
				skia(t).dropShadow(4, 4, 6, 0xFF000000);
			} else if (effect.equals("blur")) {
				skia(t).blur(4);
			}
			kind.accept(i);
			t.pop();
		}
		t.loadPixels();
		return t.pixels.clone();
	}

	/** Counts pixels unlike any near them in the other image, as edges aren't quite the same. */
	private int countDifferences(int[] a, int[] b) {
		int count = 0;
		for (int y = 1; y < pixelHeight - 1; y++) {
			for (int x = 1; x < pixelWidth - 1; x++) {
				int i = y * pixelWidth + x;
				if (a[i] != b[i] && (!hasMatch(a[i], b, i) || !hasMatch(b[i], a, i))) {
					count++;
				}
			}
		}
		return count;
	}

	private boolean hasMatch(int color, int[] pixels, int i) {
		for (int dy = -1; dy <= 1; dy++) {
			for (int dx = -1; dx <= 1; dx++) {
				if (difference(color, pixels[i + dy * pixelWidth + dx]) <= 50) {
					return true;
				}
			}
		}
		return false;
	}

	private static int difference(int a, int b) {
		int most = 0;
		for (int shift = 0; shift < 24; shift += 8) {
			most = Math.max(most, Math.abs((a >> shift & 0xFF) - (b >> shift & 0xFF)));
		}
		return most;
	}
}
