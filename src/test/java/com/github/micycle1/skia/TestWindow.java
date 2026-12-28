package com.github.micycle1.skia;

import static org.lwjgl.glfw.GLFW.glfwGetFramebufferSize;
import static org.lwjgl.glfw.GLFW.glfwGetWindowPos;

import java.awt.AWTException;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.MouseInfo;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.image.BufferedImage;
import java.util.List;

import org.lwjgl.glfw.GLFWNativeWin32;
import org.lwjgl.system.JNI;
import org.lwjgl.system.windows.User32;

import com.jogamp.newt.event.KeyEvent;
import com.jogamp.newt.event.MouseEvent;
import com.jogamp.newt.opengl.GLWindow;

import processing.core.PSurface;

/**
 * Finds a sketch's window and gives it input, whichever kind of window it is. The
 * input goes only to that window, and leaves the real mouse and keyboard alone. With
 * GLFW it consists of the messages that Windows itself would send, so needs Windows.
 */
final class TestWindow {

	private static final int KEY_DOWN = 0x100, KEY_UP = 0x101, MOUSE_MOVE = 0x200, LEFT_DOWN = 0x201, LEFT_UP = 0x202, RIGHT_DOWN = 0x204,
			RIGHT_UP = 0x205, WHEEL = 0x20A;

	private final PSurface surface;

	TestWindow(PSurface surface) {
		this.surface = surface;
	}

	boolean isGlfw() {
		return surface instanceof PSurfaceGLFW;
	}

	/** Moves the window to the half of the screen without the real mouse, whose events would be mixed with the test's. */
	void avoidMouse() {
		GraphicsConfiguration screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
		double s = screen.getDefaultTransform().getScaleX();
		int middle = screen.getBounds().width / 2;
		boolean mouseOnLeft = MouseInfo.getPointerInfo().getLocation().x < middle;
		surface.setLocation((int) ((mouseOnLeft ? middle + 30 : 30) * s), (int) (60 * s));
	}

	/** Where the sketch is on the screen, in pixels and without the title bar. */
	Rectangle bounds() {
		if (!isGlfw()) {
			GLWindow w = (GLWindow) surface.getNative();
			com.jogamp.nativewindow.util.Point p = w.getLocationOnScreen(null);
			return new Rectangle(p.getX(), p.getY(), w.getSurfaceWidth(), w.getSurfaceHeight());
		}
		long w = (Long) surface.getNative();
		return GlfwThread.now(() -> {
			int[] x = new int[1], y = new int[1], width = new int[1], height = new int[1];
			glfwGetWindowPos(w, x, y);
			glfwGetFramebufferSize(w, width, height);
			return new Rectangle(x[0], y[0], width[0], height[0]);
		});
	}

	/**
	 * A picture of what the user sees of the sketch, one pixel for each of the screen's,
	 * or null if something else covers it. That must not be photographed instead.
	 */
	BufferedImage screenshot() throws AWTException {
		Rectangle b = bounds();
		if (!isOnTop(b)) {
			return null;
		}
		// Java places screenshots in units that are scaled, so start where those are whole pixels
		double s = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration()
				.getDefaultTransform().getScaleX();
		int x = (int) (b.x / s), y = (int) (b.y / s);
		while (x > 0 && x * s % 1 != 0) {
			x--;
		}
		while (y > 0 && y * s % 1 != 0) {
			y--;
		}
		int dx = (int) (b.x - x * s), dy = (int) (b.y - y * s);
		Rectangle area = new Rectangle(x, y, (int) Math.ceil((b.width + dx) / s), (int) Math.ceil((b.height + dy) / s));
		List<Image> sizes = new Robot().createMultiResolutionScreenCapture(area).getResolutionVariants();
		BufferedImage shot = new BufferedImage(b.width, b.height, BufferedImage.TYPE_INT_RGB);
		shot.getGraphics().drawImage(sizes.get(sizes.size() - 1), -dx, -dy, null);
		return shot;
	}

