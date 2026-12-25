package com.github.micycle1.skia;

import static com.github.micycle1.skia.Skia.SKIA;

import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.image.BufferedImage;
import java.io.File;

import javax.imageio.ImageIO;

import com.jogamp.newt.event.InputEvent;
import com.jogamp.newt.event.KeyEvent;
import com.jogamp.newt.event.MouseEvent;
import com.jogamp.newt.opengl.GLWindow;

import processing.core.PApplet;
import processing.core.PGraphics;
import processing.core.PImage;

/**
 * Opens a real window and checks the parts that can't be tested headlessly:
 * presentation, trails, input, resizing, noLoop() and a clean exit. Run it by hand;
 * the arguments are an output folder and a pixel density.
 */
public class WindowCheck extends PApplet {

	static String out;
	static int density = 1;
	static int failures;

	int presses, keys, wheel, mouseAtX, mouseAtY;
	PImage img;
	PGraphics off;

	public static void main(String[] args) {
		out = args[0];
		density = Integer.parseInt(args[1]);
		Thread watchdog = new Thread(() -> {
			try { Thread.sleep(15000); } catch (InterruptedException e) { return; }
			System.out.println("FAIL  timed out");
			Runtime.getRuntime().halt(2);
		});
		watchdog.setDaemon(true);
		watchdog.start();
		PApplet.main(WindowCheck.class);
	}

	@Override
	public void settings() {
		size(500, 400, SKIA);
		pixelDensity(density);
	}

	@Override
	public void setup() {
		check("renderer is Skia", g instanceof PGraphicsSkia);
		surface.setResizable(true);
		surface.setAlwaysOnTop(true);
		img = createImage(64, 64, ARGB);
		img.loadPixels();
		for (int i = 0; i < img.pixels.length; i++) {
			img.pixels[i] = color(i % 64 * 4, i / 64 * 4, 128, 200);
		}
		img.updatePixels();
		off = createGraphics(80, 80, SKIA);
		off.beginDraw();
		off.background(255, 200, 0);
		off.fill(0);
		off.ellipse(40, 40, 50, 50);
		off.endDraw();
		background(240);
	}

	@Override
	public void draw() {
		GLWindow w = (GLWindow) surface.getNative();
		if (frameCount <= 30) {
			// No background(): these must accumulate
			noStroke();
			fill(200, 0, 0, 255);
			ellipse(20 + frameCount * 15, 30, 10, 10);
		}
		if (frameCount == 31) {
			cursor(HAND); // in setup() this deadlocks after setResizable(), in P2D as well
			scene();
		}
		if (frameCount == 40) {
			loadPixels();
			check("trail kept from frame 1", pixels[30 * density * pixelWidth + 35 * density] == color(200, 0, 0));
			long t = System.currentTimeMillis();
			int s = density;
			post(w, new MouseEvent(MouseEvent.EVENT_MOUSE_PRESSED, w, t, 0, 123 * s, 77 * s, (short) 1, MouseEvent.BUTTON1,
					new float[3], 1));
			post(w, new MouseEvent(MouseEvent.EVENT_MOUSE_WHEEL_MOVED, w, t, 0, 123 * s, 77 * s, (short) 0, (short) 0,
					new float[] { 0, 1, 0 }, 1));
			post(w, KeyEvent.create(KeyEvent.EVENT_KEY_PRESSED, w, t, InputEvent.AUTOREPEAT_MASK & 0, KeyEvent.VK_A,
					KeyEvent.VK_A, 'a'));
		}
		if (frameCount == 60) {
			check("mouse press at 123,77", presses == 1 && mouseAtX == 123 && mouseAtY == 77);
			check("wheel", wheel == -1);
			check("key", keys == 1);
			compareScreen("scene");
			surface.setSize(620, 460);
		}
		if (frameCount == 90) {
			check("resized to 620x460", width == 620 && height == 460 && g.pixelWidth == 620 * density);
			background(0, 90, 160);
			fill(255);
			textSize(40);
			text("resized", 200, 240);
		}
		if (frameCount == 100) {
			compareScreen("resized");
			noLoop();
			new Thread(() -> {
				delay(1000);
				compareScreenOffThread("noLoop");
				System.out.println("FAILURES " + failures);
				exit();
			}).start();
		}
	}

