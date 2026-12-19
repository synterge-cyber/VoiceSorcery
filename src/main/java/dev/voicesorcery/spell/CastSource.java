package dev.voicesorcery.spell;

/** Input source that began a cast. Sent by the client; the server owns any tuning. */
public enum CastSource {
	KEYBOARD,
	VOICE;

	public static CastSource fromBoolean(boolean voice) {
		return voice ? VOICE : KEYBOARD;
	}

	public static CastSource fromNullable(CastSource source) {
		return source == null ? KEYBOARD : source;
	}
}
