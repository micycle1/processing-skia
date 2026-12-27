package com.github.micycle1.skia;

import java.util.Random;

import org.lwjgl.opengl.GL11C;

import io.github.humbleui.skija.Canvas;
import io.github.humbleui.skija.Paint;
import io.github.humbleui.skija.PaintMode;
import io.github.humbleui.skija.PaintStrokeCap;
import io.github.humbleui.skija.Surface;
import processing.core.PApplet;
import processing.core.PConstants;
import processing.core.PImage;
import processing.core.PSurface;

/**
 * Measures frame times for several scenes, uncapped and without vsync. Run by hand
 * with a renderer (java2d, p2d, fx2d, skia, direct, staged), a width and a height.
 * "staged" waits for the GPU after each stage to time them separately, which makes
 * its total slower than a normal run.
 */
public class Benchmark extends PApplet {

	/** Draws straight to the window, without a copy. Frames don't persist. */
	public static class Direct extends PGraphicsSkia {
		@Override
		public PSurface createSurface() {
			return surface = new PSurfaceGLFW(this) {
				@Override
				GpuTarget createGpu() {
					return new GpuTarget() {
						private int w, h;

						@Override
						protected Surface acquire(int width, int height) {
							if (target == null || w != width || h != height) {
								wrapFramebuffer(0, w = width, h = height, 0);
							}
							return target;
						}

						@Override
						protected void present(Border border, int offscreen) {
						}
					};
				}
			};
		}
	}

	/** Times each stage of a frame. */
	public static class Staged extends PGraphicsSkia {
		static final Samples submit = new Samples(), gpu = new Samples(), copy = new Samples();

		@Override
		public PSurface createSurface() {
			return surface = new PSurfaceGLFW(this) {
				@Override
				GpuTarget createGpu() {
					return new GpuTarget() {
						@Override
						protected void flush() {
							long t0 = System.nanoTime();
							super.flush();
							long t1 = System.nanoTime();
							GL11C.glFinish();
							submit.add(t1 - t0);
							gpu.add(System.nanoTime() - t1);
						}

						@Override
						protected void present(Border border, int offscreen) {
							long t0 = System.nanoTime();
							super.present(border, offscreen);
							GL11C.glFinish();
							copy.add(System.nanoTime() - t0);
						}
					};
				}
			};
		}
	}

	static final String[] ALL_SCENES = { "empty", "circles", "paths", "text", "images", "rawcirc", "batchcirc" };
	static String[] SCENES;
	static final double WARMUP = 0.8, MEASURE = 1.0;
	static String name, renderer;
	static int w, h;

	int scene, frames;
	long sceneStart = 0, measureStart = 0, lastFrame;
	final Samples interval = new Samples(), calls = new Samples();
	float[] xs = new float[10000], ys = new float[10000];
	PImage img;
	float[] points = new float[20000];
	Paint raw;

	public static void main(String[] args) {
		name = args[0];
		w = Integer.parseInt(args[1]);
		h = Integer.parseInt(args[2]);
		SCENES = args.length > 3 ? args[3].split(",") : java.util.Arrays.copyOf(ALL_SCENES, 5);
		switch (name) {
			case "java2d" : renderer = PConstants.JAVA2D; break;
			case "p2d" : renderer = PConstants.P2D; break;
			case "fx2d" : renderer = PConstants.FX2D; break;
			case "skia" : renderer = Skia.SKIA; break;
			case "direct" : renderer = Direct.class.getName(); break;
			default : renderer = Staged.class.getName();
		}
		Thread watchdog = new Thread(() -> {
			delay0(40000);
			System.out.println(name + " timed out");
			Runtime.getRuntime().halt(2);
		});
		watchdog.setDaemon(true);
		watchdog.start();
		PApplet.main(Benchmark.class);
	}

	private static void delay0(int ms) {
		try {
			Thread.sleep(ms);
		} catch (InterruptedException ignored) {
		}
	}

	@Override
	public void settings() {
		size(w, h, renderer);
		pixelDensity(1);
	}