	private void scene() {
		stroke(0);
		strokeWeight(3);
		fill(80, 160, 255);
		rect(20, 60, 90, 60);
		rect(130, 60, 90, 60, 5, 15, 25, 0);
		triangle(240, 120, 285, 60, 330, 120);
		arc(385, 90, 60, 60, 0, PI + QUARTER_PI, PIE);
		arc(455, 90, 60, 60, 0, HALF_PI);
		pushMatrix();
		translate(65, 190);
		rotate(0.4f);
		rect(-30, -20, 60, 40);
		popMatrix();
		beginShape();
		vertex(130, 150);
		vertex(230, 150);
		vertex(230, 230);
		vertex(130, 230);
		beginContour();
		vertex(160, 170);
		vertex(160, 210);
		vertex(200, 210);
		vertex(200, 170);
		endContour();
		endShape(CLOSE);
		noFill();
		beginShape();
		curveVertex(240, 220);
		curveVertex(240, 220);
		curveVertex(270, 150);
		curveVertex(300, 230);
		curveVertex(330, 160);
		curveVertex(330, 160);
		endShape();
		image(img, 350, 150);
		tint(255, 80, 80);
		image(img, 425, 150);
		noTint();
		image(off, 20, 260);
		fill(0);
		textSize(28);
		text("Skia, default font", 120, 290);
		textFont(createFont("Georgia", 24));
		text("Georgia 24", 120, 330);
		clip(330, 250, 60, 60);
		noStroke();
		fill(0, 150, 0);
		ellipse(330, 250, 100, 100);
		noClip();
		blendMode(MULTIPLY);
		fill(255, 255, 0);
		ellipse(430, 290, 60, 60);
		fill(0, 255, 255);
		ellipse(455, 290, 60, 60);
		blendMode(BLEND);
	}

	private static void post(GLWindow w, com.jogamp.newt.event.NEWTEvent e) {
		w.enqueueEvent(false, e);
	}

	@Override
	public void mousePressed() {
		presses++;
		mouseAtX = mouseX;
		mouseAtY = mouseY;
	}

	@Override
	public void mouseWheel(processing.event.MouseEvent e) {
		wheel += e.getCount();
	}

	@Override
	public void keyPressed() {
		if (key == 'a') {
			keys++;
		}
	}

	int[] expected;
	int expectedW;

	private void compareScreen(String name) {
		loadPixels();
		expected = pixels.clone();
		expectedW = pixelWidth;
		save(out + "/" + name + "-buffer.png");
		compareScreenOffThread(name);
	}

	/** Compares what the user sees with what Skia drew. */
	private void compareScreenOffThread(String name) {
		try {
			GLWindow w = (GLWindow) surface.getNative();
			com.jogamp.nativewindow.util.Point p = w.getLocationOnScreen(null);
			double s = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
					.getDefaultConfiguration().getDefaultTransform().getScaleX();
			int pw = w.getSurfaceWidth(), ph = w.getSurfaceHeight();
			Rectangle r = new Rectangle((int) Math.round(p.getX() / s), (int) Math.round(p.getY() / s),
					(int) Math.ceil(pw / s), (int) Math.ceil(ph / s));
			java.util.List<java.awt.Image> v = new Robot().createMultiResolutionScreenCapture(r).getResolutionVariants();
			java.awt.Image best = v.get(v.size() - 1);
			BufferedImage shot = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_RGB);
			shot.getGraphics().drawImage(best, 0, 0, null);
			ImageIO.write(shot, "png", new File(out, name + "-screen.png"));
			int bad = 0, n = 0;
			for (int y = 4; y < ph - 4; y += 3) {
				for (int x = 4; x < pw - 4; x += 3) {
					int a = shot.getRGB(x, y), b = expected[y * expectedW + x];
					int diff = Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255))
							+ Math.abs((a & 255) - (b & 255));
					n++;
					if (diff > 60) {
						bad++;
					}
				}
			}
			check(name + ": screen matches buffer (" + bad + "/" + n + " differ, scale " + s + ")", bad < n * 0.03);
		} catch (Exception e) {
			e.printStackTrace();
			check(name, false);
		}
	}

	static void check(String what, boolean ok) {
		System.out.println((ok ? "ok    " : "FAIL  ") + what);
		if (!ok) {
			failures++;
		}
	}
}