	/** Whether this is the uppermost window at its middle and near its corners. */
	private boolean isOnTop(Rectangle b) {
		if (!System.getProperty("os.name").startsWith("Windows")) {
			return true;
		}
		long function = User32.getLibrary().getFunctionAddress("WindowFromPoint");
		int[] xs = { b.x + b.width / 2, b.x + 20, b.x + b.width - 20 }, ys = { b.y + b.height / 2, b.y + 20, b.y + b.height - 20 };
		for (int x : xs) {
			for (int y : ys) {
				if (JNI.invokePP((long) y << 32 | x & 0xFFFFFFFFL, function) != handle()) {
					return false;
				}
			}
		}
		return true;
	}

	private long handle() {
		Object w = surface.getNative();
		return isGlfw() ? GLFWNativeWin32.glfwGetWin32Window((Long) w) : ((GLWindow) w).getWindowHandle();
	}

	/** Presses the left button at a position in pixels. */
	void press(int x, int y) {
		if (isGlfw()) {
			send(MOUSE_MOVE, 0, y << 16 | x);
			send(LEFT_DOWN, 1, y << 16 | x);
		} else {
			newtMouse(MouseEvent.EVENT_MOUSE_PRESSED, x, y, 1, MouseEvent.BUTTON1, new float[3]);
		}
	}

	/** Moves the mouse with no button down. The position may be outside the window, as for the next two. */
	void move(int x, int y) {
		send(MOUSE_MOVE, 0, position(x, y));
	}

	void drag(int x, int y) {
		send(MOUSE_MOVE, 1, position(x, y));
	}

	void release(int x, int y) {
		send(LEFT_UP, 0, position(x, y));
	}

	private static long position(int x, int y) {
		return (y & 0xFFFFL) << 16 | x & 0xFFFF;
	}

	/** Presses and releases the right button, wherever the mouse is. */
	void rightClick() {
		send(RIGHT_DOWN, 2, 0);
		send(RIGHT_UP, 0, 0);
	}

	/** Turns the wheel one step away from the user. */
	void wheelUp(int x, int y) {
		if (isGlfw()) {
			send(WHEEL, 120 << 16, 0);
		} else {
			newtMouse(MouseEvent.EVENT_MOUSE_WHEEL_MOVED, x, y, 0, 0, new float[] { 0, 1, 0 });
		}
	}

	void pressA() {
		if (isGlfw()) {
			keyDown('A', 0x1E, false);
		} else {
			GLWindow w = (GLWindow) surface.getNative();
			w.enqueueEvent(false,
					KeyEvent.create(KeyEvent.EVENT_KEY_PRESSED, w, System.currentTimeMillis(), 0, KeyEvent.VK_A, KeyEvent.VK_A, 'a'));
		}
	}

	/** Presses a key, given Windows' code for it and its scancode. */
	void keyDown(int code, int scancode, boolean extended) {
		send(KEY_DOWN, code, 1 | scancode << 16 | (extended ? 1 << 24 : 0));
	}

	void keyUp(int code, int scancode, boolean extended) {
		send(KEY_UP, code, 0xC0000001L | scancode << 16 | (extended ? 1 << 24 : 0));
	}

	private void send(int message, long w, long l) {
		User32.PostMessage(null, handle(), message, w, l);
		if (message == KEY_DOWN || message == KEY_UP) {
			// Real keys wait until the one before has given its character, but posted ones don't
			try {
				Thread.sleep(20);
			} catch (InterruptedException ignored) {
			}
		}
	}

	private void newtMouse(short type, int x, int y, int count, int button, float[] rotation) {
		GLWindow w = (GLWindow) surface.getNative();
		w.enqueueEvent(false, new MouseEvent(type, w, System.currentTimeMillis(), 0, x, y, (short) count, (short) button, rotation, 1));
	}
}