	@Override
	public void setup() {
		frameRate(1000);
		Random r = new Random(1);
		for (int i = 0; i < xs.length; i++) {
			xs[i] = r.nextFloat() * width;
			ys[i] = r.nextFloat() * height;
		}
		img = createImage(64, 64, ARGB);
		for (int i = 0; i < img.pixels.length; i++) {
			img.pixels[i] = 0x80000000 | r.nextInt(0xFFFFFF);
		}
		img.updatePixels();
		textFont(createFont("Arial", 14));
	}

	@Override
	public void draw() {
		long now = System.nanoTime();
		if (sceneStart == 0) {
			sceneStart = now;
		}
		if (measureStart == 0 && now - sceneStart > WARMUP * 1e9) {
			measureStart = now;
			frames = 0;
			lastFrame = now;
			for (Samples s : new Samples[] { interval, calls, Staged.submit, Staged.gpu, Staged.copy }) {
				s.n = 0;
			}
		} else if (measureStart != 0) {
			frames++;
			interval.add(now - lastFrame);
			lastFrame = now;
			if (now - measureStart > MEASURE * 1e9 && frames >= 5) {
				report();
				if (++scene == SCENES.length) {
					Runtime.getRuntime().halt(0);
				}
				sceneStart = now;
				measureStart = 0;
			}
		}
		drawScene();
		calls.add(System.nanoTime() - now);
	}


	/** Frame times. Percentiles are steadier than averages on a busy machine. */
	static class Samples {
		final long[] values = new long[100000];
		int n;

		void add(long nanos) {
			values[n++ % values.length] = nanos;
		}

		double percentile(double p) {
			long[] sorted = java.util.Arrays.copyOf(values, Math.min(n, values.length));
			java.util.Arrays.sort(sorted);
			return sorted.length == 0 ? 0 : sorted[(int) (p * (sorted.length - 1))] / 1e6;
		}
	}

	private void report() {
		String stages = "";
		if (name.equals("staged")) {
			stages = String.format("  calls %.2f  submit %.2f  gpu %.2f  copy %.2f", calls.percentile(.5),
					Staged.submit.percentile(.5), Staged.gpu.percentile(.5), Staged.copy.percentile(.5));
		}
		System.out.printf("%-7s %4dx%-4d %-9s median %8.2f ms   best 10%% %8.2f ms%s%n", name, width, height, SCENES[scene],
				interval.percentile(.5), interval.percentile(.1), stages);
	}

	private void drawScene() {
		background(255);
		float shift = frameCount % 50 * 0.2f;
		switch (java.util.Arrays.asList(ALL_SCENES).indexOf(SCENES[scene])) {
			case 1 :
				noStroke();
				fill(0);
				for (int i = 0; i < 10000; i++) {
					ellipse(xs[i] + shift, ys[i], 8, 8);
				}
				break;
			case 2 :
				stroke(0);
				strokeWeight(2);
				for (int i = 0; i < 300; i++) {
					fill(i % 255, 120, 200, 120);
					beginShape();
					vertex(xs[i] + shift, ys[i]);
					for (int j = 1; j < 8; j++) {
						bezierVertex(xs[i] + 40 * j, ys[i] - 60, xs[i] - 50, ys[i] + 30 * j, xs[i] + 200 * cos(j), ys[i] + 200 * sin(j));
					}
					endShape(CLOSE);
				}
				break;
			case 3 :
				fill(0);
				for (int i = 0; i < 1000; i++) {
					text("The quick brown fox", xs[i] + shift, ys[i]);
				}
				break;
			case 5 : { // Skija's own cost, without PGraphics on top
				Canvas c = (Canvas) g.getNative();
				raw = new Paint().setColor(0xFF000000);
				for (int i = 0; i < 10000; i++) {
					c.drawCircle(xs[i] + shift, ys[i], 4, raw);
				}
				break;
			}
			case 6 : { // all circles in one call, as round points
				Canvas c = (Canvas) g.getNative();
				raw = new Paint().setColor(0xFF000000).setMode(PaintMode.STROKE).setStrokeWidth(8).setStrokeCap(PaintStrokeCap.ROUND);
				for (int i = 0; i < 10000; i++) {
					points[2 * i] = xs[i] + shift;
					points[2 * i + 1] = ys[i];
				}
				c.drawPoints(points, raw);
				break;
			}
			case 4 :
				for (int i = 0; i < 2000; i++) {
					image(img, xs[i] + shift, ys[i]);
				}
				break;
			default :
				break;
		}
	}
}
