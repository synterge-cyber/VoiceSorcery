package dev.voicesorcery.spell;

/** Authoritative cast lifecycle states sent to the owning client. */
public enum CastState {
	CHANNELING,
	DELAYED,
	COMPLETED,
	CANCELLED,
	REJECTED;

	public static CastState fromOrdinal(int ordinal) {
		CastState[] values = values();
		if (ordinal < 0 || ordinal >= values.length) {
			return REJECTED;
		}
		return values[ordinal];
	}
}
