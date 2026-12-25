package com.github.micycle1.skia;

import java.lang.ref.WeakReference;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import com.jogamp.common.nio.Buffers;
import com.jogamp.opengl.GL;
import com.jogamp.opengl.GL2ES2;
import com.jogamp.opengl.GL2ES3;
import com.jogamp.opengl.GL2GL3;
import com.jogamp.opengl.GLContext;

import io.github.humbleui.skija.BackendRenderTarget;
import io.github.humbleui.skija.BackendTexture;
import io.github.humbleui.skija.BlendMode;
import io.github.humbleui.skija.ColorSpace;
import io.github.humbleui.skija.ColorType;
import io.github.humbleui.skija.DirectContext;
import io.github.humbleui.skija.FilterTileMode;
import io.github.humbleui.skija.FramebufferFormat;
import io.github.humbleui.skija.GLTextureInfo;
import io.github.humbleui.skija.Image;
import io.github.humbleui.skija.Matrix33;
import io.github.humbleui.skija.Paint;
import io.github.humbleui.skija.RuntimeEffect;
import io.github.humbleui.skija.SamplingMode;
import io.github.humbleui.skija.Shader;
import io.github.humbleui.skija.Surface;
import io.github.humbleui.skija.SurfaceOrigin;
import io.github.humbleui.types.Rect;
import processing.core.PApplet;
import processing.core.PGraphics;
import processing.core.PImage;
import processing.core.PMatrix2D;

/**
 * Runs GLSL shaders with the OpenGL context that Skia draws with. A shader is run
 * over a rectangle of an image as large as the canvas, so that gl_FragCoord is as
 * expected, and Skia then paints with that image.
 */
class ShaderRunner {

	/**
	 * What to run a shader over, and with.
	 *
	 * @param matrix from the coordinates of the area to pixels
	 * @param area   a rectangle, or null for the whole canvas
	 * @param uv     texture coordinates of the area's left, top, right and bottom
	 * @param image  the image being drawn, or null for a shape
	 * @param color  the fill or tint
	 * @param wrap   how to read images outside their edges, as an OpenGL constant
	 * @param opaque whether to ignore the transparency of the result
	 */
	record Pass(PShaderSkia shader, PMatrix2D matrix, Rect area, float[] uv, PImage image, int color, int wrap, boolean opaque) {

		Pass overWholeCanvas() {
			return new Pass(shader, new PMatrix2D(), null, uv, image, color, wrap, opaque);
		}
	}

	/** Vertices, and the pixels they cover as left, bottom, width and height from the lower left. */
	private record Quad(float[] corners, int[] region) {
	}

	/** The last result that depended only on position, for any more shapes that would get the same. */
	private record Shared(PShaderSkia shader, int version, int color, int width, int height, boolean complete, Image image) {
	}

	/** A texture for a shader to read. Skia's are stored bottom row first, as P2D's are, unlike images. */
	private record Texture(int id, int width, int height, boolean bottomUp, boolean temporary) {
	}

	private record CachedTexture(Image source, Texture texture) {
	}

	/** An OpenGL object to delete once its owner is garbage. */
	private record Owned(WeakReference<?> owner, int texture, int program) {
	}

	/** Four corners, each with x, y, z, w, r, g, b, a, u and v. */
	private static final int VERTEX_SIZE = 10;

	private static final float[] IDENTITY = { 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1 };

	private static RuntimeEffect unpremultiply;

	private final DirectContext context;
	private final GL2ES3 gl;
	private final int[] id = new int[1];
	private final int vertexArray, vertexBuffer, framebuffer;
	private final float maxAnisotropy;
	private final Map<PImage, CachedTexture> imageTextures = new WeakHashMap<>();
	private final List<Owned> owned = new ArrayList<>();
	private Shared shared;
	private final FloatBuffer vertices = Buffers.newDirectFloatBuffer(4 * VERTEX_SIZE);

