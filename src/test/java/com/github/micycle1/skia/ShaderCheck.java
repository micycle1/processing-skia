package com.github.micycle1.skia;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.imageio.ImageIO;

import processing.core.PApplet;
import processing.core.PGraphics;
import processing.core.PImage;
import processing.opengl.PShader;

/**
 * Draws with GLSL shaders in P2D and SKIA windows and compares the results. Run it by
 * hand, once for each renderer and then to compare:
 *
 * <pre>
 * ShaderCheck folder P2D 1 [examples]
 * ShaderCheck folder SKIA 1 [examples]
 * ShaderCheck folder compare
 * </pre>
 *
 * The number is the pixel density. The optional last argument is the folder of
 * Processing's own shader examples, Topics/Shaders, to draw those as well.
 * <p>
 * At densities above 1, P2D gives shaders the resolution in the wrong units, so
 * scenes that use it are left out.
 */
public class ShaderCheck extends PApplet {

	private static final int FRAMES = 8;

	private static File folder;
	private static String renderer, examples;
	private static int density;

	private final Map<String, Runnable> scenes = new LinkedHashMap<>();
	private final Map<String, PShader> shaders = new LinkedHashMap<>();
	private PImage picture, translucent;
	private PGraphics a, b, c;

	public static void main(String[] args) {
		folder = new File(args[0]);
		if (args[1].equals("compare")) {
			compare();
			return;
		}
		renderer = args[1];
		density = Integer.parseInt(args[2]);
		examples = args.length > 3 ? args[3] : null;
		Thread watchdog = new Thread(() -> {
			try {
				Thread.sleep(40000);
			} catch (InterruptedException e) {
				return;
			}
			System.out.println("FAIL  timed out");
			Runtime.getRuntime().halt(2);
		});
		watchdog.setDaemon(true);
		watchdog.start();
		PApplet.main(ShaderCheck.class);
	}

	@Override
	public void settings() {
		size(400, 300, renderer.equals("SKIA") ? Skia.SKIA : P2D);
		pixelDensity(density);
	}

	@Override
	public void setup() {
		picture = createImage(100, 80, RGB);
		translucent = createImage(100, 80, ARGB);
		for (int i = 0; i < picture.pixels.length; i++) {
			int x = i % 100, y = i / 100;
			picture.pixels[i] = color(x * 2.5f, y * 3, x < 50 ? 200 : 40);
			translucent.pixels[i] = color(255 - x * 2, 120, y * 3, 55 + x * 2);
		}
		picture.updatePixels();
		translucent.updatePixels();
		a = createGraphics(width, height, renderer.equals("SKIA") ? Skia.SKIA : P2D);
		b = createGraphics(width, height, renderer.equals("SKIA") ? Skia.SKIA : P2D);
		c = createGraphics(width, height, renderer.equals("SKIA") ? Skia.SKIA : P2D);
		addScenes();
		if (examples != null) {
			addExamples();
		}
		if (density > 1) {
			scenes.keySet().removeAll(
					Arrays.asList("color", "transformed", "previousFrame", "Monjori", "Nebula", "Landscape", "Deform", "Conway"));
		}
	}

	@Override
	public void draw() {
		int frame = frameCount - 1, scene = frame / FRAMES;
		if (scene == scenes.size()) {
			System.out.println("ok    " + renderer + " drew " + scene + " scenes");
			exit();
			return;
		}
		resetShader();
		background(200);
		noStroke();
		fill(255);
		textureWrap(CLAMP);
		String name = (String) scenes.keySet().toArray()[scene];
		scenes.get(name).run();
		if (frame % FRAMES == FRAMES - 1) {
			save(new File(folder, name + "-" + renderer + ".png").getAbsolutePath());
		}
	}

	/** A shader made from source, written to a file since that is what loadShader() takes. */
	private PShader make(String name, String... source) {
		return shaders.computeIfAbsent(name, n -> {
			File file = new File(folder, n + ".glsl");
			saveStrings(file, source);
			return loadShader(file.getAbsolutePath());
		});
	}

	private void blocks(PGraphics g) {
		for (int i = 0; i < 8; i++) {
			g.fill(i * 30, 100, 255 - i * 30);
			g.rect(i * 50, i * 20, 50, 100);
		}
	}

