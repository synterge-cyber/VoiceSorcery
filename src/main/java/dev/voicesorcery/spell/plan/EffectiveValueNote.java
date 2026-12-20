package dev.voicesorcery.spell.plan;

import java.util.Objects;

/**
 * Visible note recorded when a technical ceiling changed a resolved value
 * (for example a lowered {@code limits.maxEffectRadius}). Never silently
 * shortens a spell without reporting requested and effective values.
 */
public record EffectiveValueNote(
		String parameter,
		double requested,
		double effective,
		String reason
) {
	public EffectiveValueNote {
		parameter = Objects.requireNonNullElse(parameter, "");
		reason = Objects.requireNonNullElse(reason, "technical_limit");
	}

	public String describe() {
		return parameter + ": requested " + format(requested) + ", effective " + format(effective)
				+ " (" + reason + ")";
	}

	private static String format(double value) {
		if (value == Math.rint(value) && Math.abs(value) < 1.0E15) {
			return String.valueOf((long) value);
		}
		return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
	}
}
