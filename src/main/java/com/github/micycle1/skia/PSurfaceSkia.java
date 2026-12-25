package com.github.micycle1.skia;

import java.lang.ref.PhantomReference;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.net.URL;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Map;

import javax.swing.ImageIcon;

import com.jogamp.opengl.GL;
import com.jogamp.opengl.GL2ES3;
import com.jogamp.opengl.GLAutoDrawable;
import com.jogamp.opengl.GLCapabilities;
import com.jogamp.opengl.GLEventListener;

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
import processing.awt.PImageAWT;
import processing.core.PApplet;
import processing.core.PConstants;
import processing.core.PGraphics;
import processing.core.PImage;
import processing.opengl.PGL;
import processing.opengl.PGraphics2D;
import processing.opengl.PSurfaceJOGL;

/**
 * Hosts {@link PGraphicsSkia} in Processing's JOGL window. Window handling and
 * input are inherited; the frame loop and all GL calls live here.
 * <p>
 * Skia draws into a framebuffer that persists between frames, because sketches
 * that don't call <code>background()</code> build on the previous frame, and a
 * window's contents are undefined once its buffers are swapped.
 */
public class PSurfaceSkia extends PSurfaceJOGL {

	protected DirectContext context;
	protected Surface target;

	private BackendRenderTarget backendTarget;
	private final IntBuffer framebuffer = IntBuffer.allocate(1);
	private final IntBuffer renderbuffers = IntBuffer.allocate(2); // colour, stencil
	private int targetWidth, targetHeight;
	private Thread renderThread;
	private GL2ES3 gl;
	private int stopColor;
	private ShaderRunner shaderRunner;

	/** Surfaces of createGraphics(), to close here once their owners are garbage. */
	private final Map<Reference<PGraphicsSkia>, Surface> offscreen = new HashMap<>();
	private final ReferenceQueue<PGraphicsSkia> discarded = new ReferenceQueue<>();

	public PSurfaceSkia(PGraphicsSkia graphics) {
		// The superclass takes its GL helper from a PGraphicsOpenGL, so give it one
		// that never draws, then substitute the real renderer.
		super(createHost(graphics));
		this.graphics = graphics;
	}

	private static PGraphics createHost(PGraphicsSkia graphics) {
		PGraphics2D host = new PGraphics2D();
		host.setParent(graphics.parent);
		return host;
	}

	// SETUP

	@Override
	protected void initGL() {
		super.initGL();
		// Skia antialiases shapes itself and nothing else draws to the window.
		GLCapabilities caps = (GLCapabilities) pgl.getCaps().cloneMutable();
		caps.setSampleBuffers(false);
		caps.setNumSamples(0);
		caps.setDepthBits(0);
		caps.setStencilBits(0);
		pgl.setCaps(caps);
	}

	@Override
	protected void initListeners() {
		window.addMouseListener(new NEWTMouseListener());
		window.addKeyListener(new NEWTKeyListener());
		window.addWindowListener(new NEWTWindowListener());
		window.addGLEventListener(new FrameListener());
	}

	@Override
	public void setSmooth(int level) {
		// Antialiasing is a Skia paint setting, not a property of the window.
	}

	// DRAWING TARGET

	/** Whether the calling thread may use this window's GPU context. */
	boolean isRenderThread() {
		return context != null && Thread.currentThread() == renderThread;
	}

	DirectContext getContext() {
		return context;
	}

	PGL getPGL() {
		return pgl;
	}

	/** For running GLSL shaders on the render thread. */
	ShaderRunner getShaderRunner() {
		if (shaderRunner == null) {
			shaderRunner = new ShaderRunner(context);
		}
		return shaderRunner;
	}

