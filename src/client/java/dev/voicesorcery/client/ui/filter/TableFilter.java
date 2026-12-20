package dev.voicesorcery.client.ui.filter;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Pure query/tag matching model shared by the Codex and Grimoire tabs.
 * Search normalization is NFKC, root-locale lower-case, punctuation stripped
 * to separators, whitespace collapsed, and AND-matched across tokens.
 */
public final class TableFilter {
	public enum Kind {
		CODEX,
		GRIMOIRE
	}

	public record Item(
			boolean graph,
			boolean attuned,
			List<String> formTags,
			List<String> effectTags
	) {
		public Item {
			formTags = formTags == null ? List.of() : List.copyOf(formTags);
			effectTags = effectTags == null ? List.of() : List.copyOf(effectTags);
		}
	}

	private TableFilter() {
	}

	public static String normalize(String raw) {
		if (raw == null || raw.isEmpty()) {
			return "";
		}
		String folded = Normalizer.normalize(raw, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
		StringBuilder builder = new StringBuilder(folded.length());
		folded.codePoints().forEach(codePoint -> {
			if (Character.isLetterOrDigit(codePoint)) {
				builder.appendCodePoint(codePoint);
			} else if (!builder.isEmpty() && builder.charAt(builder.length() - 1) != ' ') {
				builder.append(' ');
			}
		});
		int end = builder.length();
		while (end > 0 && builder.charAt(end - 1) == ' ') {
			end--;
		}
		return builder.substring(0, end);
	}

	public static List<String> tokens(String query) {
		String normalized = normalize(query);
		if (normalized.isEmpty()) {
			return List.of();
		}
		return List.of(normalized.split(" "));
	}

	/** All non-empty query tokens must appear in the normalized searchable text. */
	public static boolean matchesQuery(String searchableText, String query) {
		List<String> queryTokens = tokens(query);
		if (queryTokens.isEmpty()) {
			return true;
		}
		String haystack = normalize(searchableText);
		for (String token : queryTokens) {
			if (!haystack.contains(token)) {
				return false;
			}
		}
		return true;
	}

	public static boolean matches(Kind kind, String searchableText, Item item, String query,
			String formTag, String effectTag, String modeFilter) {
		Kind resolvedKind = kind == null ? Kind.CODEX : kind;
		Item resolvedItem = item == null ? new Item(false, false, List.of(), List.of()) : item;
		if (formTag != null && !formTag.isEmpty() && !resolvedItem.formTags().contains(formTag)) {
			return false;
		}
		if (effectTag != null && !effectTag.isEmpty() && !resolvedItem.effectTags().contains(effectTag)) {
			return false;
		}
		if (modeFilter != null && !modeFilter.isEmpty()) {
			if (resolvedKind == Kind.CODEX) {
				if ("graph".equals(modeFilter)) {
					if (!resolvedItem.graph()) {
						return false;
					}
				} else if ("classic".equals(modeFilter)) {
					if (resolvedItem.graph()) {
						return false;
					}
				} else {
					return false;
				}
			} else {
				if ("attuned".equals(modeFilter)) {
					if (!resolvedItem.attuned()) {
						return false;
					}
				} else if ("unattuned".equals(modeFilter)) {
					if (resolvedItem.attuned()) {
						return false;
					}
				} else {
					return false;
				}
			}
		}
		return matchesQuery(searchableText, query);
	}

	public static List<String> unionTags(Iterable<List<String>> tagLists) {
		if (tagLists == null) {
			return List.of();
		}
		java.util.stream.Stream.Builder<String> stream = java.util.stream.Stream.builder();
		for (List<String> tags : tagLists) {
			if (tags == null) {
				continue;
			}
			for (String tag : tags) {
				if (tag != null && !tag.isBlank()) {
					stream.add(tag.trim());
				}
			}
		}
		return stream.build()
				.distinct()
				.sorted()
				.toList();
	}

	public static boolean isValidMode(Kind kind, String modeFilter) {
		if (modeFilter == null || modeFilter.isEmpty()) {
			return true;
		}
		if (Objects.requireNonNullElse(kind, Kind.CODEX) == Kind.CODEX) {
			return "classic".equals(modeFilter) || "graph".equals(modeFilter);
		}
		return "attuned".equals(modeFilter) || "unattuned".equals(modeFilter);
	}
}
