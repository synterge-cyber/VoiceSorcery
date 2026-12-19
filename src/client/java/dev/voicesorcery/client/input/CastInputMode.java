package dev.voicesorcery.client.input;

import net.minecraft.network.chat.Component;

/** Local casting input mode. Both modes use the same costs, timing and server rules. */
public enum CastInputMode {
	VOICE,
	KEYBOARD;

	public CastInputMode toggled() {
		return this == VOICE ? KEYBOARD : VOICE;
	}

	public Component label() {
		return Component.translatable(this == VOICE ? "voicesorcery.cast.mode.voice" : "voicesorcery.cast.mode.keyboard");
	}
}
