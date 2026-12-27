package com.github.micycle1.skia;

import static com.github.micycle1.skia.Skia.SKIA;
import static com.github.micycle1.skia.Skia.linearGradient;
import static com.github.micycle1.skia.Skia.skia;

import java.io.File;

import org.lwjgl.opengl.GL11C;

import processing.core.PApplet;
import processing.core.PGraphics;
import processing.opengl.PShader;

/**
 * A sketch for GitHub Actions to run on each platform. It opens a window, draws with
 * the GPU (or a software version of one), checks some pixels and closes again. The
 * exit code is 0 only if all of that worked. The argument is an output folder.
 */
public class RuntimeCheck extends PApplet {

	private static final int FRAMES = 30;

	private static File out;

	private int failures;
	private boolean finished;
	private PGraphics offscreen;
	private PShader shader;

	public static void main(String[] args) {
		out = new File(args[0]).getAbsoluteFile();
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
		PApplet.main(RuntimeCheck.class);
	}

	@Override
	public void settings() {
		size(400, 300, SKIA);
		pixelDensity(1); // the default depends on the screen
	}

	@Override
	public void setup() {
		System.out.println(System.getProperty("os.name") + " " + System.getProperty("os.arch") + ", "
				+ surface.getClass().getSimpleName() + ", OpenGL " + GL11C.glGetString(GL11C.GL_VERSION) + ", "
				+ GL11C.glGetString(GL11C.GL_RENDERER));
		boolean jogl = platform == MACOS || "jogl".equals(System.getProperty("skia.window"));
		check("opened in a " + (jogl ? "JOGL" : "GLFW") + " window", surface instanceof PSurfaceGLFW != jogl);
		check("renderer is Skia", g instanceof PGraphicsSkia);
		File file = new File(out, "runtime.glsl");
		saveStrings(file, new String[] { "#define PROCESSING_COLOR_SHADER",
				"void main() { gl_FragColor = vec4(1.0, 0.0, 1.0, 1.0); }" });
		shader = loadShader(file.getPath());
		offscreen = createGraphics(60, 60, SKIA);
		background(255);
	}

	@Override
	public void draw() {
		try {
			// No background(), as frames must build on the ones before
			noStroke();
			fill(200, 0, 0);
			rect(frameCount * 10, 10, 10, 20);
			if (frameCount == FRAMES) {
				scene();
				checkScene();
				save(new File(out, "runtime.png").getPath());
				finished = true;
				exit();
			}
		} catch (Throwable t) {
			t.printStackTrace();
			Runtime.getRuntime().halt(1);
		}
	}

	private void scene() {
		fill(0, 0, 255);
		ellipse(60, 90, 60, 60);

		offscreen.beginDraw();
		offscreen.background(0, 150, 0);
		offscreen.endDraw();
		image(offscreen, 120, 60);

		shader(shader);
		rect(210, 60, 60, 60);
		resetShader();

		skia(g).fill(linearGradient(300, 0, 360, 0, 0xFF000000, 0xFFFFFFFF));
		rect(300, 60, 60, 60);

		fill(0);
		textSize(40);
		text("Skia", 30, 200);
	}

	private void checkScene() {
		loadPixels();
		checkColor("first frame is kept", 15, 20, color(200, 0, 0));
		checkColor("last frame", FRAMES * 10 + 5, 20, color(200, 0, 0));
		checkColor("background", 200, 280, color(255));
		checkColor("ellipse", 60, 90, color(0, 0, 255));
		checkColor("createGraphics()", 150, 90, color(0, 150, 0));
		checkColor("GLSL shader", 240, 90, color(255, 0, 255));
		checkColor("gradient", 330, 90, color(128));
		int dark = 0;
		for (int y = 160; y < 210; y++) {
			for (int x = 30; x < 130; x++) {
				dark += brightness(pixels[y * width + x]) < 100 ? 1 : 0;
			}
		}
		check("text", dark > 200);
	}

	private void checkColor(String what, int x, int y, int expected) {
		int actual = pixels[y * width + x];
		boolean ok = abs(red(actual) - red(expected)) <= 6 && abs(green(actual) - green(expected)) <= 6
				&& abs(blue(actual) - blue(expected)) <= 6;
		check(what + (ok ? "" : ": expected " + hex(expected) + " but was " + hex(actual)), ok);
	}

	private void check(String what, boolean ok) {
		System.out.println((ok ? "ok    " : "FAIL  ") + what);
		failures += ok ? 0 : 1;
	}

	/** Called once the window's resources have been released. */
	@Override
	public void exitActual() {
		System.out.println(finished ? failures + " failed" : "FAIL  closed early");
		System.exit(finished && failures == 0 ? 0 : 1);
	}
}
