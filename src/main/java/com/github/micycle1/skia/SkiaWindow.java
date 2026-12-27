package com.github.micycle1.skia;

import processing.core.PSurface;

/** A window that {@link PGraphicsSkia} can draw in with the GPU. */
interface SkiaWindow extends PSurface {

	/** What to draw on, or null until the window has an OpenGL context. */
	GpuTarget gpu();
}