	/** Returns a surface of the given size, replacing the current one if it differs. */
	protected Surface acquireTarget(int width, int height) {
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

	private void closeDiscarded() {
		Reference<?> reference;
		while ((reference = discarded.poll()) != null) {
			closeIfOpen(offscreen.remove(reference));
		}
	}

	private static void closeIfOpen(Surface surface) {
		if (surface != null && !surface.isClosed()) {
			surface.close();
		}
	}

	private void createTarget(int width, int height) {
		gl.glGenFramebuffers(1, framebuffer);
		gl.glGenRenderbuffers(2, renderbuffers);
		gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, framebuffer.get(0));

		gl.glBindRenderbuffer(GL.GL_RENDERBUFFER, renderbuffers.get(0));
		gl.glRenderbufferStorage(GL.GL_RENDERBUFFER, GL.GL_RGBA8, width, height);
		gl.glFramebufferRenderbuffer(GL.GL_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0, GL.GL_RENDERBUFFER, renderbuffers.get(0));

		gl.glBindRenderbuffer(GL.GL_RENDERBUFFER, renderbuffers.get(1));
		gl.glRenderbufferStorage(GL.GL_RENDERBUFFER, GL.GL_DEPTH24_STENCIL8, width, height);
		gl.glFramebufferRenderbuffer(GL.GL_FRAMEBUFFER, GL.GL_STENCIL_ATTACHMENT, GL.GL_RENDERBUFFER, renderbuffers.get(1));

		int status = gl.glCheckFramebufferStatus(GL.GL_FRAMEBUFFER);
		if (status != GL.GL_FRAMEBUFFER_COMPLETE) {
			throw new RuntimeException("Could not create a " + width + "x" + height + " drawing surface (GL status " + status + ")");
		}
		context.resetGLAll();
		wrapFramebuffer(framebuffer.get(0), width, height, 8);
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
		if (framebuffer.get(0) != 0) {
			gl.glDeleteFramebuffers(1, framebuffer);
			gl.glDeleteRenderbuffers(2, renderbuffers);
			framebuffer.put(0, 0);
		}
	}

	/** Sends queued Skia drawing to the GPU. */
	protected void flush() {
		if (target != null) {
			context.flushAndSubmit(target);
		}
	}

	/** Copies the finished frame to the window. JOGL swaps buffers afterwards. */
	protected void present() {
		if (target == null) {
			return;
		}
		int x = 0, y = 0;
		gl.glDisable(GL.GL_SCISSOR_TEST); // Skia may leave this on, and it affects blits
		gl.glBindFramebuffer(GL.GL_DRAW_FRAMEBUFFER, 0);
		if (pgl.presentMode()) {
			int color = sketch.sketchWindowColor();
			gl.glColorMask(true, true, true, true);
			gl.glClearColor((color >> 16 & 0xFF) / 255f, (color >> 8 & 0xFF) / 255f, (color & 0xFF) / 255f, 1);
			gl.glClear(GL.GL_COLOR_BUFFER_BIT);
			x = (int) (pgl.presentX() * scale());
			y = (int) (pgl.presentY() * scale());
		}
		gl.glBindFramebuffer(GL.GL_READ_FRAMEBUFFER, framebuffer.get(0));
		gl.glBlitFramebuffer(0, 0, targetWidth, targetHeight, x, y, x + targetWidth, y + targetHeight, GL.GL_COLOR_BUFFER_BIT,
				GL.GL_NEAREST);
		context.resetGLAll();
		if (pgl.presentMode() && stopColor != 0) {
			drawStopButton();
		}
	}

	private float scale() {
		return PApplet.platform == PConstants.MACOS ? getCurrentPixelScale() : getPixelScale();
	}

	@Override
	public void placePresent(int stopColor) {
		this.stopColor = stopColor;
		super.placePresent(stopColor);
	}