	ShaderRunner(DirectContext context) {
		this.context = context;
		gl = GLContext.getCurrentGL().getGL2ES3();
		gl.glGenVertexArrays(1, id, 0);
		vertexArray = id[0];
		gl.glGenBuffers(1, id, 0);
		vertexBuffer = id[0];
		gl.glGenFramebuffers(1, id, 0);
		framebuffer = id[0];
		float[] max = { 1 };
		if (gl.isExtensionAvailable("GL_EXT_texture_filter_anisotropic")) {
			gl.glGetFloatv(GL.GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, max, 0);
		}
		maxAnisotropy = max[0];
	}

	/** Releases what Skia holds, before its context is closed. */
	void close() {
		if (shared != null) {
			shared.image.close();
			shared = null;
		}
	}

	/** Compiles the shader if necessary. */
	private void prepare(PShaderSkia shader) {
		if (!shader.isCompiledFor(context)) {
			shader.use(context);
			shader.unbind();
			owned.add(new Owned(new WeakReference<>(shader), 0, shader.glProgram));
			context.resetGLAll();
		}
	}

	/**
	 * Runs a shader for something about to be drawn, and returns the result as paint
	 * that lines up with it, or null if it can't be seen.
	 */
	Shader paint(PGraphicsSkia g, Pass pass) {
		PShaderSkia shader = pass.shader;
		prepare(shader);
		if (pass.image != null || !shader.samplers.isEmpty() || shader.attribute("texCoord") >= 0 || shader.uniform("ppixels") >= 0) {
			try (Image result = run(g, pass)) {
				return result == null ? null : inPlace(result, pass.matrix);
			}
		}
		boolean again = shared != null && shared.shader == shader && shared.version == shader.version && shared.color == pass.color
				&& shared.width == g.pixelWidth && shared.height == g.pixelHeight;
		if (!again || !shared.complete) {
			// Once a second shape wants the same, do the whole canvas
			Image result = run(g, again ? pass.overWholeCanvas() : pass);
			if (result == null) {
				return null;
			}
			close();
			shared = new Shared(shader, shader.version, pass.color, g.pixelWidth, g.pixelHeight, again, result);
		}
		return inPlace(shared.image, pass.matrix);
	}

