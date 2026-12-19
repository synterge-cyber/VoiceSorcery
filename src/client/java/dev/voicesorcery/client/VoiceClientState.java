package dev.voicesorcery.client;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import dev.voicesorcery.network.VoiceStateS2C;

import org.jetbrains.annotations.Nullable;

/** Latest owner-only server voice state: backend availability and spoken names. */
public final class VoiceClientState {
	private static volatile boolean known;
	private static volatile boolean available;
	private static volatile Map<UUID, String> aliases = Map.of();

	private VoiceClientState() {
	}

	public static void accept(VoiceStateS2C payload) {
		if (payload == null) {
			return;
		}
		Map<UUID, String> copy = new LinkedHashMap<>();
		for (VoiceStateS2C.AliasEntry entry : payload.aliases()) {
			if (entry.pageId() != null && entry.alias() != null && !entry.alias().isBlank()) {
				copy.put(entry.pageId(), entry.alias());
			}
		}
		aliases = Map.copyOf(copy);
		available = payload.available();
		known = true;
	}

	public static boolean known() {
		return known;
	}

	public static boolean available() {
		return available;
	}

	public static @Nullable String alias(UUID pageId) {
		return pageId == null ? null : aliases.get(pageId);
	}

	public static boolean hasAlias(UUID pageId) {
		return pageId != null && aliases.containsKey(pageId);
	}

	public static Map<UUID, String> aliases() {
		return aliases;
	}

	public static void clear() {
		known = false;
		available = false;
		aliases = Map.of();
	}
}
