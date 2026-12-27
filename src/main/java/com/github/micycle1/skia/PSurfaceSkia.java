package com.github.micycle1.skia;

import java.net.URL;

import javax.swing.ImageIcon;

import com.jogamp.opengl.GLAutoDrawable;
import com.jogamp.opengl.GLCapabilities;
import com.jogamp.opengl.GLEventListener;

import processing.awt.PImageAWT;
import processing.core.PApplet;
import processing.core.PConstants;
import processing.core.PGraphics;
import processing.core.PImage;
import processing.opengl.PGraphics2D;
import processing.opengl.PSurfaceJOGL;

/**
 * Hosts {@link PGraphicsSkia} in Processing's JOGL window, where {@link PSurfaceGLFW}
 * can't be used. It takes several seconds to open on some computers. Window handling
 * and input are inherited; the frame loop lives here.
 */
public class PSurfaceSkia extends PSurfaceJOGL implements SkiaWindow {

	private GpuTarget gpu;
	private int stopColor;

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

	@Override
	public GpuTarget gpu() {
		return gpu;
	}

	private float scale() {
		return PApplet.platform == PConstants.MACOS ? getCurrentPixelScale() : getPixelScale();
	}

	@Override
	public void placePresent(int stopColor) {
		this.stopColor = stopColor;
		super.placePresent(stopColor);
	}

	private GpuTarget.Border border() {
		if (!pgl.presentMode()) {
			return null;
		}
		return new GpuTarget.Border((int) (pgl.presentX() * scale()), (int) (pgl.presentY() * scale()), sketch.sketchWindowColor(),
				stopColor, window.getSurfaceWidth(), window.getSurfaceHeight(), scale());
	}

	// FRAME LOOP

	/**
	 * Replaces the superclass listener, which presents P2D's own framebuffer and
	 * would blank the window whenever the sketch isn't looping.
	 */
	private class FrameListener implements GLEventListener {

		private boolean onEventThread() {
			return display.getEDTUtil().isCurrentThreadEDT();
		}

		@Override
		public void init(GLAutoDrawable drawable) {
			if (onEventThread()) {
				return;
			}
			pgl.getGL(drawable); // the inherited frame rate code needs this
			gpu = new GpuTarget();
			sketch.start();
		}

		@Override
		public void display(GLAutoDrawable drawable) {
			if (gpu == null || onEventThread()) {
				return;
			}
			pgl.getGL(drawable);
			gpu.useThread(); // it changes when the animator restarts

			if (sketch.frameCount == 0) {
				requestFocus();
			}
			if (!sketch.finished) {
				sketch.handleDraw();
				gpu.flush();
			}
			gpu.releaseDiscarded();
			// Always present: JOGL swaps buffers even if the sketch didn't draw.
			gpu.present(border(), 0);

			if (sketch.exitCalled()) {
				sketch.dispose(); // also stops the animator
				if (gpu != null) {
					gpu.close();
					gpu = null;
				}
				sketch.exitActual();
			}
		}

		@Override
		public void reshape(GLAutoDrawable drawable, int x, int y, int w, int h) {
			if (gpu == null || onEventThread()) {
				return;
			}
			gpu.useThread();
			setSize((int) (w / scale()), (int) (h / scale()));
		}

		@Override
		public void dispose(GLAutoDrawable drawable) {
			if (gpu != null) {
				gpu.abandon();
				gpu = null;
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
