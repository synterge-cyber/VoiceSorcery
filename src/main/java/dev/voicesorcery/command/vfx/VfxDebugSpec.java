package dev.voicesorcery.command.vfx;

import java.util.Locale;

import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.network.FormVisualS2C;

import org.jetbrains.annotations.Nullable;

/**
 * Parsed, defensively clamped arguments for the {@code /voicesorcery vfx}
 * debug command. Pure Java so parsing and bounds can be unit-tested without a
 * running server. Optional trailing arguments may appear in any order:
 * {@code [modifier] [radius=<blocks>] [range=<blocks>] [weight=<n>]}.
 */
public record VfxDebugSpec(
		String form,
		String effect,
		@Nullable String modifier,
		double radius,
		double range,
		int weight,
		boolean triggerPreview
) {
	/** Compatibility constructor for callers that do not request trigger preview. */
	public VfxDebugSpec(String form, String effect, @Nullable String modifier,
			double radius, double range, int weight) {
		this(form, effect, modifier, radius, range, weight, false);
	}
	public static final double DEFAULT_RADIUS = 2.0;
	public static final double DEFAULT_RANGE = 12.0;
	public static final int DEFAULT_WEIGHT = 2;
	public static final double MAX_EXTENT = Math.min(
			ServerConfig.HARD_MAX_TECHNICAL_EFFECT_RADIUS, FormVisualS2C.MAX_RADIUS);

	public VfxDebugSpec {
		form = VfxDebugRegistry.normalizeId(form);
		effect = VfxDebugRegistry.normalizeId(effect);
		modifier = modifier == null || modifier.isBlank() ? null : VfxDebugRegistry.normalizeId(modifier);
		radius = clampFinite(radius, 0.0, MAX_EXTENT);
		range = clampFinite(range, 0.0, MAX_EXTENT);
		weight = Math.max(0, Math.min(FormVisualS2C.MAX_WEIGHT, weight));
	}

	/** Resolved-plan-style visual magnitude fallback for debug previews (potency 1.0). */
	public double visualMagnitude() {
		double extent = Math.max(radius, range);
		return 1.0 + extent * 0.35 + 0.25;
	}

	public static ParseResult parse(@Nullable String form, @Nullable String effect, @Nullable String rawArgs) {
		String normalizedForm = VfxDebugRegistry.normalizeId(form);
		String normalizedEffect = VfxDebugRegistry.normalizeId(effect);
		if (normalizedForm.isEmpty()) {
			return ParseResult.failure("Missing VFX form");
		}
		if (normalizedEffect.isEmpty()) {
			return ParseResult.failure("Missing VFX effect");
		}
		String modifier = null;
		boolean triggerPreview = false;
		double radius = DEFAULT_RADIUS;
		double range = DEFAULT_RANGE;
		double weightValue = DEFAULT_WEIGHT;
		if (rawArgs != null) {
			String trimmed = rawArgs.trim();
			if (!trimmed.isEmpty()) {
				String[] tokens = trimmed.split("\\s+");
				for (String token : tokens) {
					if (token.isEmpty()) {
						continue;
					}
					int equals = token.indexOf('=');
					if (equals >= 0) {
						String key = token.substring(0, equals).trim().toLowerCase(Locale.ROOT);
						String value = token.substring(equals + 1).trim();
						if (key.isEmpty() || value.isEmpty()) {
							return ParseResult.failure("Invalid VFX option: " + token
									+ " (expected radius=<blocks>, range=<blocks>, or weight=<n>)");
						}
						double parsed;
						try {
							parsed = Double.parseDouble(value);
						} catch (NumberFormatException exception) {
							return ParseResult.failure("Invalid numeric value for " + key + ": " + value);
						}
						if (!Double.isFinite(parsed)) {
							return ParseResult.failure("Non-finite value for " + key + ": " + value);
						}
						switch (key) {
							case "radius" -> radius = parsed;
							case "range" -> range = parsed;
							case "weight" -> weightValue = parsed;
							default -> {
								return ParseResult.failure("Unknown VFX option: " + key
										+ " (expected radius, range, or weight)");
							}
						}
					} else {
						String tokenId = VfxDebugRegistry.normalizeId(token);
						if ("trigger".equals(tokenId) || "pulse".equals(tokenId)) {
							triggerPreview = true;
							continue;
						}
						if (modifier != null) {
							return ParseResult.failure("Unexpected VFX argument: " + token);
						}
						modifier = tokenId;
						if (modifier.isEmpty()) {
							return ParseResult.failure("Invalid VFX modifier: " + token);
						}
					}
				}
			}
		}
		int weight = (int) Math.round(Math.max(0.0, weightValue));
		weight = Math.max(0, Math.min(FormVisualS2C.MAX_WEIGHT, weight));
		return ParseResult.success(new VfxDebugSpec(normalizedForm, normalizedEffect, modifier,
				radius, range, weight, triggerPreview));
	}

	private static double clampFinite(double value, double min, double max) {
		if (!Double.isFinite(value)) {
			return min;
		}
		return Math.max(min, Math.min(max, value));
	}

	public record ParseResult(@Nullable VfxDebugSpec spec, @Nullable String error) {
		public static ParseResult success(VfxDebugSpec spec) {
			return new ParseResult(spec, null);
		}

		public static ParseResult failure(String error) {
			return new ParseResult(null, error == null ? "Invalid VFX debug arguments" : error);
		}

		public boolean success() {
			return spec != null;
		}
	}
}
