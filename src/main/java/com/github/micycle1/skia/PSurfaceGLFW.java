package com.github.micycle1.skia;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.system.MemoryUtil.NULL;

import java.awt.EventQueue;
import java.awt.FileDialog;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.io.File;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import javax.swing.ImageIcon;

import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFWImage;
import org.lwjgl.glfw.GLFWVidMode;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import processing.awt.PImageAWT;
import processing.awt.ShimAWT;
import processing.core.PApplet;
import processing.core.PConstants;
import processing.core.PGraphics;
import processing.core.PImage;
import processing.core.PSurfaceNone;
import processing.event.KeyEvent;
import processing.event.MouseEvent;

/**
 * Hosts {@link PGraphicsSkia} in a window made with GLFW, which opens far sooner than
 * Processing's JOGL one. Key codes are those of the default renderer.
 * <p>
 * {@link GlfwThread} handles the window and its events. Everything the sketch does,
 * including its event methods, happens on the animation thread, where the OpenGL
 * context is current.
 */
public class PSurfaceGLFW extends PSurfaceNone implements SkiaWindow {

	/** Set to "jogl" to use {@link PSurfaceSkia} instead. */
	private static final String PROPERTY = "skia.window";

	/** OpenGL versions to ask for, newest first. Skia and shaders need at least 3.3. */
	private static final int[][] VERSIONS = { { 4, 6 }, { 4, 1 }, { 3, 3 } };

	private static final int DEFAULT_BACKGROUND = 0xFFCCCCCC;
	private static final long DOUBLE_CLICK_MILLIS = 500;
	private static final int CLICK_DISTANCE = 4;

	private volatile long window;
	private GpuTarget gpu;
	private int density;
	/** The screen that the sketch is on, or all of them if it spans them, in pixels. */
	private Rectangle screen;
	/** The monitor that the sketch is on, or the primary one if it spans them. */
	private long monitor;
	private volatile int refreshRate;

	/** What to do on the animation thread: events, mostly. */
	private final LinkedBlockingQueue<Runnable> inbox = new LinkedBlockingQueue<>();
	private volatile float frameRate = 60;
	private volatile boolean hasOwnIcon;

	/**
	 * How much further down than the screen a full screen window goes. If it fitted
	 * exactly, Windows would let it bypass the desktop, so that screenshots and recordings
	 * could miss it.
	 */
	private volatile int offscreenRows;

	private boolean present;
	private int presentX, presentY, stopColor;

	/** Whether to use this rather than {@link PSurfaceSkia}. */
	static boolean isUsable() {
		// On a Mac, GLFW would need to run on the main thread
		return PApplet.platform != PConstants.MACOS && !"jogl".equals(System.getProperty(PROPERTY)) && GlfwThread.start();
	}

	public PSurfaceGLFW(PGraphicsSkia graphics) {
		super(graphics);
	}

	@Override
	public GpuTarget gpu() {
		return gpu;
	}

	/** The GLFW handle of the window, as a Long. */
	@Override
	public Object getNative() {
		return window;
	}

	// SETUP

	@Override
	public void initFrame(PApplet sketch) {
		this.sketch = sketch;
		density = sketch.pixelDensity;
		int[] size = GlfwThread.now(this::createWindow);
		int requestedWidth = sketch.sketchWidth(), requestedHeight = sketch.sketchHeight();
		int width = Math.max(1, size[0] / density), height = Math.max(1, size[1] / density);
		if (!sketch.sketchFullScreen() && (width != requestedWidth || height != requestedHeight)) {
			PGraphics.showWarning("The sketch has been resized from %dx%d to %dx%d by the operating system.%n"
					+ "This happened outside Processing, and may be a limitation of the OS or window manager.", requestedWidth,
					requestedHeight, width, height);
		}
		sketch.displayWidth = screen.width;
		sketch.displayHeight = screen.height;
		sketch.setSize(width, height);
		graphics.setSize(width, height);
		setDefaultIcon();
	}

