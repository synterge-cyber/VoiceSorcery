package dev.voicesorcery.client.ui.filter;

import java.util.List;
import java.util.Objects;

/** Mutable per-tab filter state that survives TableSyncS2C refreshes and rebuilds. */
public final class TableFilterState {
	public record Snapshot(String query, String formTag, String effectTag, String modeFilter) {
		public Snapshot {
			query = query == null ? "" : query;
			formTag = formTag == null ? "" : formTag;
			effectTag = effectTag == null ? "" : effectTag;
			modeFilter = modeFilter == null ? "" : modeFilter;
		}
	}

	private String query = "";
	private String formTag = "";
	private String effectTag = "";
	private String modeFilter = "";

	public String query() {
		return query;
	}

	public String formTag() {
		return formTag;
	}

	public String effectTag() {
		return effectTag;
	}

	public String modeFilter() {
		return modeFilter;
	}

	public boolean setQuery(String value) {
		String next = value == null ? "" : value;
		if (next.equals(query)) {
			return false;
		}
		query = next;
		return true;
	}

	public boolean setFormTag(String value) {
		String next = value == null ? "" : value;
		if (next.equals(formTag)) {
			return false;
		}
		formTag = next;
		return true;
	}

	public boolean setEffectTag(String value) {
		String next = value == null ? "" : value;
		if (next.equals(effectTag)) {
			return false;
		}
		effectTag = next;
		return true;
	}

	public boolean setModeFilter(String value) {
		String next = value == null ? "" : value;
		if (next.equals(modeFilter)) {
			return false;
		}
		modeFilter = next;
		return true;
	}

	public Snapshot snapshot() {
		return new Snapshot(query, formTag, effectTag, modeFilter);
	}

	public boolean isActive() {
		return !query.isBlank() || !formTag.isEmpty() || !effectTag.isEmpty() || !modeFilter.isEmpty();
	}

	public boolean clear() {
		boolean changed = isActive();
		query = "";
		formTag = "";
		effectTag = "";
		modeFilter = "";
		return changed;
	}

	public boolean matches(TableFilter.Kind kind, TableFilter.Item item, String searchableText) {
		return TableFilter.matches(kind, searchableText, item, query, formTag, effectTag, modeFilter);
	}

	/** Drops selections that are no longer offered by the current synced list. */
	public boolean sanitize(TableFilter.Kind kind, List<String> formOptions, List<String> effectOptions) {
		boolean changed = false;
		List<String> forms = formOptions == null ? List.of() : formOptions;
		List<String> effects = effectOptions == null ? List.of() : effectOptions;
		if (!formTag.isEmpty() && !forms.contains(formTag)) {
			formTag = "";
			changed = true;
		}
		if (!effectTag.isEmpty() && !effects.contains(effectTag)) {
			effectTag = "";
			changed = true;
		}
		if (!TableFilter.isValidMode(kind, modeFilter)) {
			modeFilter = "";
			changed = true;
		}
		return changed;
	}

	public boolean sameCriteria(TableFilterState other) {
		return other != null && snapshot().equals(other.snapshot());
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof TableFilterState state && snapshot().equals(state.snapshot());
	}

	@Override
	public int hashCode() {
		return Objects.hash(query, formTag, effectTag, modeFilter);
	}
}
