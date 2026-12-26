package com.github.micycle1.skia;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import com.jogamp.opengl.GLContext;

import io.github.humbleui.skija.DirectContext;
import processing.core.PApplet;
import processing.core.PImage;
import processing.opengl.PGL;
import processing.opengl.PGraphicsOpenGL;
import processing.opengl.PShader;

/**
 * A GLSL shader that runs in the window of a Skia sketch. Compiling and setting
 * uniforms is left to PShader, which otherwise expects to belong to P2D or P3D;
 * {@link ShaderRunner} does the drawing.
 */
class PShaderSkia extends PShader {

	/** Which kinds of shape it can draw. */
	final boolean forShapes, forImages;
	/** Changes whenever a uniform does. */
	int version;
	final Map<String, PImage> samplers = new LinkedHashMap<>();

	private final String[] rawVertexSource, rawFragmentSource;
	private DirectContext compiledFor;
	/** Where uniforms and attributes are in the compiled program, or -1 for those it doesn't have. */
	private final Map<String, Integer> uniforms = new HashMap<>(), attributes = new HashMap<>();

	private PShaderSkia(PApplet parent, PGL pgl, String[] vertex, String[] fragment, int kind) {
		this.parent = parent;
		this.pgl = pgl;
		rawVertexSource = vertex;
		rawFragmentSource = fragment;
		forShapes = kind == POLY || kind == COLOR;
		forImages = kind == POLY || kind == TEXTURE;
		// The inherited type stays unset, as it makes PShader look for a PGraphicsOpenGL
	}

	/** Loads a shader, with Processing's own vertex shader if vertFilename is null. */
	static PShaderSkia load(PApplet parent, PGL pgl, String fragFilename, String vertFilename) {
		String[] fragment = parent.loadStrings(fragFilename);
		if (fragment == null) {
			return null; // already reported
		}
		int kind = getShaderType(fragment, POLY);
		String[] vertex;
		if (vertFilename == null) {
			String name = kind == COLOR ? "ColorVert" : "TexVert";
			vertex = PApplet.loadStrings(PGraphicsOpenGL.class.getResourceAsStream("/processing/opengl/shaders/" + name + ".glsl"));
		} else {
			vertex = parent.loadStrings(vertFilename);
			if (vertex == null) {
				return null;
			}
			kind = getShaderType(vertex, kind);
		}
		return new PShaderSkia(parent, pgl, vertex, fragment, kind);
	}

	@Override
	public void set(String name, PImage image) {
		samplers.put(name, image);
		version++;
	}

	@Override
	protected void setUniformImpl(String name, int type, Object value) {
		super.setUniformImpl(name, type, value);
		version++;
	}

	boolean isCompiledFor(DirectContext context) {
		return compiledFor == context;
	}

	/** Compiles the shader if needed, and makes it current with its uniforms set. */
	void use(DirectContext context) {
		if (compiledFor != context) {
			glProgram = 0;
			compiledFor = context;
			uniforms.clear();
			attributes.clear();
		}
		bind();
	}

	int uniform(String name) {
		return uniforms.computeIfAbsent(name, n -> pgl.getUniformLocation(glProgram, n));
	}

	int attribute(String name) {
		return attributes.computeIfAbsent(name, n -> pgl.getAttribLocation(glProgram, n));
	}

	@Override
	protected void create() {
		// As PJOGL does when it loads a shader, which isn't accessible from here
		GLContext gl = GLContext.getCurrent();
		// Such as "#version 460 core". JOGL 2.6 changed the type that getGLSLVersionNumber()
		// returns, so calling that would only work with the versions before or after.
		int glsl = Integer.parseInt(gl.getGLSLVersionString().replaceAll("\\D", ""));
		String suffix = gl.isGLESProfile() && glsl >= 200 ? " es" : "";
		vertexShaderSource = Preprocessor.vertex(rawVertexSource, glsl, suffix);
		fragmentShaderSource = Preprocessor.fragment(rawFragmentSource, glsl, suffix);
		glProgram = pgl.createProgram();
		glVertex = pgl.createShader(PGL.VERTEX_SHADER);
		glFragment = pgl.createShader(PGL.FRAGMENT_SHADER);
	}

	@Override
	protected boolean contextIsOutdated() {
		return false; // see use()
	}

	/** Reaches the static methods that update old GLSL to the version in use. */
	private abstract static class Preprocessor extends PGL {

		static String[] vertex(String[] source, int version, String suffix) {
			return preprocessVertexSource(source, version, suffix);
		}

		static String[] fragment(String[] source, int version, String suffix) {
			return preprocessFragmentSource(source, version, suffix);
		}
	}
}
