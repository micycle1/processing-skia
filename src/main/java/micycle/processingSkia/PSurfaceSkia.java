package micycle.processingSkia;

import java.net.URL;
import java.nio.IntBuffer;

import javax.swing.ImageIcon;

import com.jogamp.opengl.GL;
import com.jogamp.opengl.GL2ES3;
import com.jogamp.opengl.GLAutoDrawable;
import com.jogamp.opengl.GLCapabilities;
import com.jogamp.opengl.GLEventListener;

import io.github.humbleui.skija.BackendRenderTarget;
import io.github.humbleui.skija.BackendState;
import io.github.humbleui.skija.ColorSpace;
import io.github.humbleui.skija.ColorType;
import io.github.humbleui.skija.DirectContext;
import io.github.humbleui.skija.FramebufferFormat;
import io.github.humbleui.skija.Surface;
import io.github.humbleui.skija.SurfaceOrigin;
import processing.awt.PImageAWT;
import processing.core.PApplet;
import processing.core.PConstants;
import processing.core.PGraphics;
import processing.core.PImage;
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
		gl.glBindFramebuffer(GL.GL_READ_FRAMEBUFFER, framebuffer.get(0));
		gl.glBindFramebuffer(GL.GL_DRAW_FRAMEBUFFER, 0);
		gl.glDisable(GL.GL_SCISSOR_TEST); // Skia may leave this on, and it affects blits
		gl.glBlitFramebuffer(0, 0, targetWidth, targetHeight, 0, 0, targetWidth, targetHeight, GL.GL_COLOR_BUFFER_BIT, GL.GL_NEAREST);
		context.reset(BackendState.GL_RENDER_TARGET, BackendState.GL_VIEW);
	}

	private void release() {
		if (context != null) {
			releaseTarget();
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
			float scale = PApplet.platform == PConstants.MACOS ? getCurrentPixelScale() : getPixelScale();
			setSize((int) (w / scale), (int) (h / scale));
		}

		@Override
		public void dispose(GLAutoDrawable drawable) {
			if (context != null) {
				context.abandon(); // the GL context is going away along with its resources
				context = null;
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
