package com.vidacruz.clinical.contract;

import com.vidacruz.clinical.domain.ports.EmbeddingProvider;

import reactor.core.publisher.Mono;

/**
 * Test embedding whose text is its own recipe, so text-in stores can be driven with exact vectors: {@code "axis 3"} is
 * the unit vector on axis 3, {@code "axis 0 lean 1 0.3"} adds 0.3 on axis 1, and {@code "zero"} is the zero vector.
 * Any other text maps to axis 0.
 */
public final class AxisTextEmbeddings implements EmbeddingProvider {

	private final int dimensions;

	public AxisTextEmbeddings(int dimensions) {
		this.dimensions = dimensions;
	}

	public static String axis(int axis) {
		return "axis " + axis;
	}

	public static String axis(int axis, int leanAxis, float lean) {
		return "axis " + axis + " lean " + leanAxis + " " + lean;
	}

	public static String zero() {
		return "zero";
	}

	/** The vector a text stands for. */
	public float[] vector(String text) {
		float[] vector = new float[dimensions];
		String[] parts = text.split(" ");
		if (parts[0].equals("zero")) {
			return vector;
		}
		vector[parts[0].equals("axis") ? Integer.parseInt(parts[1]) : 0] = 1f;
		if (parts.length == 5 && parts[2].equals("lean")) {
			vector[Integer.parseInt(parts[3])] = Float.parseFloat(parts[4]);
		}
		return vector;
	}

	@Override
	public Mono<float[]> embed(String text) {
		return Mono.fromSupplier(() -> vector(text));
	}

}
