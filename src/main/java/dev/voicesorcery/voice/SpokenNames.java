package dev.voicesorcery.voice;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;

import org.jetbrains.annotations.Nullable;

/**
 * Server-authoritative rules for spoken page names. Display names are free
 * text; spoken names are one to three ordinary English words from the bundled
 * dictionary (plus the mod's own vocabulary). Recognition compares the
 * transcript to these normalized names exactly: no fuzzy matching.
 */
public final class SpokenNames {
	public static final int MAX_WORDS = 3;
	public static final int MAX_WORD_LENGTH = 24;
	public static final int MAX_LENGTH = 48;

	private static final Set<String> GAME_WORDS = Set.of(
			"flick", "ward", "blink", "ember", "gale", "rime", "shock", "rend", "split",
			"cinder", "flare", "gust", "updraft", "frostbite", "chill",
			"chain", "overload", "deep", "cut", "sunder",
			"beam", "cone", "quake", "pierce", "detonate", "aftershock", "concussion",
			"aether", "arcane", "sorcery", "grimoire", "cantrip", "attunement",
			"aura", "zone", "sigil", "skyfall", "volley", "vortex", "collapse", "crush",
			"master", "masters", "shout"
	);

	private static volatile @Nullable Set<String> dictionary;

	private SpokenNames() {
	}

	public record Validation(boolean valid, String normalized, String errorCode) {
		public static Validation ok(String normalized) {
			return new Validation(true, normalized, "");
		}

		public static Validation error(String errorCode) {
			return new Validation(false, "", errorCode);
		}
	}

	public static Validation validate(@Nullable String raw) {
		if (raw == null) {
			return Validation.error("empty");
		}
		String trimmed = raw.trim().toLowerCase(Locale.ROOT);
		if (trimmed.isEmpty()) {
			return Validation.error("empty");
		}
		if (trimmed.length() > MAX_LENGTH) {
			return Validation.error("too_long");
		}
		String[] words = trimmed.split("\\s+");
		if (words.length > MAX_WORDS) {
			return Validation.error("too_many_words");
		}
		Set<String> known = dictionary();
		for (String word : words) {
			if (word.isEmpty() || word.length() > MAX_WORD_LENGTH || !isAsciiLetters(word)) {
				return Validation.error("not_a_word");
			}
			if (!known.contains(word) && !GAME_WORDS.contains(word)) {
				return Validation.error("unknown_word");
			}
		}
		return Validation.ok(String.join(" ", words));
	}

	/** Lowercase, punctuation-free words used for exact transcript comparison. */
	public static String normalizeTranscript(@Nullable String transcript) {
		if (transcript == null) {
			return "";
		}
		StringBuilder builder = new StringBuilder(transcript.length());
		boolean pendingSpace = false;
		for (int i = 0; i < transcript.length(); i++) {
			char c = Character.toLowerCase(transcript.charAt(i));
			if (c >= 'a' && c <= 'z') {
				if (pendingSpace && builder.length() > 0) {
					builder.append(' ');
				}
				builder.append(c);
				pendingSpace = false;
			} else if (Character.isLetter(c)) {
				// Accented letters are not part of the ASCII command vocabulary.
				pendingSpace = true;
			} else {
				pendingSpace = true;
			}
		}
		return builder.toString();
	}

	/**
	 * Exact match against the player's currently castable spoken names.
	 * Returns null for no exact match; ambiguity cannot occur because aliases
	 * are unique per player, but a duplicate map value fails closed.
	 */
	public static @Nullable UUID matchExact(@Nullable String transcript, Map<String, UUID> aliases) {
		String normalized = normalizeTranscript(transcript);
		if (normalized.isEmpty() || aliases == null) {
			return null;
		}
		return aliases.get(normalized);
	}

	/** Returns the page already using this normalized spoken name, excluding {@code selfPageId}. */
	public static @Nullable UUID conflict(@Nullable String normalizedAlias,
			Map<UUID, String> aliases, @Nullable UUID selfPageId) {
		if (normalizedAlias == null || normalizedAlias.isEmpty() || aliases == null) {
			return null;
		}
		for (Map.Entry<UUID, String> entry : aliases.entrySet()) {
			if (selfPageId != null && selfPageId.equals(entry.getKey())) {
				continue;
			}
			Validation validation = validate(entry.getValue());
			String existing = validation.valid()
					? validation.normalized()
					: normalizeTranscript(entry.getValue());
			if (normalizedAlias.equals(existing)) {
				return entry.getKey();
			}
		}
		return null;
	}

	public static Map<String, UUID> byAlias(Map<UUID, String> pageAliases) {
		Map<String, UUID> result = new HashMap<>();
		if (pageAliases == null) {
			return result;
		}
		for (Map.Entry<UUID, String> entry : pageAliases.entrySet()) {
			Validation validation = validate(entry.getValue());
			if (validation.valid()) {
				result.put(validation.normalized(), entry.getKey());
			}
		}
		return result;
	}

	private static Set<String> dictionary() {
		Set<String> loaded = dictionary;
		if (loaded != null) {
			return loaded;
		}
		synchronized (SpokenNames.class) {
			if (dictionary != null) {
				return dictionary;
			}
			Set<String> words = new HashSet<>();
			try (InputStream input = SpokenNames.class.getResourceAsStream("/assets/voicesorcery/voice_words.txt")) {
				if (input == null) {
					VoiceSorcery.LOGGER.warn("Spoken-name dictionary resource is missing; only game words are allowed");
				} else {
					try (BufferedReader reader = new BufferedReader(
							new InputStreamReader(input, StandardCharsets.UTF_8))) {
						String line;
						while ((line = reader.readLine()) != null) {
							String word = line.trim().toLowerCase(Locale.ROOT);
							if (!word.isEmpty()) {
								words.add(word);
							}
						}
					}
				}
			} catch (IOException exception) {
				VoiceSorcery.LOGGER.warn("Could not read spoken-name dictionary: {}", exception.getMessage());
			}
			dictionary = Set.copyOf(words);
			return dictionary;
		}
	}

	private static boolean isAsciiLetters(String value) {
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			if (c < 'a' || c > 'z') {
				return false;
			}
		}
		return true;
	}
}