	/** Paint for a canvas-sized image that undoes the transformation, or null if that is impossible. */
	private static Shader inPlace(Image image, PMatrix2D matrix) {
		PMatrix2D m = new PMatrix2D(matrix);
		return m.invert() ? image.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, SamplingMode.DEFAULT,
				new Matrix33(m.m00, m.m01, m.m02, m.m10, m.m11, m.m12, 0, 0, 1)) : null;
	}

	/** Places the area on a canvas of the given size, or returns null if it can't be seen. */
	private static Quad place(Pass pass, int width, int height) {
		PMatrix2D m = pass.matrix;
		float x = 0, y = 0, w = width, h = height, marginX = 0, marginY = 0;
		if (pass.area != null) {
			x = pass.area.getLeft();
			y = pass.area.getTop();
			w = Math.max(pass.area.getWidth(), 1e-6f);
			h = Math.max(pass.area.getHeight(), 1e-6f);
			// Go a little further, since pixels on the edge are partly covered
			marginX = 2 / PApplet.mag(m.m00, m.m10);
			marginY = 2 / PApplet.mag(m.m01, m.m11);
			if (m.determinant() == 0 || Float.isInfinite(marginX) || Float.isInfinite(marginY)) {
				return null;
			}
		}
		float[] corners = new float[4 * VERTEX_SIZE];
		float left = width, top = height, right = 0, bottom = 0;
		for (int i = 0; i < 4; i++) {
			float px = i % 2 == 0 ? x - marginX : x + w + marginX, py = i / 2 == 0 ? y - marginY : y + h + marginY;
			float dx = m.multX(px, py), dy = m.multY(px, py);
			left = Math.min(left, dx);
			right = Math.max(right, dx);
			top = Math.min(top, dy);
			bottom = Math.max(bottom, dy);
			int o = i * VERTEX_SIZE;
			corners[o] = 2 * dx / width - 1;
			corners[o + 1] = 1 - 2 * dy / height;
			corners[o + 3] = 1;
			corners[o + 4] = (pass.color >> 16 & 0xFF) / 255f;
			corners[o + 5] = (pass.color >> 8 & 0xFF) / 255f;
			corners[o + 6] = (pass.color & 0xFF) / 255f;
			corners[o + 7] = (pass.color >>> 24) / 255f;
			corners[o + 8] = PApplet.map(px, x, x + w, pass.uv[0], pass.uv[2]);
			corners[o + 9] = PApplet.map(py, y, y + h, pass.uv[1], pass.uv[3]);
		}
		int x1 = Math.max(0, PApplet.floor(left)), x2 = Math.min(width, PApplet.ceil(right));
		int y1 = Math.max(0, PApplet.floor(top)), y2 = Math.min(height, PApplet.ceil(bottom));
		return x1 >= x2 || y1 >= y2 ? null : new Quad(corners, new int[] { x1, height - y2, x2 - x1, y2 - y1 });
	}

	/** Runs a shader and returns the result, as large as the canvas, or null if the area can't be seen. */
	Image run(PGraphicsSkia g, Pass pass) {
		int w = g.pixelWidth, h = g.pixelHeight;
		Quad quad = place(pass, w, h);
		if (quad == null) {
			return null;
		}
		PShaderSkia shader = pass.shader;
		prepare(shader);
		// Everything that needs Skia comes first, since it keeps track of the OpenGL state
		Texture mainTexture = pass.image == null ? null : fromImage(pass.image, g);
		Texture previousTexture = shader.uniform("ppixels") < 0 ? null : fromSkia(g.previousFrame());
		List<Texture> textures = new ArrayList<>();
		for (PImage image : shader.samplers.values()) {
			textures.add(image == null ? null : fromImage(image, g));
		}

		int result = createTexture(w, h, null);
		gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, framebuffer);
		gl.glFramebufferTexture2D(GL.GL_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0, GL.GL_TEXTURE_2D, result, 0);
		gl.glViewport(0, 0, w, h);
		gl.glDisable(GL.GL_STENCIL_TEST);
		gl.glDisable(GL.GL_DEPTH_TEST);
		gl.glDisable(GL.GL_CULL_FACE);
		if (gl.isGL2GL3()) {
			gl.glDisable(GL2GL3.GL_FRAMEBUFFER_SRGB);
		}
		gl.glEnable(GL.GL_SCISSOR_TEST);
		gl.glScissor(quad.region[0], quad.region[1], quad.region[2], quad.region[3]);
		gl.glColorMask(true, true, true, true);
		gl.glClearColor(0, 0, 0, pass.opaque ? 1 : 0);
		gl.glClear(GL.GL_COLOR_BUFFER_BIT);
		if (pass.opaque) {
			gl.glDisable(GL.GL_BLEND);
			gl.glColorMask(true, true, true, false);
		} else {
			// Shaders give colors that aren't multiplied by their alpha, but Skia wants them to be
			gl.glEnable(GL.GL_BLEND);
			gl.glBlendEquation(GL.GL_FUNC_ADD);
			gl.glBlendFuncSeparate(GL.GL_SRC_ALPHA, GL.GL_ZERO, GL.GL_ONE, GL.GL_ZERO);
		}

		gl.glBindVertexArray(vertexArray);
		shader.use(context);
		for (String name : new String[] { "transform", "transformMatrix", "modelview", "modelviewMatrix", "projection",
				"projectionMatrix" }) {
			setMatrix(shader, name, IDENTITY);
		}
		gl.glUniform2f(shader.uniform("resolution"), w, h);
		gl.glUniform4f(shader.uniform("viewport"), 0, 0, w, h);

		int unit = 0;
		int location = shader.uniform("texture");
		if (location < 0) {
			location = shader.uniform("texMap");
		}
		if (mainTexture != null) {
			bind(mainTexture, unit++, location, mainTexture.bottomUp ? GL.GL_CLAMP_TO_EDGE : pass.wrap);
			gl.glUniform2f(shader.uniform("texOffset"), 1f / mainTexture.width, 1f / mainTexture.height);
		}
		float[] texMatrix = IDENTITY.clone();
		if (mainTexture != null && mainTexture.bottomUp) {
			texMatrix[5] = -1;
			texMatrix[13] = 1;
		}
		setMatrix(shader, "texMatrix", texMatrix);
		if (previousTexture != null) {
			bind(previousTexture, unit++, shader.uniform("ppixels"), GL.GL_CLAMP_TO_EDGE);
		}
		int i = 0;
		for (String name : shader.samplers.keySet()) {
			Texture texture = textures.get(i++);
			location = shader.uniform(name);
			if (location < 0) {
				PGraphics.showWarning("The shader doesn't have a uniform called \"" + name
						+ "\" OR the uniform was removed during compilation because it was unused.");
			} else if (texture != null) {
				bind(texture, unit++, location, pass.wrap);
			}
		}

		gl.glBindBuffer(GL.GL_ARRAY_BUFFER, vertexBuffer);
		vertices.clear();
		vertices.put(quad.corners).flip();
		gl.glBufferData(GL.GL_ARRAY_BUFFER, quad.corners.length * 4L, vertices, GL2ES2.GL_STREAM_DRAW);
		setAttribute(shader, "vertex", 4, 0);
		setAttribute(shader, "position", 4, 0);
		setAttribute(shader, "color", 4, 4);
		setAttribute(shader, "texCoord", 2, 8);
		gl.glDrawArrays(GL.GL_TRIANGLE_STRIP, 0, 4);

		for (String name : new String[] { "vertex", "position", "color", "texCoord" }) {
			int attribute = shader.attribute(name);
			if (attribute >= 0) {
				gl.glDisableVertexAttribArray(attribute);
			}
		}
		shader.unbind();
		gl.glBindVertexArray(0);
		gl.glFramebufferTexture2D(GL.GL_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0, GL.GL_TEXTURE_2D, 0, 0);
		textures.add(mainTexture);
		textures.add(previousTexture);
		for (Texture texture : textures) {
			if (texture != null && texture.temporary) {
				deleteTexture(texture.id);
			}
		}
		context.resetGLAll();
		return Image.adoptTextureFrom(context,
				BackendTexture.makeGL(w, h, false, new GLTextureInfo(GL.GL_TEXTURE_2D, result, GL.GL_RGBA8)), SurfaceOrigin.BOTTOM_LEFT,
				ColorType.RGBA_8888);
	}

	/** Deletes what belonged to images and shaders that are now garbage. */
	void deleteDiscarded() {
		boolean any = owned.removeIf(o -> {
			if (o.owner.get() != null) {
				return false;
			}
			if (o.texture != 0) {
				deleteTexture(o.texture);
			}
			if (o.program != 0) {
				gl.glDeleteProgram(o.program);
			}
			return true;
		});
		if (any) {
			context.resetGLAll();
		}
	}

	private void setMatrix(PShaderSkia shader, String name, float[] matrix) {
		gl.glUniformMatrix4fv(shader.uniform(name), 1, false, matrix, 0);
	}

	private void setAttribute(PShaderSkia shader, String name, int size, int offset) {
		int location = shader.attribute(name);
		if (location >= 0) {
			gl.glEnableVertexAttribArray(location);
			gl.glVertexAttribPointer(location, size, GL.GL_FLOAT, false, VERTEX_SIZE * 4, offset * 4L);
		}
	}

	private void bind(Texture texture, int unit, int location, int wrap) {
		gl.glActiveTexture(GL.GL_TEXTURE0 + unit);
		gl.glBindTexture(GL.GL_TEXTURE_2D, texture.id);
		if (gl.isGL3ES3()) {
			gl.getGL3ES3().glBindSampler(unit, 0); // Skia's would override the settings below
		}
		gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_S, wrap);
		gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_T, wrap);
		gl.glUniform1i(location, unit);
	}

	private void deleteTexture(int texture) {
		id[0] = texture;
		gl.glDeleteTextures(1, id, 0);
	}

	private int createTexture(int w, int h, IntBuffer argb) {
		gl.glGenTextures(1, id, 0);
		int texture = id[0];
		gl.glActiveTexture(GL.GL_TEXTURE0);
		gl.glBindTexture(GL.GL_TEXTURE_2D, texture);
		gl.glBindBuffer(GL2ES3.GL_PIXEL_UNPACK_BUFFER, 0);
		gl.glPixelStorei(GL.GL_UNPACK_ALIGNMENT, 4);
		gl.glPixelStorei(GL2ES2.GL_UNPACK_ROW_LENGTH, 0);
		gl.glPixelStorei(GL2ES2.GL_UNPACK_SKIP_ROWS, 0);
		gl.glPixelStorei(GL2ES2.GL_UNPACK_SKIP_PIXELS, 0);
		if (argb == null) {
			gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_RGBA8, w, h, 0, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, null);
		} else {
			gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_RGBA8, w, h, 0, GL.GL_BGRA, GL2GL3.GL_UNSIGNED_INT_8_8_8_8_REV, argb);
		}
		if (argb != null) {
			// As P2D does for images
			gl.glGenerateMipmap(GL.GL_TEXTURE_2D);
			if (maxAnisotropy > 1) {
				gl.glTexParameterf(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MAX_ANISOTROPY_EXT, maxAnisotropy);
			}
		}
		gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MIN_FILTER, argb == null ? GL.GL_LINEAR : GL.GL_LINEAR_MIPMAP_LINEAR);
		gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MAG_FILTER, GL.GL_LINEAR);
		return texture;
	}

	private Texture fromImage(PImage image, PGraphicsSkia g) {
		Image snapshot = g.snapshotOf(image);
		if (snapshot != null) {
			try (snapshot) {
				return fromSkia(snapshot);
			}
		}
		Image source = g.toSkia(image); // a different one whenever the pixels have changed
		CachedTexture cached = imageTextures.get(image);
		if (cached != null && cached.source == source) {
			return cached.texture;
		}
		if (cached != null) {
			int old = cached.texture.id;
			owned.removeIf(o -> o.texture == old);
			deleteTexture(old);
		}
		Texture texture = new Texture(createTexture(image.pixelWidth, image.pixelHeight, Buffers.newDirectIntBuffer(PGraphicsSkia.argb(image))),
				image.pixelWidth, image.pixelHeight, false, false);
		imageTextures.put(image, new CachedTexture(source, texture));
		owned.add(new Owned(new WeakReference<>(image), texture.id, 0));
		context.resetGLAll();
		return texture;
	}

	/** Copies a Skia image to a texture, with colors that aren't multiplied by their alpha. */
	private Texture fromSkia(Image image) {
		int w = image.getWidth(), h = image.getHeight();
		int texture = createTexture(w, h, null);
		gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, framebuffer);
		gl.glFramebufferTexture2D(GL.GL_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0, GL.GL_TEXTURE_2D, texture, 0);
		context.resetGLAll();
		if (unpremultiply == null) {
			unpremultiply = RuntimeEffect.makeForShader("uniform shader image; half4 main(float2 p) { return unpremul(image.eval(p)); }");
		}
		try (BackendRenderTarget target = BackendRenderTarget.makeGL(w, h, 0, 0, framebuffer, FramebufferFormat.GR_GL_RGBA8);
				Surface surface = Surface.wrapBackendRenderTarget(context, target, SurfaceOrigin.BOTTOM_LEFT, ColorType.RGBA_8888,
						ColorSpace.getSRGB());
				Shader source = image.makeShader();
				Shader shader = unpremultiply.makeShader(null, new Shader[] { source });
				Paint paint = new Paint().setShader(shader).setBlendMode(BlendMode.SRC)) {
			surface.getCanvas().drawPaint(paint);
			context.flushAndSubmit(surface);
		}
		context.resetGLAll();
		return new Texture(texture, w, h, true, true);
	}
}
