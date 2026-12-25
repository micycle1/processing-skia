package com.github.micycle1.skia;

import io.github.humbleui.skija.FilterTileMode;
import io.github.humbleui.skija.GradientStyle;
import io.github.humbleui.skija.Shader;
import processing.core.PGraphics;
import processing.core.PShapeSVG;
import processing.data.XML;

/** An SVG shape whose gradients are drawn by Skia. */
public class PShapeSkia extends PShapeSVG {

	private Shader fillShader, strokeShader;

	public PShapeSkia(XML svg) {
		super(svg);
	}

	protected PShapeSkia(PShapeSVG parent, XML properties, boolean parseKids) {
		super(parent, properties, parseKids);
	}

	@Override
	protected PShapeSVG createShape(PShapeSVG parent, XML properties, boolean parseKids) {
		return new PShapeSkia(parent, properties, parseKids);
	}

	@Override
	protected void styles(PGraphics g) {
		super.styles(g);
		if (g instanceof PGraphicsSkia) {
			PGraphicsSkia skia = (PGraphicsSkia) g;
			if (fillGradient != null) {
				if (fillShader == null) {
					fillShader = makeShader(fillGradient);
				}
				skia.setFillShader(fillShader);
			}
			if (strokeGradient != null) {
				if (strokeShader == null) {
					strokeShader = makeShader(strokeGradient);
				}
				skia.setStrokeShader(strokeShader);
			}
		}
	}

	private Shader makeShader(Gradient gradient) {
		int[] colors = gradient.color.clone();
		for (int i = 0; i < colors.length; i++) {
			int alpha = Math.round((colors[i] >>> 24) * opacity);
			colors[i] = alpha << 24 | colors[i] & 0xFFFFFF;
		}
		if (colors.length == 1) {
			return Shader.makeColor(colors[0]);
		}
		// Coordinates already include the gradient's own transformation
		GradientStyle style = new GradientStyle(FilterTileMode.CLAMP, false, null);
		if (gradient instanceof LinearGradient) {
			LinearGradient g = (LinearGradient) gradient;
			return Shader.makeLinearGradient(g.x1, g.y1, g.x2, g.y2, colors, gradient.offset, style);
		}
		RadialGradient g = (RadialGradient) gradient;
		return Shader.makeRadialGradient(g.cx, g.cy, g.r, colors, gradient.offset, style);
	}
}
