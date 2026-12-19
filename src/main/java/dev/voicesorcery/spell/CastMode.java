package dev.voicesorcery.spell;

import java.util.Locale;

/** Server-authoritative cast-time mode: normal or Shout. */
public enum CastMode {
	NORMAL,
	SHOUT;

	public static CastMode fromNullable(CastMode mode) {
		return mode == null ? NORMAL : mode;
	}

	public static CastMode fromCode(String value) {
		if (value == null) {
			return NORMAL;
		}
		try {
			return CastMode.valueOf(value.trim().toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException exception) {
			return NORMAL;
		}
	}

	public static CastMode fromOrdinal(int ordinal) {
		CastMode[] values = values();
		return ordinal >= 0 && ordinal < values.length ? values[ordinal] : NORMAL;
	}

	public boolean isShout() {
		return this == SHOUT;
	}
}
