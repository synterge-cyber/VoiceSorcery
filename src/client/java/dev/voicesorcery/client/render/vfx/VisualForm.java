package dev.voicesorcery.client.render.vfx;

import java.util.Locale;

import org.jetbrains.annotations.Nullable;

/** The five form visuals supported by {@code FormVisualS2C}; Aura is unchanged. */
public enum VisualForm {
	SIGIL("sigil", true, false),
	ZONE("zone", true, false),
	SKYFALL("skyfall", true, false),
	BEAM("beam", false, true),
	CONE("cone", false, true),
	DETONATE("detonate", false, true);

	private final String id;
	private final boolean persistent;
	private final boolean shortLived;

	VisualForm(String id, boolean persistent, boolean shortLived) {
		this.id = id;
		this.persistent = persistent;
		this.shortLived = shortLived;
	}

	public String id() {
		return id;
	}

	public boolean persistent() {
		return persistent;
	}

	public boolean shortLived() {
		return shortLived;
	}

	public static @Nullable VisualForm fromName(@Nullable String raw) {
		if (raw == null) {
			return null;
		}
		String value = raw.trim().toLowerCase(Locale.ROOT);
		int colon = value.indexOf(':');
		if (colon >= 0) {
			value = value.substring(colon + 1);
		}
		return switch (value) {
			case "sigil" -> SIGIL;
			case "zone" -> ZONE;
			case "skyfall" -> SKYFALL;
			case "beam" -> BEAM;
			case "cone" -> CONE;
			case "detonate" -> DETONATE;
			default -> null;
		};
	}
}
