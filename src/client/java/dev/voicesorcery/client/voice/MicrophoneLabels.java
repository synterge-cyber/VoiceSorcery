package dev.voicesorcery.client.voice;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Pure display-label cleanup and disambiguation helpers for microphone devices. */
public final class MicrophoneLabels {
	private static final String[] JAVA_SOUND_SUFFIXES = {
			" Direct Audio Device",
			" Target Data Line",
			" Capture Driver",
			" Capture Device",
			" Capture Mixer",
			" Mixer"
	};

	private MicrophoneLabels() {
	}

	/**
	 * Removes a framework prefix such as {@code "OpenAL Soft on "} from an
	 * OpenAL capture specifier for display. The raw specifier stays the ID.
	 */
	public static String openAlDisplayName(String raw) {
		if (raw == null) {
			return "";
		}
		String value = raw.trim();
		if (value.isEmpty()) {
			return "";
		}
		String lower = value.toLowerCase(Locale.ROOT);
		for (String prefix : new String[] { "openal soft on ", "openal on " }) {
			if (lower.startsWith(prefix)) {
				String stripped = value.substring(prefix.length()).trim();
				return stripped.isEmpty() ? value : stripped;
			}
		}
		return value;
	}

	/**
	 * Conservatively cleans obvious Java Sound backend suffixes for display.
	 * Java Sound has no portable friendly-name API, so the remaining name is
	 * still just the best readable form of the mixer name.
	 */
	public static String javaSoundDisplayName(String raw) {
		if (raw == null) {
			return "";
		}
		String value = collapseWhitespace(raw.trim());
		if (value.isEmpty()) {
			return "";
		}
		boolean changed = true;
		while (changed) {
			changed = false;
			String lower = value.toLowerCase(Locale.ROOT);
			for (String suffix : JAVA_SOUND_SUFFIXES) {
				if (lower.endsWith(suffix.toLowerCase(Locale.ROOT))) {
					String without = value.substring(0, value.length() - suffix.length()).trim();
					if (!without.isEmpty()) {
						value = collapseWhitespace(without);
						changed = true;
					}
					break;
				}
			}
		}
		return value.isEmpty() ? collapseWhitespace(raw.trim()) : value;
	}

	public static String displayNameFor(String backendId, String raw) {
		if (MicrophoneService.BACKEND_OPENAL.equalsIgnoreCase(backendId)) {
			String cleaned = openAlDisplayName(raw);
			return cleaned.isEmpty() ? String.valueOf(raw) : cleaned;
		}
		String cleaned = javaSoundDisplayName(raw);
		return cleaned.isEmpty() ? String.valueOf(raw) : cleaned;
	}

	/**
	 * Preserves backend order while dropping duplicate IDs and adding numeric
	 * suffixes when two devices clean to the same display label.
	 */
	public static List<MicrophoneDevice> disambiguate(List<MicrophoneDevice> devices) {
		if (devices == null || devices.isEmpty()) {
			return List.of();
		}
		Set<String> seenIds = new HashSet<>();
		Map<String, Integer> baseCounts = new LinkedHashMap<>();
		Set<String> usedLabels = new HashSet<>();
		List<MicrophoneDevice> result = new ArrayList<>();
		for (MicrophoneDevice device : devices) {
			if (device == null || device.id().isBlank() || !seenIds.add(device.id())) {
				continue;
			}
			String base = device.displayName().isBlank() ? device.id() : device.displayName();
			String label = base;
			if (usedLabels.contains(label)) {
				int next = baseCounts.getOrDefault(base, 1) + 1;
				do {
					label = base + " (" + next + ")";
					next++;
				} while (usedLabels.contains(label));
				baseCounts.put(base, next - 1);
			} else {
				baseCounts.putIfAbsent(base, 1);
			}
			usedLabels.add(label);
			result.add(new MicrophoneDevice(device.id(), label, device.detail(), device.isDefault()));
		}
		return List.copyOf(result);
	}

	private static String collapseWhitespace(String value) {
		if (value == null) {
			return "";
		}
		StringBuilder builder = new StringBuilder(value.length());
		boolean lastSpace = false;
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			if (Character.isWhitespace(c)) {
				if (!lastSpace && !builder.isEmpty()) {
					builder.append(' ');
					lastSpace = true;
				}
			} else {
				builder.append(c);
				lastSpace = false;
			}
		}
		while (!builder.isEmpty() && builder.charAt(builder.length() - 1) == ' ') {
			builder.setLength(builder.length() - 1);
		}
		return builder.toString();
	}
}
