package com.github.micycle1.skia;

import static org.lwjgl.opengl.GL20C.*;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import io.github.humbleui.skija.DirectContext;
import processing.core.PApplet;
import processing.core.PGraphics;
import processing.core.PImage;
import processing.opengl.PGL;
import processing.opengl.PGraphicsOpenGL;
import processing.opengl.PShader;

/**
 * A GLSL shader that runs in the window of a Skia sketch. This replaces the parts of
 * PShader that need P2D or P3D and their OpenGL wrapper; {@link ShaderRunner} does the
 * drawing.
 */
class PShaderSkia extends PShader {

	/** Which kinds of shape it can draw. */
	final boolean forShapes, forImages;
	/** Changes whenever a uniform does. */
	int version;
	final Map<String, PImage> samplers = new LinkedHashMap<>();

	private final String[] rawVertexSource, rawFragmentSource;
	/** Uniforms to set when the shader is next used. */
	private final Map<String, Uniform> changed = new LinkedHashMap<>();
	private DirectContext compiledFor;
	/** Where uniforms and attributes are in the compiled program, or -1 for those it doesn't have. */
	private final Map<String, Integer> uniforms = new HashMap<>(), attributes = new HashMap<>();

	/** A value, which is an int[] or a float[], and how many numbers are in each element of it. */
	private record Uniform(Object value, int size, boolean matrix) {
	}

	private PShaderSkia(PApplet parent, String[] vertex, String[] fragment, int kind) {
		this.parent = parent;
		rawVertexSource = vertex;
		rawFragmentSource = fragment;
		forShapes = kind == POLY || kind == COLOR;
		forImages = kind == POLY || kind == TEXTURE;
		// The inherited type stays unset, as it makes PShader look for a PGraphicsOpenGL
	}

	/** Loads a shader, with Processing's own vertex shader if vertFilename is null. */
	static PShaderSkia load(PApplet parent, String fragFilename, String vertFilename) {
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
		return new PShaderSkia(parent, vertex, fragment, kind);
	}

	@Override
	public void set(String name, PImage image) {
		samplers.put(name, image);
		version++;
	}

	@Override
	protected void setUniformImpl(String name, int type, Object value) {
		// PShader's types are int, int[], float and float[], each with 1 to 4 numbers per
		// element, and then matrices. Their names aren't accessible from here.
		changed.put(name, new Uniform(value, type % 4 + 1, type >= 16));
		version++;
	}

	private void setUniforms() {
		changed.forEach((name, uniform) -> {
			int location = uniform(name);
			if (location < 0) {
				PGraphics.showWarning("The shader doesn't have a uniform called \"" + name
						+ "\" OR the uniform was removed during compilation because it was unused.");
			} else if (uniform.value instanceof int[]) {
				int[] v = (int[]) uniform.value;
				switch (uniform.size) {
					case 1 : glUniform1iv(location, v); break;
					case 2 : glUniform2iv(location, v); break;
					case 3 : glUniform3iv(location, v); break;
					default : glUniform4iv(location, v);
				}
			} else {
				float[] v = (float[]) uniform.value;
				if (uniform.matrix) {
					switch (v.length) {
						case 4 : glUniformMatrix2fv(location, false, v); break;
						case 9 : glUniformMatrix3fv(location, false, v); break;
						default : glUniformMatrix4fv(location, false, v);
					}
				} else {
					switch (uniform.size) {
						case 1 : glUniform1fv(location, v); break;
						case 2 : glUniform2fv(location, v); break;
						case 3 : glUniform3fv(location, v); break;
						default : glUniform4fv(location, v);
					}
				}
			}
		});
		changed.clear();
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
		return uniforms.computeIfAbsent(name, n -> glGetUniformLocation(glProgram, n));
	}

	int attribute(String name) {
		return attributes.computeIfAbsent(name, n -> glGetAttribLocation(glProgram, n));
	}

	@Override
	public void bind() {
		init();
		glUseProgram(glProgram);
		bound = true;
		setUniforms();
	}

	@Override
	public void unbind() {
		glUseProgram(0);
		bound = false;
	}

	@Override
	public void init() {
		if (glProgram != 0) {
			return;
		}
		// Such as "4.60 - Build 32.0.101.7085" or "OpenGL ES GLSL ES 3.20"
		String language = glGetString(GL_SHADING_LANGUAGE_VERSION);
		String[] number = language.replaceFirst("^\\D*", "").split("\\D+");
		int glsl = Integer.parseInt(number[0]) * 100 + Integer.parseInt((number[1] + "0").substring(0, 2));
		String suffix = language.contains("ES") && glsl >= 200 ? " es" : "";
		glVertex = compile(GL_VERTEX_SHADER, "vertex", Preprocessor.vertex(rawVertexSource, glsl, suffix));
		glFragment = compile(GL_FRAGMENT_SHADER, "fragment", Preprocessor.fragment(rawFragmentSource, glsl, suffix));
		int program = glCreateProgram();
		glAttachShader(program, glVertex);
		glAttachShader(program, glFragment);
		glLinkProgram(program);
		glDeleteShader(glVertex); // once the program is deleted
		glDeleteShader(glFragment);
		if (glGetProgrami(program, GL_LINK_STATUS) == GL_FALSE) {
			String log = glGetProgramInfoLog(program);
			glDeleteProgram(program);
			PGraphics.showException("Cannot link shader program:\n" + log);
		}
		glProgram = program;
	}

	private static int compile(int type, String name, String[] source) {
		int shader = glCreateShader(type);
		glShaderSource(shader, PApplet.join(source, "\n"));
		glCompileShader(shader);
		if (glGetShaderi(shader, GL_COMPILE_STATUS) == GL_FALSE) {
			String log = glGetShaderInfoLog(shader);
			glDeleteShader(shader);
			PGraphics.showException("Cannot compile " + name + " shader:\n" + log);
		}
		return shader;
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