	private void addScenes() {
		String[] color = { "#define PROCESSING_COLOR_SHADER", "uniform vec2 resolution;", "uniform float phase;",
				"varying vec4 vertColor;",
				"void main() { vec2 p = gl_FragCoord.xy / resolution;",
				" gl_FragColor = vec4(p, 0.5 + 0.5 * sin(p.x * 9.0 + phase), 1.0) * vertColor; }" };
		String[] texture = { "#define PROCESSING_TEXTURE_SHADER", "uniform sampler2D texture;", "uniform vec2 texOffset;",
				"varying vec4 vertColor;", "varying vec4 vertTexCoord;",
				"void main() { gl_FragColor = texture2D(texture, vertTexCoord.st + 3.0 * texOffset).gbra * vertColor; }" };

		scenes.put("color", () -> {
			PShader s = make("color", color);
			s.set("phase", 1f);
			shader(s);
			rect(20, 20, 200, 100); // the first gives a partial result, the others share a complete one
			rect(240, 20, 100, 200);
			rect(20, 200, 100, 50);
			fill(255, 100, 0, 128);
			rect(140, 140, 80, 140);
			flush(); // or P2D would also use the new value for the shapes above
			s.set("phase", 3f);
			rect(240, 240, 140, 40);
		});
		scenes.put("transformed", () -> {
			shader(make("color", color));
			translate(200, 150);
			rotate(0.4f);
			scale(1.5f, 0.8f);
			rect(-80, -80, 160, 160);
		});
		scenes.put("images", () -> {
			shader(make("texture", texture));
			image(picture, 10, 10);
			image(picture, 120, 10, 200, 160);
			tint(255, 200, 100, 150);
			image(translucent, 10, 120, 100, 80);
			noTint();
			image(translucent, 120, 190, 100, 80);
			translate(300, 230);
			rotate(0.3f);
			image(picture, -40, -30, 80, 60);
		});
		scenes.put("offscreenImage", () -> {
			a.beginDraw();
			a.background(255);
			a.noStroke();
			blocks(a);
			a.endDraw();
			shader(make("texture", texture));
			image(a, 20, 30, 300, 200);
		});
		scenes.put("samplers", () -> {
			// Images are upside down to shaders compared with offscreen graphics
			a.beginDraw();
			a.background(0);
			a.noStroke();
			a.fill(255);
			a.rect(0, 0, 400, 100);
			a.endDraw();
			PShader s = make("samplers", "#define PROCESSING_TEXTURE_SHADER", "uniform sampler2D texture;", "uniform sampler2D other;",
					"uniform sampler2D mask;", "varying vec4 vertTexCoord;",
					"void main() { vec2 p = vertTexCoord.st;",
					" gl_FragColor = vec4(mix(texture2D(texture, p).rgb, texture2D(other, p).rgb, texture2D(mask, p).r), 1.0); }");
			s.set("other", translucent);
			s.set("mask", a);
			shader(s);
			image(picture, 0, 0, 400, 300);
		});
		scenes.put("changedImage", () -> {
			picture.loadPixels();
			int old = picture.pixels[0];
			for (int i = 0; i < 1000; i++) {
				picture.pixels[i] = color(frameCount % FRAMES * 30, 0, 0);
			}
			picture.updatePixels();
			shader(make("texture", texture));
			image(picture, 0, 0, 400, 300);
			resetShader();
			fill(old);
		});
		scenes.put("filters", () -> {
			blocks(g);
			PShader s = make("filter", "uniform sampler2D texture;", "uniform vec2 texOffset;", "uniform int size;",
					"varying vec4 vertTexCoord;", "void main() { vec4 sum = vec4(0.0);",
					" for (int i = -size; i <= size; i++) sum += texture2D(texture, vertTexCoord.st + float(i) * texOffset);",
					" gl_FragColor = sum / float(2 * size + 1); }");
			s.set("size", 6);
			translate(50, 50); // makes no difference to a filter
			filter(s);
			fill(0);
			rect(0, 0, 20, 20); // but still applies here
		});
		scenes.put("transparentFilter", () -> {
			blocks(g);
			filter(make("transparent", "uniform sampler2D texture;", "varying vec4 vertTexCoord;",
					"void main() { gl_FragColor = vec4(1.0 - texture2D(texture, vertTexCoord.st).rgb, 0.4); }"));
		});
		scenes.put("previousFrame", () -> {
			// Moves what was there a frame ago to the right
			PShader s = make("previous", "#define PROCESSING_COLOR_SHADER", "uniform sampler2D ppixels;", "uniform vec2 resolution;",
					"void main() { gl_FragColor = vec4(texture2D(ppixels, (gl_FragCoord.xy - vec2(20.0, 0.0)) / resolution).rgb, 1.0); }");
			b.beginDraw();
			b.noStroke();
			b.background(0);
			b.shader(s);
			b.rect(0, 0, 400, 300);
			b.resetShader();
			b.fill(255, frameCount % FRAMES * 30, 0);
			b.rect(0, 100, 20, 100);
			b.endDraw();
			image(b, 0, 0);
		});
		scenes.put("wrongType", () -> {
			shader(make("texture", texture));
			fill(0, 100, 0);
			rect(20, 20, 100, 100); // drawn without the shader
			shader(make("color", color));
			image(picture, 150, 20);
		});
	}

	private PShader example(String path) {
		return shaders.computeIfAbsent(path, p -> loadShader(examples + "/" + p));
	}

