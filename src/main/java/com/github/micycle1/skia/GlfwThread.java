package com.github.micycle1.skia;

import static org.lwjgl.glfw.GLFW.*;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Supplier;

import org.lwjgl.glfw.GLFWErrorCallback;

import processing.core.PApplet;
import processing.core.PConstants;

/**
 * The thread that owns every GLFW window and gets its events, as GLFW needs that to be
 * the one that started it. Sketches draw on threads of their own, so they carry on
 * while a window is being moved or resized.
 */
final class GlfwThread {

	private static final Queue<Runnable> TASKS = new ConcurrentLinkedQueue<>();
	/** To run once the events that are waiting have been handled. Only for use on this thread. */
	private static final Queue<Runnable> AFTER_EVENTS = new ArrayDeque<>();
	private static Boolean started;

	private GlfwThread() {
	}

	/** Starts GLFW if that hasn't been tried yet, and returns whether it worked. */
	static synchronized boolean start() {
		if (started == null) {
			CompletableFuture<Boolean> result = new CompletableFuture<>();
			Thread thread = new Thread(() -> run(result), "GLFW Events");
			thread.setDaemon(true); // sketches decide when to exit
			thread.start();
			started = result.join();
			if (started && PApplet.platform == PConstants.WINDOWS) {
				useFineTimer();
			}
		}
		return started;
	}

	/**
	 * Lets threads wait for less than Windows' usual 16 ms. Java asks Windows for a finer
	 * timer for as long as any thread is in a sleep that isn't a multiple of 10 ms.
	 */
	private static void useFineTimer() {
		Thread sleeper = new Thread(() -> {
			try {
				Thread.sleep(Long.MAX_VALUE);
			} catch (InterruptedException ignored) {
			}
		}, "Fine Timer");
		sleeper.setDaemon(true);
		sleeper.start();
	}

	private static void run(CompletableFuture<Boolean> result) {
		try {
			GLFWErrorCallback.create((error, description) -> {
				// Cursors and such may be missing, which isn't worth a message
				if (error != GLFW_CURSOR_UNAVAILABLE && error != GLFW_FEATURE_UNAVAILABLE && error != GLFW_VERSION_UNAVAILABLE) {
					System.err.println("GLFW: " + GLFWErrorCallback.getDescription(description));
				}
			}).set();
			if (PApplet.platform == PConstants.LINUX) {
				glfwInitHint(GLFW_PLATFORM, GLFW_PLATFORM_X11); // Wayland doesn't let windows be placed
			}
			boolean ok = glfwInit();
			result.complete(ok);
			if (!ok) {
				return;
			}
		} catch (Throwable t) { // including natives that are missing
			System.err.println("GLFW could not be started: " + t);
			result.complete(false);
			return;
		}
		while (true) {
			runAll(TASKS);
			glfwWaitEvents();
			runAll(AFTER_EVENTS);
		}
	}

	private static void runAll(Queue<Runnable> tasks) {
		Runnable task;
		while ((task = tasks.poll()) != null) {
			try {
				task.run();
			} catch (Throwable t) {
				t.printStackTrace();
			}
		}
	}

	/** Runs something on this thread soon. */
	static void later(Runnable task) {
		TASKS.add(task);
		glfwPostEmptyEvent();
	}

	/** Runs something on this thread, and waits for its result. */
	static <T> T now(Supplier<T> task) {
		CompletableFuture<T> result = new CompletableFuture<>();
		later(() -> {
			try {
				result.complete(task.get());
			} catch (Throwable t) {
				result.completeExceptionally(t);
			}
		});
		return result.join();
	}

	/** Called on this thread, to run something after the events that are already waiting. */
	static void afterEvents(Runnable task) {
		AFTER_EVENTS.add(task);
	}
}