	/** Labels the area at the lower left that the superclass treats as a stop button. */
	private void drawStopButton() {
		int w = window.getSurfaceWidth(), h = window.getSurfaceHeight();
		try (BackendRenderTarget backend = BackendRenderTarget.makeGL(w, h, 0, 0, 0, FramebufferFormat.GR_GL_RGBA8);
				Surface screen = Surface.wrapBackendRenderTarget(context, backend, SurfaceOrigin.BOTTOM_LEFT, ColorType.RGBA_8888,
						ColorSpace.getSRGB());
				Paint paint = new Paint().setColor(stopColor | 0xFF000000);
				Font font = new Font(PGraphicsSkia.defaultTypeface(), 14 * scale())) {
			screen.getCanvas().drawString("stop", 21 * scale(), h - 24 * scale(), font, paint);
			context.flushAndSubmit(screen);
		}
	}

	private void release() {
		if (context != null) {
			if (shaderRunner != null) {
				shaderRunner.close();
				shaderRunner = null;
			}
			releaseTarget();
			offscreen.values().forEach(PSurfaceSkia::closeIfOpen);
			offscreen.clear();
			context.close();
			context = null;
		}
	}

	// FRAME LOOP

	/**
	 * Replaces the superclass listener, which presents P2D's own framebuffer and
	 * would blank the window whenever the sketch isn't looping.
	 */
	private class FrameListener implements GLEventListener {

		private void useContext(GLAutoDrawable drawable) {
			pgl.getGL(drawable); // the inherited frame rate code needs this
			gl = drawable.getGL().getGL2ES3();
			renderThread = Thread.currentThread(); // changes when the animator restarts
		}

		private boolean onEventThread() {
			return display.getEDTUtil().isCurrentThreadEDT();
		}

		@Override
		public void init(GLAutoDrawable drawable) {
			if (onEventThread()) {
				return;
			}
			useContext(drawable);

			context = DirectContext.makeGL();
			sketch.start();
		}

		@Override
		public void display(GLAutoDrawable drawable) {
			if (context == null || onEventThread()) {
				return;
			}
			useContext(drawable);


			if (sketch.frameCount == 0) {
				requestFocus();
			}
			if (!sketch.finished) {
				sketch.handleDraw();
				flush();
			}
			closeDiscarded();
			if (shaderRunner != null) {
				shaderRunner.deleteDiscarded();
			}
			// Always present: JOGL swaps buffers even if the sketch didn't draw.
			present();

			if (sketch.exitCalled()) {
				sketch.dispose(); // also stops the animator
				release();
				sketch.exitActual();
			}
		}

		@Override
		public void reshape(GLAutoDrawable drawable, int x, int y, int w, int h) {
			if (context == null || onEventThread()) {
				return;
			}
			setSize((int) (w / scale()), (int) (h / scale()));
		}

		@Override
		public void dispose(GLAutoDrawable drawable) {
			if (context != null) {
				context.abandon(); // the GL context is going away along with its resources
				context = null;
				shaderRunner = null;
				target = null;
				framebuffer.put(0, 0);
			}
		}
	}

	// CURSORS

	/**
	 * Same as the superclass, which looks for its cursor images relative to the
	 * runtime class and so can't find them from a subclass in another package.
	 */
	@Override
	public void setCursor(int kind) {
		String name;
		switch (kind) {
			case PConstants.ARROW : name = "arrow"; break;
			case PConstants.CROSS : name = "cross"; break;
			case PConstants.WAIT : name = "wait"; break;
			case PConstants.MOVE : name = "move"; break;
			case PConstants.HAND : name = "hand"; break;
			case PConstants.TEXT : name = "text"; break;
			default :
				PGraphics.showWarning("Unknown cursor type: " + kind);
				return;
		}
		URL url = PSurfaceJOGL.class.getResource("cursors/" + name + ".png");
		if (url == null) {
			PGraphics.showWarning("Cannot load cursor type: " + kind);
			return;
		}
		PImage image = new PImageAWT(new ImageIcon(url).getImage());
		switch (kind) {
			case PConstants.ARROW : setCursor(image, 10, 7); break;
			case PConstants.HAND : setCursor(image, 12, 8); break;
			case PConstants.TEXT : setCursor(image, 16, 22); break;
			default : setCursor(image, image.width / 2, image.height / 2);
		}
	}
}
