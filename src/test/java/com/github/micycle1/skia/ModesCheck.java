package com.github.micycle1.skia;

import static com.github.micycle1.skia.Skia.SKIA;

import java.awt.image.BufferedImage;
import java.io.File;

import javax.imageio.ImageIO;

import processing.core.PApplet;
import processing.core.PGraphics;

/**
 * Opens windows in each of Processing's modes and takes a screenshot of each. Run by
 * hand with an output folder and one of: fullscreen, present, windows.
 */
public class ModesCheck extends PApplet {

	static String out, mode;
	static volatile int finished;
	int id;

	public static void main(String[] args) {
		out = args[0];
		mode = args[1];
		Thread watchdog = new Thread(() -> {
			try {
				Thread.sleep(15000);
			} catch (InterruptedException e) {
				return;
			}
			System.out.println("FAIL  " + mode + " timed out");
			Runtime.getRuntime().halt(2);
		});
		watchdog.setDaemon(true);
		watchdog.start();
		String name = ModesCheck.class.getName();
		if (mode.equals("present")) {
			PApplet.main(new String[] { "--present", "--window-color=#204060", "--stop-color=#ffcc00", name });
		} else if (mode.equals("windows")) {
			for (int i = 0; i < 2; i++) {
				ModesCheck sketch = new ModesCheck();
				sketch.id = i;
				PApplet.runSketch(new String[] { "--location=" + (100 + 900 * i) + ",150", name }, sketch);
			}
		} else {
			PApplet.main(name);
		}
	}

	@Override
	public void settings() {
		if (mode.equals("fullscreen")) {
			fullScreen(SKIA);
		} else {
			size(400, 300, SKIA);
		}
	}

	@Override
	public void setup() {
		surface.setAlwaysOnTop(true);
	}

	@Override
	public void draw() {
		background(id == 0 ? 250 : 200);
		// A new offscreen surface each frame must be freed safely
		PGraphics pg = createGraphics(300, 300, SKIA);
		pg.beginDraw();
		pg.background(0, 120, 255);
		pg.fill(255);
		pg.textSize(30);
		pg.text(mode + " " + id, 20, 50);
		pg.endDraw();
		image(pg, 20, 20, 200, 200);
		fill(255, 0, 0);
		ellipse(width - 40, height - 40, 60, 60);
		if (frameCount % 20 == 0) {
			System.gc();
		}
		if (frameCount == 100) {
			screenshot();
		}
		if (frameCount == 130) {
			System.out.println("ok    " + mode + " " + id + " " + width + "x" + height);
			if (!mode.equals("windows") || ++finished == 2) {
				exit();
			}
		}
	}

	private void screenshot() {
		try {
			TestWindow w = new TestWindow(surface);
			BufferedImage shot = w.screenshot();
			if (shot == null) {
				System.out.println("FAIL  " + mode + " " + id + " is covered by another window: " + w.bounds());
			} else if ((shot.getRGB(shot.getWidth() / 2, 10) & 0xFFFFFF) != (mode.equals("present") ? 0x204060 : color(id == 0 ? 250 : 200) & 0xFFFFFF)) {
				System.out.println("FAIL  " + mode + " " + id + " isn't what is on the screen"); // so don't keep the picture
			} else {
				ImageIO.write(shot, "png", new File(out, mode + id + ".png"));
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
	}
}
