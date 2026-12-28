package com.github.micycle1.skia;

import static com.github.micycle1.skia.Skia.SKIA;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import processing.core.PApplet;
import processing.event.KeyEvent;
import processing.event.MouseEvent;

/**
 * Checks the order and contents of the events that a GLFW window gives. Run by hand, on
 * Windows. An argument of "noloop" checks that events arrive without draw() running.
 */
public class InputCheck extends PApplet {

	private static boolean noLoop;

	private final List<String> events = Collections.synchronizedList(new ArrayList<>());
	private Thread animation;
	private boolean wrongThread;

	public static void main(String[] args) {
		noLoop = args.length > 0 && args[0].equals("noloop");
		Thread watchdog = new Thread(() -> {
			sketchDelay(20000);
			System.out.println("FAIL  timed out");
			Runtime.getRuntime().halt(2);
		});
		watchdog.setDaemon(true);
		watchdog.start();
		PApplet.main(InputCheck.class);
	}

	@Override
	public void settings() {
		size(400, 300, SKIA);
		pixelDensity(1);
	}

	@Override
	public void setup() {
		animation = Thread.currentThread();
		if (noLoop) {
			noLoop();
		}
		new Thread(this::check).start();
	}

	@Override
	public void draw() {
		background(frameCount % 255);
	}

	private void check() {
		TestWindow w = new TestWindow(surface);
		w.avoidMouse();
		sketchDelay(500);
		int failures = 0;
		failures += expect("letter", () -> w.keyDown('A', 0x1E, false), "press a 65", "type a 0");
		failures += expect("letter up", () -> w.keyUp('A', 0x1E, false), "release a 65");
		failures += expect("space", () -> {
			w.keyDown(' ', 0x39, false);
			w.keyUp(' ', 0x39, false);
		}, "press   32", "type   0", "release   32");
		failures += expect("two letters at once", () -> {
			w.keyDown('J', 0x24, false);
			w.keyDown('K', 0x25, false);
			w.keyUp('J', 0x24, false);
			w.keyUp('K', 0x25, false);
		}, "press j 74", "type j 0", "press k 75", "type k 0", "release j 74", "release k 75");
		failures += expect("arrow", () -> {
			w.keyDown(0x26, 0x48, true);
			w.keyUp(0x26, 0x48, true);
		}, "press CODED 38", "release CODED 38");
		failures += expect("F1", () -> {
			w.keyDown(0x70, 0x3B, false);
			w.keyUp(0x70, 0x3B, false);
		}, "press CODED 112", "release CODED 112");
		failures += expect("enter", () -> {
			w.keyDown(0x0D, 0x1C, false);
			w.keyUp(0x0D, 0x1C, false);
		}, "press \\n 10", "type \\n 0", "release \\n 10");
		failures += expect("click", () -> {
			w.press(50, 60);
			w.release(50, 60);
		}, "mouse MOVE 50,60 0 0", "mouse PRESS 50,60 37 1", "mouse RELEASE 50,60 37 1", "mouse CLICK 50,60 37 1");
		failures += expect("double click", () -> {
			w.press(50, 60);
			w.release(50, 60);
		}, "mouse PRESS 50,60 37 2", "mouse RELEASE 50,60 37 2", "mouse CLICK 50,60 37 2");
		failures += expect("drag", () -> {
			w.press(100, 100);
			w.drag(150, 120);
			w.release(150, 120);
		}, "mouse MOVE 100,100 0 0", "mouse PRESS 100,100 37 1", "mouse DRAG 150,120 37 0", "mouse RELEASE 150,120 37 1");
		failures += expect("drag out of the window", () -> {
			w.press(100, 100);
			w.drag(-50, -40);
			w.drag(450, 350);
			w.release(450, 350);
		}, "mouse MOVE 100,100 0 0", "mouse PRESS 100,100 37 1", "mouse DRAG -50,-40 37 0", "mouse DRAG 450,350 37 0",
				"mouse RELEASE 450,350 37 1");
		failures += expect("move out of the window", () -> {
			w.move(399, 299);
			w.move(-20, 150);
			w.move(400, 150);
			w.move(150, 300);
		}, "mouse MOVE 399,299 0 0");
		failures += expect("drag after another button", () -> {
			w.press(100, 100);
			w.rightClick();
			w.drag(150, 120);
			w.release(150, 120);
		}, "mouse MOVE 100,100 0 0", "mouse PRESS 100,100 37 1", "mouse PRESS 100,100 39 1", "mouse RELEASE 100,100 39 1",
				"mouse CLICK 100,100 39 1", "mouse DRAG 150,120 37 0", "mouse RELEASE 150,120 37 1");
		failures += expect("wheel", () -> w.wheelUp(150, 120), "mouse WHEEL 150,120 0 -1");
		System.out.println((wrongThread ? "FAIL  " : "ok    ") + "events are on the animation thread");
		System.out.println("FAILURES " + (failures + (wrongThread ? 1 : 0)));
		w.keyDown(0x1B, 0x01, false); // escape, which must close the sketch
	}

	private int expect(String what, Runnable input, String... expected) {
		events.clear();
		input.run();
		sketchDelay(150);
		List<String> actual;
		synchronized (events) {
			actual = new ArrayList<>(events);
		}
		boolean ok = actual.equals(List.of(expected));
		System.out.println((ok ? "ok    " : "FAIL  ") + what + (ok ? "" : ": " + actual));
		return ok ? 0 : 1;
	}

	private static void sketchDelay(int millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException ignored) {
		}
	}

	private void add(String event) {
		wrongThread |= Thread.currentThread() != animation;
		events.add(event);
	}

	private void addKey(String action, KeyEvent e) {
		String c = e.getKey() == CODED ? "CODED" : e.getKey() == '\n' ? "\\n" : String.valueOf(e.getKey());
		add(action + " " + c + " " + e.getKeyCode());
	}

	@Override
	public void keyPressed(KeyEvent e) {
		addKey("press", e);
	}

	@Override
	public void keyReleased(KeyEvent e) {
		addKey("release", e);
	}

	@Override
	public void keyTyped(KeyEvent e) {
		addKey("type", e);
	}

	private void addMouse(String action, MouseEvent e) {
		add("mouse " + action + " " + e.getX() + "," + e.getY() + " " + e.getButton() + " " + e.getCount());
	}

	@Override
	public void mousePressed(MouseEvent e) {
		addMouse("PRESS", e);
	}

	@Override
	public void mouseReleased(MouseEvent e) {
		addMouse("RELEASE", e);
	}

	@Override
	public void mouseClicked(MouseEvent e) {
		addMouse("CLICK", e);
	}

	@Override
	public void mouseMoved(MouseEvent e) {
		addMouse("MOVE", e);
	}

	@Override
	public void mouseDragged(MouseEvent e) {
		addMouse("DRAG", e);
	}

	@Override
	public void mouseWheel(MouseEvent e) {
		addMouse("WHEEL", e);
	}

	@Override
	public void exitActual() {
		System.out.println("ok    closed by escape");
		super.exitActual();
	}
}
