package com.github.micycle1.skia;

import static org.lwjgl.opengl.GL30C.*;

import java.lang.ref.PhantomReference;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.util.HashMap;
import java.util.Map;

import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;

import io.github.humbleui.skija.BackendRenderTarget;
import io.github.humbleui.skija.ColorSpace;
import io.github.humbleui.skija.ColorType;
import io.github.humbleui.skija.DirectContext;
import io.github.humbleui.skija.Font;
import io.github.humbleui.skija.FramebufferFormat;
import io.github.humbleui.skija.ImageInfo;
import io.github.humbleui.skija.Paint;
import io.github.humbleui.skija.Surface;
import io.github.humbleui.skija.SurfaceOrigin;

/**
 * Skia's side of a window: its GPU context, and the framebuffer that it draws in. It
 * works with whichever OpenGL context is current, so doesn't depend on what opened
 * the window.
 * <p>
 * The framebuffer persists between frames, because sketches that don't call
 * <code>background()</code> build on the previous frame, and a window's contents are
 * undefined once its buffers are swapped.
 */
class GpuTarget {

	/**
	 * What surrounds the sketch in Processing's present mode, in pixels.
	 *
	 * @param x         where the sketch goes, from the left of the window
	 * @param y         and from the bottom
	 * @param color     the color around it
	 * @param stopColor the color of the stop button, or 0 for none
	 * @param width     the size of the window
	 * @param height    the size of the window
	 * @param scale     the size of the stop button
	 */
	record Border(int x, int y, int color, int stopColor, int width, int height, float scale) {
	}

	protected Surface target;

	private final DirectContext context;
	private final GLCapabilities functions;
	private Thread thread;
	private BackendRenderTarget backendTarget;
	private int framebuffer, colorBuffer, stencilBuffer;
	private int targetWidth, targetHeight;
	private ShaderRunner shaderRunner;

	/** Surfaces of createGraphics(), to close here once their owners are garbage. */
	private final Map<Reference<PGraphicsSkia>, Surface> offscreen = new HashMap<>();
	private final ReferenceQueue<PGraphicsSkia> discarded = new ReferenceQueue<>();

	/** Uses the OpenGL context that is current. */
	GpuTarget() {
		functions = GL.createCapabilities();
		thread = Thread.currentThread();
		context = DirectContext.makeGL();
	}

	/** Must be called if the OpenGL context has become current on another thread. */
	void useThread() {
		if (Thread.currentThread() != thread) {
			thread = Thread.currentThread();
			GL.setCapabilities(functions);
		}
	}

	/** Whether the calling thread may use the GPU context. */
	boolean isRenderThread() {
		return Thread.currentThread() == thread;
	}

	DirectContext context() {
		return context;
	}

	/** For running GLSL shaders on the render thread. */
	ShaderRunner shaderRunner() {
		if (shaderRunner == null) {
			shaderRunner = new ShaderRunner(context, functions);
		}
		return shaderRunner;
	}

	/** Returns a surface of the given size, replacing the current one if it differs. */
	protected Surface acquire(int width, int height) {
		if (target == null || targetWidth != width || targetHeight != height) {
			releaseTarget();
			createTarget(width, height);
			targetWidth = width;
			targetHeight = height;
		}
		return target;
	}

	/**
	 * Creates a GPU surface for createGraphics(). This class keeps hold of it so that
	 * it isn't finalized on another thread, where using the GPU context is unsafe.
	 */
	Surface makeOffscreen(PGraphicsSkia owner, ImageInfo info) {
		Surface created = Surface.makeRenderTarget(context, true, info);
		offscreen.put(new PhantomReference<>(owner, discarded), created);
		return created;
	}

	/** Frees what belonged to graphics, images and shaders that are now garbage. */
	void releaseDiscarded() {
		Reference<?> reference;
		while ((reference = discarded.poll()) != null) {
			closeIfOpen(offscreen.remove(reference));
		}
		if (shaderRunner != null) {
			shaderRunner.deleteDiscarded();
		}
	}

	private static void closeIfOpen(Surface surface) {
		if (surface != null && !surface.isClosed()) {
			surface.close();
		}
	}

	private void createTarget(int width, int height) {
		framebuffer = glGenFramebuffers();
		colorBuffer = glGenRenderbuffers();
		stencilBuffer = glGenRenderbuffers();
		glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);

