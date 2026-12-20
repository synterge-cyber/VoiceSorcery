package dev.voicesorcery.client.ui;

import net.minecraft.network.chat.Component;

/**
 * Single source of truth for Arcane Table tab metadata. Navigation chrome
 * ({@link ArcaneTableScreen}) and tab content ({@link TableTab}) both read
 * titles and one-line purposes from this enum so keys cannot drift apart.
 */
public enum TableTabInfo {
	FORGE("voicesorcery.table.tab.forge", "voicesorcery.table.tab.forge.purpose"),
	CODEX("voicesorcery.table.tab.codex", "voicesorcery.table.tab.codex.purpose"),
	GRIMOIRE("voicesorcery.table.tab.grimoire", "voicesorcery.table.tab.grimoire.purpose"),
	RESEARCH("voicesorcery.table.tab.research", "voicesorcery.table.tab.research.purpose"),
	UPGRADE("voicesorcery.table.tab.upgrade", "voicesorcery.table.tab.upgrade.purpose"),
	GUIDE("voicesorcery.table.tab.guide", "voicesorcery.table.tab.guide.purpose"),
	ADVANCED("voicesorcery.table.tab.advanced", "voicesorcery.table.tab.advanced.purpose");

	private final String titleKey;
	private final String descriptionKey;

	TableTabInfo(String titleKey, String descriptionKey) {
		this.titleKey = titleKey;
		this.descriptionKey = descriptionKey;
	}

	public String titleKey() {
		return titleKey;
	}

	public String descriptionKey() {
		return descriptionKey;
	}

	public Component title() {
		return Component.translatable(titleKey);
	}

	public Component description() {
		return Component.translatable(descriptionKey);
	}
}