	private void addExamples() {
		PImage leaves = loadImage(examples + "/EdgeDetect/data/leaves.jpg");
		for (String path : new String[] { "Monjori/data/monjori.glsl", "Nebula/data/nebula.glsl", "Landscape/data/landscape.glsl" }) {
			scenes.put(path.substring(0, path.indexOf('/')), () -> {
				PShader s = example(path);
				s.set("resolution", (float) width, (float) height);
				s.set("time", 3f);
				shader(s);
				rect(0, 0, width, height);
			});
		}
		for (String path : new String[] { "BlurFilter/data/blur.glsl", "EdgeFilter/data/edges.glsl" }) {
			scenes.put(path.substring(0, path.indexOf('/')), () -> {
				blocks(g);
				filter(example(path));
			});
		}
		scenes.put("EdgeDetect", () -> {
			shader(example("EdgeDetect/data/edges.glsl"));
			image(leaves, 0, 0);
		});
		scenes.put("Deform", () -> {
			textureWrap(REPEAT);
			PShader s = example("Deform/data/deform.glsl");
			s.set("resolution", (float) width, (float) height);
			s.set("time", 2f);
			s.set("mouse", 120f, 90f);
			shader(s);
			image(leaves, 0, 0, width, height);
		});
		scenes.put("ImageMask", () -> {
			a.beginDraw();
			a.background(0);
			a.noStroke();
			a.fill(255, 0, 0);
			a.rect(100, 50, 100, 80);
			a.endDraw();
			PShader s = example("ImageMask/data/mask.glsl");
			s.set("mask", a);
			shader(s);
			image(leaves, 0, 0, width, height);
		});
		scenes.put("FishEye", () -> {
			a.beginDraw();
			a.background(0);
			a.noStroke();
			blocks(a);
			a.endDraw();
			PShader s = example("GlossyFishEye/data/FishEye.glsl");
			s.set("aperture", 180f);
			shader(s);
			image(a, 0, 0, width, height);
		});
		scenes.put("SepBlur", () -> {
			PShader s = example("SepBlur/data/blur.glsl");
			s.set("blurSize", 9);
			s.set("sigma", 5f);
			a.beginDraw();
			a.background(0);
			a.noStroke();
			a.fill(255);
			a.rect(150, 100, 100, 100);
			a.endDraw();
			PGraphics source = a;
			for (PGraphics pass : new PGraphics[] { b, c }) {
				s.set("horizontalPass", pass == b ? 0 : 1);
				pass.beginDraw();
				pass.shader(s);
				pass.image(source, 0, 0);
				pass.endDraw();
				source = pass;
			}
			image(c, 0, 0);
		});
		scenes.put("Conway", () -> {
			PShader s = example("Conway/data/conway.glsl");
			s.set("time", 1f);
			// The cells near the mouse are filled at random, but the same way each time
			s.set("mouse", 0.5f, 0.5f);
			c.beginDraw();
			c.background(0);
			c.noStroke();
			if (frameCount % FRAMES != 1) {
				c.shader(s);
				c.rect(0, 0, c.width, c.height);
			} else {
				c.resetShader();
			}
			c.endDraw();
			image(c, 0, 0);
		});
		for (String name : new String[] { "dodge", "burn", "overlay", "difference" }) {
			scenes.put("CustomBlend-" + name, () -> {
				PShader s = example("CustomBlend/data/" + name + ".glsl");
				s.set("destSampler", leaves);
				s.set("srcSampler", picture);
				s.set("destSize", 640, 360);
				s.set("destRect", 100, 50, 200, 200);
				s.set("srcSize", 100, 80);
				s.set("srcRect", 0, 0, 100, 80);
				shader(s);
				if (g instanceof PGraphicsSkia) {
					rect(20, 20, 300, 200);
				} else {
					beginShape(QUAD); // with SKIA, these are the texture coordinates of any rectangle
					vertex(20, 20, 0, 0);
					vertex(320, 20, 1, 0);
					vertex(320, 220, 1, 1);
					vertex(20, 220, 0, 1);
					endShape();
				}
			});
		}
	}

	private static BufferedImage read(File file) {
		try {
			return ImageIO.read(file);
		} catch (java.io.IOException e) {
			throw new RuntimeException("Could not read " + file, e);
		}
	}

	private static void compare() {
		int failures = 0;
		File[] files = folder.listFiles((d, n) -> n.endsWith("-P2D.png"));
		for (File file : files) {
			String name = file.getName().replace("-P2D.png", "");
			BufferedImage expected = read(file), actual = read(new File(folder, name + "-SKIA.png"));
			int w = expected.getWidth(), h = expected.getHeight(), bad = 0, max = 0;
			for (int i = 0; i < w * h; i++) {
				int p = expected.getRGB(i % w, i / w), q = actual.getRGB(i % w, i / w), difference = 0;
				for (int shift = 0; shift < 24; shift += 8) {
					difference = Math.max(difference, Math.abs((p >> shift & 0xFF) - (q >> shift & 0xFF)));
				}
				max = Math.max(max, difference);
				bad += difference > 6 ? 1 : 0;
			}
			boolean ok = bad <= w * h * 0.005; // antialiased edges differ
			failures += ok ? 0 : 1;
			System.out.printf("%s  %-22s %6d of %d pixels differ, by up to %d%n", ok ? "ok  " : "FAIL", name, bad, w * h, max);
		}
		System.out.println(files.length + " scenes, " + failures + " failed");
	}
}