		glBindRenderbuffer(GL_RENDERBUFFER, colorBuffer);
		glRenderbufferStorage(GL_RENDERBUFFER, GL_RGBA8, width, height);
		glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, colorBuffer);

		glBindRenderbuffer(GL_RENDERBUFFER, stencilBuffer);
		glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, width, height);
		glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_STENCIL_ATTACHMENT, GL_RENDERBUFFER, stencilBuffer);

		int status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
		if (status != GL_FRAMEBUFFER_COMPLETE) {
			throw new RuntimeException("Could not create a " + width + "x" + height + " drawing surface (GL status " + status + ")");
		}
		context.resetGLAll();
		wrapFramebuffer(framebuffer, width, height, 8);
	}

	/** Points Skia at an existing framebuffer. */
	protected void wrapFramebuffer(int id, int width, int height, int stencilBits) {
		backendTarget = BackendRenderTarget.makeGL(width, height, 0, stencilBits, id, FramebufferFormat.GR_GL_RGBA8);
		target = Surface.wrapBackendRenderTarget(context, backendTarget, SurfaceOrigin.BOTTOM_LEFT, ColorType.RGBA_8888,
				ColorSpace.getSRGB());
	}

	private void releaseTarget() {
		if (target != null) {
			target.close();
			target = null;
			backendTarget.close();
			context.flushAndSubmit(true);
		}
		if (framebuffer != 0) {
			glDeleteFramebuffers(framebuffer);
			glDeleteRenderbuffers(colorBuffer);
			glDeleteRenderbuffers(stencilBuffer);
			framebuffer = 0;
		}
	}

	/** Sends queued Skia drawing to the GPU. */
	protected void flush() {
		if (target != null) {
			context.flushAndSubmit(target);
		}
	}

	/**
	 * Copies the finished frame to the window, whose buffers must then be swapped.
	 *
	 * @param border    what to put around it, or null
	 * @param offscreen how many rows at the bottom of the window are beyond the screen
	 */
	protected void present(Border border, int offscreen) {
		if (target == null) {
			return;
		}
		int x = 0, y = offscreen;
		glDisable(GL_SCISSOR_TEST); // Skia may leave this on, and it affects blits
		glBindFramebuffer(GL_DRAW_FRAMEBUFFER, 0);
		if (border != null) {
			clear(border.color);
			x = border.x;
			y += border.y;
		}
		glBindFramebuffer(GL_READ_FRAMEBUFFER, framebuffer);
		glBlitFramebuffer(0, 0, targetWidth, targetHeight, x, y, x + targetWidth, y + targetHeight, GL_COLOR_BUFFER_BIT, GL_NEAREST);
		context.resetGLAll();
		if (border != null && border.stopColor != 0) {
			drawStopButton(border, offscreen);
		}
	}

	/** Fills the framebuffer that is bound. */
	static void clear(int color) {
		glColorMask(true, true, true, true);
		glClearColor((color >> 16 & 0xFF) / 255f, (color >> 8 & 0xFF) / 255f, (color & 0xFF) / 255f, 1);
		glClear(GL_COLOR_BUFFER_BIT);
	}

	/** Labels the area at the lower left that Processing treats as a stop button. */
	private void drawStopButton(Border b, int offscreen) {
		try (BackendRenderTarget backend = BackendRenderTarget.makeGL(b.width, b.height + offscreen, 0, 0, 0, FramebufferFormat.GR_GL_RGBA8);
				Surface screen = Surface.wrapBackendRenderTarget(context, backend, SurfaceOrigin.BOTTOM_LEFT, ColorType.RGBA_8888,
						ColorSpace.getSRGB());
				Paint paint = new Paint().setColor(b.stopColor | 0xFF000000);
				Font font = new Font(PGraphicsSkia.defaultTypeface(), 14 * b.scale)) {
			screen.getCanvas().drawString("stop", 21 * b.scale, b.height - 24 * b.scale, font, paint);
			context.flushAndSubmit(screen);
		}
	}

	/** Frees everything, while the OpenGL context is still current. */
	void close() {
		if (shaderRunner != null) {
			shaderRunner.close();
			shaderRunner = null;
		}
		releaseTarget();
		offscreen.values().forEach(GpuTarget::closeIfOpen);
		offscreen.clear();
		context.close();
	}

	/** To use instead of close() if the OpenGL context is going away along with its resources. */
	void abandon() {
		context.abandon();
	}
}