	/** Makes the window, still hidden, and returns its size in pixels. */
	private int[] createWindow() {
		findScreen(sketch.sketchDisplay());
		boolean full = sketch.sketchFullScreen() || sketch.sketchDisplay() == PConstants.SPAN;
		int width = full ? screen.width : sketch.sketchWidth() * density;
		if (full) {
			setOffscreenRows();
		}
		int height = full ? screen.height + offscreenRows : sketch.sketchHeight() * density;
		for (int[] version : VERSIONS) {
			glfwDefaultWindowHints();
			glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
			glfwWindowHint(GLFW_RESIZABLE, GLFW_FALSE);
			glfwWindowHint(GLFW_DECORATED, full ? GLFW_FALSE : GLFW_TRUE);
			glfwWindowHint(GLFW_AUTO_ICONIFY, GLFW_FALSE); // or it would go when another screen is used
			glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, version[0]);
			glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, version[1]);
			glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
			// Skia draws in a framebuffer of its own
			glfwWindowHint(GLFW_DEPTH_BITS, 0);
			glfwWindowHint(GLFW_STENCIL_BITS, 0);
			window = glfwCreateWindow(width, height, sketch.getClass().getSimpleName(), NULL, NULL);
			if (window != NULL) {
				break;
			}
		}
		if (window == NULL) {
			throw new RuntimeException("Could not open a window with OpenGL 3.3 or later. To try another way of opening it, start Java with -D"
					+ PROPERTY + "=jogl");
		}
		if (full) {
			fillScreen();
		}
		listen();
		return size();
	}

	/** Covers the screen, or all of them if the sketch spans them. The window must be undecorated. */
	private void fillScreen() {
		if (PApplet.platform == PConstants.LINUX && sketch.sketchDisplay() != PConstants.SPAN) {
			// Has the desktop hide its panels, which could be on top otherwise. Asking for the
			// monitor's current mode leaves its resolution alone.
			glfwSetWindowMonitor(window, monitor, 0, 0, screen.width, screen.height, refreshRate);
		} else {
			glfwSetWindowPos(window, screen.x, screen.y);
			glfwSetWindowSize(window, screen.width, screen.height + offscreenRows);
		}
	}

	private void setOffscreenRows() {
		offscreenRows = PApplet.platform == PConstants.WINDOWS ? 1 : 0;
	}

	/** The size in pixels of the part of the window that can be seen. */
	private int[] size() {
		int[] width = new int[1], height = new int[1];
		glfwGetFramebufferSize(window, width, height);
		return new int[] { width[0], height[0] - offscreenRows };
	}

	/** Sets the screen and monitor for a display, which is numbered from 1 as in Processing's preferences. */
	private void findScreen(int display) {
		PointerBuffer monitors = glfwGetMonitors();
		if (monitors == null) {
			throw new RuntimeException("There is no screen");
		}
		monitor = findMonitor(monitors, display);
		screen = bounds(monitor);
		refreshRate = glfwGetVideoMode(monitor).refreshRate();
		if (display == PConstants.SPAN) {
			for (int i = 0; i < monitors.limit(); i++) {
				screen = screen.union(bounds(monitors.get(i)));
			}
		}
	}

	private static long findMonitor(PointerBuffer monitors, int display) {
		if (display > 0) {
			// Displays are numbered in Java's order, which isn't the same as GLFW's
			GraphicsDevice[] devices = GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices();
			if (display <= devices.length) {
				Rectangle device = devices[display - 1].getDefaultConfiguration().getBounds();
				double scale = devices[display - 1].getDefaultConfiguration().getDefaultTransform().getScaleX();
				for (int i = 0; i < monitors.limit(); i++) {
					if (bounds(monitors.get(i)).contains(device.x * scale + 10, device.y * scale + 10)) {
						return monitors.get(i);
					}
				}
			}
			System.err.println("Display " + display + " does not exist, using the default display instead.");
		}
		return monitors.get(0); // the primary one
	}

	private static Rectangle bounds(long monitor) {
		int[] x = new int[1], y = new int[1];
		glfwGetMonitorPos(monitor, x, y);
		GLFWVidMode mode = glfwGetVideoMode(monitor);
		return new Rectangle(x[0], y[0], mode.width(), mode.height());
	}

	@Override
	public void placeWindow(int[] location, int[] editorLocation) {
		if (sketch.sketchFullScreen()) {
			return;
		}
		later(() -> {
			int[] left = new int[1], top = new int[1], right = new int[1], bottom = new int[1];
			glfwGetWindowFrameSize(window, left, top, right, bottom);
			int[] size = size();
			int w = size[0] + left[0] + right[0], h = size[1] + top[0] + bottom[0];
			int x = screen.x + (screen.width - w) / 2, y = screen.y + (screen.height - h) / 2;
			if (location != null) {
				x = location[0];
				y = location[1];
			} else if (editorLocation != null && editorLocation[0] - 20 - w > 10) {
				x = editorLocation[0] - 20 - w; // it fits to the left of the editor
				y = editorLocation[1];
			}
			if (location == null) {
				y = Math.max(y, screen.y); // or the title bar couldn't be reached
			}
			glfwSetWindowPos(window, x + left[0], y + top[0]);
		});
	}

	@Override
	public void placePresent(int stopColor) {
		this.stopColor = stopColor;
		present = true;
		presentX = (screen.width / density - sketch.width) / 2;
		presentY = (screen.height / density - sketch.height) / 2;
		setOffscreenRows();
		later(() -> {
			glfwSetWindowAttrib(window, GLFW_DECORATED, GLFW_FALSE);
			fillScreen();
		});
	}

	// WINDOW

	/** Does something to the window, if it's still there. */
	private void later(Runnable task) {
		GlfwThread.later(() -> {
			if (window != NULL) {
				task.run();
			}
		});
	}

	@Override
	public void setTitle(String title) {
		later(() -> glfwSetWindowTitle(window, title));
	}

	@Override
	public void setVisible(boolean visible) {
		later(() -> {
			if (visible) {
				glfwShowWindow(window);
			} else {
				glfwHideWindow(window);
			}
		});
	}

	@Override
	public void setResizable(boolean resizable) {
		later(() -> glfwSetWindowAttrib(window, GLFW_RESIZABLE, resizable ? GLFW_TRUE : GLFW_FALSE));
	}

	@Override
	public void setAlwaysOnTop(boolean always) {
		later(() -> glfwSetWindowAttrib(window, GLFW_FLOATING, always ? GLFW_TRUE : GLFW_FALSE));
	}

	@Override
	public void setLocation(int x, int y) {
		later(() -> {
			int[] left = new int[1], top = new int[1];
			glfwGetWindowFrameSize(window, left, top, null, null);
			glfwSetWindowPos(window, x + left[0], y + top[0]);
		});
	}

	@Override
	public void setSize(int width, int height) {
		if (present) {
			return;
		}
		int w = Math.max(1, width), h = Math.max(1, height);
		if (w != sketch.width || h != sketch.height) {
			sketch.setSize(w, h);
			graphics.setSize(w, h);
			later(() -> {
				offscreenRows = 0;
				if (glfwGetWindowMonitor(window) == NULL) {
					glfwSetWindowSize(window, w * density, h * density);
				} else { // leave full screen, or this would change the monitor's resolution
					glfwSetWindowMonitor(window, NULL, screen.x, screen.y, w * density, h * density, GLFW_DONT_CARE);
				}
				// If the system limits the size to what the window already had, GLFW doesn't say so
				int[] size = size();
				if (size[0] != w * density || size[1] != h * density) {
					inbox.add(() -> resized(size[0], size[1]));
				}
			});
		}
	}

	@Override
	public void setIcon(PImage image) {
		hasOwnIcon = true;
		setIcons(image);
	}

	/** Processing's own icon. Loading it takes a while, so the window doesn't wait. */
	private void setDefaultIcon() {
		Thread loader = new Thread(() -> {
			PImage[] icons = new PImage[3];
			int[] sizes = { 16, 32, 48 };
			for (int i = 0; i < icons.length; i++) {
				URL url = PApplet.class.getResource("/icon/icon-" + sizes[i] + ".png");
				if (url == null) {
					return;
				}
				icons[i] = new PImageAWT(new ImageIcon(url).getImage());
			}
			if (!hasOwnIcon) {
				setIcons(icons);
			}
		}, "Icon Loader");
		loader.setDaemon(true);
		loader.start();
	}

	private void setIcons(PImage... icons) {
		ByteBuffer[] pixels = new ByteBuffer[icons.length];
		for (int i = 0; i < icons.length; i++) {
			pixels[i] = rgba(icons[i]);
		}
		GlfwThread.later(() -> {
			try (GLFWImage.Buffer images = GLFWImage.malloc(icons.length)) {
				for (int i = 0; i < icons.length; i++) {
					images.get(i).set(icons[i].pixelWidth, icons[i].pixelHeight, pixels[i]);
				}
				if (window != NULL) {
					glfwSetWindowIcon(window, images);
				}
			}
			for (ByteBuffer p : pixels) {
				MemoryUtil.memFree(p);
			}
		});
	}

	/** Copies an image's pixels as GLFW wants them. They must be freed. */
	private static ByteBuffer rgba(PImage image) {
		image.loadPixels();
		int[] argb = PGraphicsSkia.argb(image);
		ByteBuffer result = MemoryUtil.memAlloc(argb.length * 4);
		IntBuffer ints = result.asIntBuffer(); // little endian, as every platform here is
		for (int p : argb) {
			ints.put(p & 0xFF00FF00 | (p & 0xFF) << 16 | p >> 16 & 0xFF);
		}
		return result;
	}

	// ANIMATION

	@Override
	public Thread createThread() {
		return new Thread(this::animate, "Animation Thread");
	}

	@Override
	public void setFrameRate(float fps) {
		super.setFrameRate(fps);
		frameRate = fps;
	}

	@Override
	public void pauseThread() {
		paused = true;
	}

	@Override
	public void resumeThread() {
		paused = false;
	}

	private void animate() {
		glfwMakeContextCurrent(window);
		gpu = createGpu();
		clearWindow();
		sketch.start();

		boolean vsyncIsOn = false;
		long next = System.nanoTime();
		while (Thread.currentThread() == thread && !sketch.finished) {
			// Not until setup() has chosen the frame rate, as some drivers can't turn it off again
			if (sketch.frameCount > 0 && vsyncIsOn != wantsVsync()) {
				vsyncIsOn = !vsyncIsOn;
				glfwSwapInterval(vsyncIsOn ? 1 : 0);
			}
			if (!paused) {
				sketch.handleDraw();
				gpu.flush();
				gpu.releaseDiscarded();
				// Even if the sketch didn't draw, as an event method may have, or the window been uncovered
				gpu.present(border(), offscreenRows);
				glfwSwapBuffers(window);
			}
			next = Math.max(next + frameRatePeriod, System.nanoTime()); // don't rush to catch up
			// Swapping buffers waits for the screen, so frames that are waiting for the exact
			// time as well would sometimes just miss it. Let them be early, but not on average.
			handleEventsUntil(vsyncIsOn ? next - frameRatePeriod / 2 : next);
		}

		sketch.dispose();
		gpu.close();
		gpu = null;
		glfwMakeContextCurrent(NULL);
		GL.setCapabilities(null);
		GlfwThread.later(() -> {
			org.lwjgl.glfw.Callbacks.glfwFreeCallbacks(window);
			glfwDestroyWindow(window);
			window = NULL;
		});
		if (sketch.exitCalled()) {
			sketch.exitActual();
		}
	}

	/**
	 * Whether to wait for the screen, which prevents tearing. Sketches of up to 60 fps
	 * always do, even if that slows them, but faster ones only if the screen can keep up.
	 */
	private boolean wantsVsync() {
		return frameRate <= Math.max(60, refreshRate + 1); // as 143.9 Hz may be given as 143
	}

	GpuTarget createGpu() {
		return new GpuTarget();
	}

	/** Shows the background that sketches start with, rather than whatever was in memory. */
	private void clearWindow() {
		glfwSwapInterval(0);
		GpuTarget.clear(present ? sketch.sketchWindowColor() : DEFAULT_BACKGROUND);
		gpu.context().resetGLAll();
		glfwSwapBuffers(window);
	}

	private void handleEventsUntil(long time) {
		try {
			Runnable event;
			do {
				event = inbox.poll(Math.max(0, time - System.nanoTime()), TimeUnit.NANOSECONDS);
				if (event != null) {
					event.run();
				}
			} while (event != null && Thread.currentThread() == thread && !sketch.finished);
		} catch (InterruptedException e) {
			// Something wants the sketch's attention, so carry on with the next frame
		}
	}

	private GpuTarget.Border border() {
		return present ? new GpuTarget.Border(presentX * density, presentY * density, sketch.sketchWindowColor(), stopColor, screen.width,
				screen.height, density) : null;
	}

	// EVENTS

	/** The buttons that are held, in the order they were pressed. */
	private final List<Integer> buttonsDown = new ArrayList<>();
	private int lastPressed;
	private int mouseX, mouseY, pressX, pressY;
	private int clickCount;
	private long pressMillis;
	private boolean moved;
	private double wheel;

	/** A key that was pressed and is waiting for its character, if it has one. */
	private PendingKey pendingKey;
	/** The character that each key which is down was pressed with. */
	private final Map<Integer, Character> keysDown = new HashMap<>();

	private record PendingKey(int key, int scancode, int modifiers, boolean repeat) {
	}

	private void listen() {
		glfwSetWindowCloseCallback(window, w -> {
			glfwSetWindowShouldClose(window, false);
			Thread t = thread;
			if (t != null && !t.isAlive()) {
				sketch.exit(); // it stopped because of an error
			} else {
				inbox.add(sketch::exit);
			}
		});
		glfwSetWindowFocusCallback(window, (w, focused) -> inbox.add(() -> {
			sketch.focused = focused;
			if (focused) {
				sketch.focusGained();
			} else {
				sketch.focusLost();
			}
		}));
		glfwSetWindowPosCallback(window, (w, x, y) -> sketch.postWindowMoved(x, y));
		glfwSetFramebufferSizeCallback(window, (w, width, height) -> inbox.add(() -> resized(width, height - offscreenRows)));
		glfwSetCursorPosCallback(window, (w, x, y) -> onMouseMove(x, y));
		glfwSetCursorEnterCallback(window, (w, entered) -> postMouse(entered ? MouseEvent.ENTER : MouseEvent.EXIT, 0, 0, 0));
		glfwSetMouseButtonCallback(window, (w, b, action, modifiers) -> onMouseButton(b, action, modifiers));
		glfwSetScrollCallback(window, (w, x, y) -> onScroll(x, y));
		glfwSetKeyCallback(window, (w, key, scancode, action, modifiers) -> onKey(key, scancode, action, modifiers));
		glfwSetCharCallback(window, (w, codepoint) -> onCharacter(codepoint));
	}

	private void resized(int pixelWidth, int pixelHeight) {
		if (present || pixelWidth <= 0 || pixelHeight <= 0) { // which it is while minimised
			return;
		}
		int w = Math.max(1, pixelWidth / density), h = Math.max(1, pixelHeight / density);
		if (w != sketch.width || h != sketch.height) {
			sketch.setSize(w, h);
			graphics.setSize(w, h);
		}
		sketch.postWindowResized(pixelWidth, pixelHeight);
	}

	private void onMouseMove(double x, double y) {
		mouseX = (int) Math.floor(x);
		mouseY = (int) Math.floor(y);
		if (!buttonsDown.isEmpty() && Math.max(Math.abs(mouseX - pressX), Math.abs(mouseY - pressY)) > CLICK_DISTANCE * density) {
			moved = true;
		}
		if (buttonsDown.isEmpty()) {
			// GLFW also follows the mouse outside the window while a button that Processing has no
			// name for is held. As in P2D, only drags give positions out there.
			int[] size = size();
			if (mouseX < 0 || mouseY < 0 || mouseX >= size[0] || mouseY >= size[1]) {
				return;
			}
			postMouse(MouseEvent.MOVE, 0, 0, modifiersDown());
		} else {
			postMouse(MouseEvent.DRAG, buttonsDown.get(buttonsDown.size() - 1), 0, modifiersDown());
		}
	}

	private void onMouseButton(int glfwButton, int action, int modifiers) {
		int b;
		switch (glfwButton) {
			case GLFW_MOUSE_BUTTON_LEFT : b = PConstants.LEFT; break;
			case GLFW_MOUSE_BUTTON_RIGHT : b = PConstants.RIGHT; break;
			case GLFW_MOUSE_BUTTON_MIDDLE : b = PConstants.CENTER; break;
			default : return; // Processing has no name for the others
		}
		if (action == GLFW_PRESS) {
			long now = System.currentTimeMillis();
			boolean again = b == lastPressed && !moved && now - pressMillis < DOUBLE_CLICK_MILLIS
					&& Math.max(Math.abs(mouseX - pressX), Math.abs(mouseY - pressY)) <= CLICK_DISTANCE * density;
			clickCount = again ? clickCount + 1 : 1;
			pressMillis = now;
			pressX = mouseX;
			pressY = mouseY;
			moved = false;
			lastPressed = b;
			buttonsDown.add(b);
			postMouse(MouseEvent.PRESS, b, clickCount, modifiers);
		} else {
			buttonsDown.remove((Integer) b);
			postMouse(MouseEvent.RELEASE, b, clickCount, modifiers);
			if (!moved) {
				postMouse(MouseEvent.CLICK, b, clickCount, modifiers);
			}
		}
	}

	private void onScroll(double x, double y) {
		// Touchpads give fractions, but Processing counts whole steps, and downwards
		wheel -= y == 0 && glfwGetKey(window, GLFW_KEY_LEFT_SHIFT) == GLFW_PRESS ? x : y;
		int steps = (int) wheel;
		if (steps != 0) {
			wheel -= steps;
			postMouse(MouseEvent.WHEEL, 0, steps, modifiersDown());
		}
	}

	private void postMouse(int action, int button, int count, int glfwModifiers) {
		int sx = Math.floorDiv(mouseX, density), sy = Math.floorDiv(mouseY, density);
		int x = sx, y = sy;
		if (present) {
			x -= presentX;
			y -= presentY;
			int fromBottom = screen.height / density - sy;
			// The same area as in P2D
			if (action == MouseEvent.RELEASE && stopColor != 0 && sx > 21 && sx < 49 && fromBottom > 21 && fromBottom < 33) {
				inbox.add(sketch::exit);
			}
			if (x < 0 || x > sketch.width || y < 0 || y > sketch.height) {
				return;
			}
		}
		MouseEvent event = new MouseEvent(null, System.currentTimeMillis(), action, modifiers(glfwModifiers), x, y, button, count);
		inbox.add(() -> sketch.postEvent(event));
	}

	private int modifiersDown() {
		return (isDown(GLFW_KEY_LEFT_SHIFT, GLFW_KEY_RIGHT_SHIFT) ? GLFW_MOD_SHIFT : 0)
				| (isDown(GLFW_KEY_LEFT_CONTROL, GLFW_KEY_RIGHT_CONTROL) ? GLFW_MOD_CONTROL : 0)
				| (isDown(GLFW_KEY_LEFT_ALT, GLFW_KEY_RIGHT_ALT) ? GLFW_MOD_ALT : 0)
				| (isDown(GLFW_KEY_LEFT_SUPER, GLFW_KEY_RIGHT_SUPER) ? GLFW_MOD_SUPER : 0);
	}

	private boolean isDown(int left, int right) {
		return glfwGetKey(window, left) == GLFW_PRESS || glfwGetKey(window, right) == GLFW_PRESS;
	}

	private static int modifiers(int glfw) {
		return ((glfw & GLFW_MOD_SHIFT) != 0 ? processing.event.Event.SHIFT : 0)
				| ((glfw & GLFW_MOD_CONTROL) != 0 ? processing.event.Event.CTRL : 0)
				| ((glfw & GLFW_MOD_ALT) != 0 ? processing.event.Event.ALT : 0)
				| ((glfw & GLFW_MOD_SUPER) != 0 ? processing.event.Event.META : 0);
	}

	private void onKey(int key, int scancode, int action, int modifiers) {
		finishPendingKey();
		if (action == GLFW_RELEASE) {
			Character pressedAs = keysDown.remove(scancode);
			char c = pressedAs == null ? KeyCodes.character(key, modifiers) : pressedAs;
			postKey(KeyEvent.RELEASE, c, c == PConstants.CODED ? KeyCodes.unlocked(key) : KeyCodes.code(key, scancode), modifiers, false);
			return;
		}
		boolean repeat = action == GLFW_REPEAT;
		if (KeyCodes.isTyped(key)) {
			// The character comes in an event of its own, if there is one
			pendingKey = new PendingKey(key, scancode, modifiers, repeat);
			GlfwThread.afterEvents(this::finishPendingKey);
		} else {
			press(key, scancode, KeyCodes.character(key, modifiers), modifiers, repeat);
		}
	}

	private void onCharacter(int codepoint) {
		PendingKey k = pendingKey;
		pendingKey = null;
		char[] chars = Character.toChars(codepoint);
		if (k != null) {
			press(k.key, k.scancode, chars[0], k.modifiers, k.repeat);
		} else {
			postKey(KeyEvent.TYPE, chars[0], 0, modifiersDown(), false); // such as from an input method
		}
		if (chars.length > 1) {
			postKey(KeyEvent.TYPE, chars[1], 0, modifiersDown(), false);
		}
	}

	/** Reports a key that turned out to have no character, such as with ctrl, or a dead key. */
	private void finishPendingKey() {
		PendingKey k = pendingKey;
		if (k != null) {
			pendingKey = null;
			press(k.key, k.scancode, KeyCodes.character(k.key, k.modifiers), k.modifiers, k.repeat);
		}
	}

	private void press(int key, int scancode, char c, int modifiers, boolean repeat) {
		keysDown.put(scancode, c);
		postKey(KeyEvent.PRESS, c, c == PConstants.CODED ? KeyCodes.unlocked(key) : KeyCodes.code(key, scancode), modifiers, repeat);
		if (c != PConstants.CODED) {
			postKey(KeyEvent.TYPE, c, 0, modifiers, repeat);
		}
	}

	private void postKey(int action, char c, int code, int glfwModifiers, boolean repeat) {
		KeyEvent event = new KeyEvent(null, System.currentTimeMillis(), action, modifiers(glfwModifiers), c, code, repeat);
		inbox.add(() -> sketch.postEvent(event));
	}

	// CURSORS

	private static final Map<Integer, Long> STANDARD_CURSORS = new HashMap<>();
	private long customCursor;

	@Override
	public void setCursor(int kind) {
		int shape;
		switch (kind) {
			case PConstants.ARROW : shape = GLFW_ARROW_CURSOR; break;
			case PConstants.CROSS : shape = GLFW_CROSSHAIR_CURSOR; break;
			case PConstants.MOVE : shape = GLFW_RESIZE_ALL_CURSOR; break;
			case PConstants.HAND : shape = GLFW_POINTING_HAND_CURSOR; break;
			case PConstants.TEXT : shape = GLFW_IBEAM_CURSOR; break;
			case PConstants.WAIT : // which GLFW doesn't have
				URL url = PApplet.class.getResource("/processing/opengl/cursors/wait.png");
				if (url != null) {
					PImage image = new PImageAWT(new ImageIcon(url).getImage());
					setCursor(image, image.width / 2, image.height / 2);
				}
				return;
			default :
				PGraphics.showWarning("Unknown cursor type: " + kind);
				return;
		}
		later(() -> {
			glfwSetCursor(window, STANDARD_CURSORS.computeIfAbsent(shape, s -> glfwCreateStandardCursor(s)));
			glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_NORMAL);
		});
	}

	@Override
	public void setCursor(PImage image, int hotspotX, int hotspotY) {
		ByteBuffer pixels = rgba(image);
		int w = image.pixelWidth, h = image.pixelHeight;
		GlfwThread.later(() -> {
			if (window != NULL) {
				long previous = customCursor;
				try (MemoryStack stack = MemoryStack.stackPush()) {
					customCursor = glfwCreateCursor(GLFWImage.malloc(stack).set(w, h, pixels), hotspotX, hotspotY);
				}
				glfwSetCursor(window, customCursor);
				glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_NORMAL);
				if (previous != NULL) {
					glfwDestroyCursor(previous);
				}
			}
			MemoryUtil.memFree(pixels);
		});
	}

	@Override
	public void showCursor() {
		later(() -> glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_NORMAL));
	}

	@Override
	public void hideCursor() {
		later(() -> glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_HIDDEN));
	}

	// DIALOGS, which are the same as in Processing's other windows

	@Override
	public boolean openLink(String url) {
		return ShimAWT.openLink(url);
	}

	@Override
	public void selectInput(String prompt, String callback, File file, Object callbackObject) {
		openDialog(() -> ShimAWT.selectImpl(prompt, callback, file, callbackObject, null, FileDialog.LOAD));
	}

	@Override
	public void selectOutput(String prompt, String callback, File file, Object callbackObject) {
		openDialog(() -> ShimAWT.selectImpl(prompt, callback, file, callbackObject, null, FileDialog.SAVE));
	}

	@Override
	public void selectFolder(String prompt, String callback, File file, Object callbackObject) {
		openDialog(() -> ShimAWT.selectFolderImpl(prompt, callback, file, callbackObject, null));
	}

	private void openDialog(Runnable dialog) {
		EventQueue.invokeLater(() -> {
			// On Windows the dialog would open behind the sketch
			boolean hide = PApplet.platform == PConstants.WINDOWS;
			if (hide) {
				setVisible(false);
			}
			dialog.run();
			if (hide) {
				setVisible(true);
			}
		});
	}
}
