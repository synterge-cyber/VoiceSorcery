package dev.voicesorcery.progression;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import dev.voicesorcery.blueprint.Blueprint;

import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Server-authoritative, versioned player progression saved through Fabric's
 * attachment API. All operations are performed on the server thread; the
 * attachment object is mutable and serialized as part of the player's NBT.
 */
public final class PlayerProgress {
	/** Schema 2 adds the per-page {@code cast_stats} map (CR-001). */
	public static final int CURRENT_SCHEMA_VERSION = 2;
	public static final long NO_CAST_TICK = -1_000_000L;
	/** Stable id for the built-in Flick cantrip; it is never a stored forged page. */
	public static final UUID CANTRIP_PAGE_ID = UUID.fromString("00000000-0000-4000-8000-00000000ca47");

	private int schemaVersion = CURRENT_SCHEMA_VERSION;
	private final Set<Identifier> knownWords = new LinkedHashSet<>();
	private final Map<String, CodexEntry> codex = new LinkedHashMap<>();
	private final Map<UUID, GrimoirePage> pages = new LinkedHashMap<>();
	private final Map<UUID, PageCastStats> castStats = new LinkedHashMap<>();
	private final Map<UUID, String> spokenAliases = new LinkedHashMap<>();
	private final List<UUID> attunedOrder = new ArrayList<>();
	private boolean cantripEnrolled;
	private int aether;
	private final Map<UUID, Long> cooldownEndTicks = new HashMap<>();
	private long lastCastActivityTick = NO_CAST_TICK;
	private double regenAccumulator;
	private boolean firstAttunementComplete;

	// Unknown/newer schema versions fail closed and preserve the raw attachment
	// NBT so a newer save is never silently corrupted by an older mod build.
	private boolean blocked;
	private int blockedSchemaVersion;
	private @Nullable Tag rawSnapshot;

	public PlayerProgress() {
	}

	private PlayerProgress(boolean blocked, int blockedSchemaVersion, @Nullable Tag rawSnapshot) {
		this.blocked = blocked;
		this.blockedSchemaVersion = blockedSchemaVersion;
		this.rawSnapshot = rawSnapshot;
		this.schemaVersion = blockedSchemaVersion;
	}

	public static PlayerProgress blocked(int schemaVersion, @Nullable Tag rawSnapshot) {
		return new PlayerProgress(true, schemaVersion, rawSnapshot);
	}

	public int schemaVersion() {
		return schemaVersion;
	}

	public void setSchemaVersion(int schemaVersion) {
		this.schemaVersion = schemaVersion;
	}

	public boolean isBlocked() {
		return blocked;
	}

	public int blockedSchemaVersion() {
		return blockedSchemaVersion;
	}

	public @Nullable Tag rawSnapshot() {
		return rawSnapshot;
	}

	public Set<Identifier> knownWords() {
		return Collections.unmodifiableSet(knownWords);
	}

	public void addKnownWord(Identifier wordId) {
		Objects.requireNonNull(wordId, "wordId");
		knownWords.add(wordId);
	}

	public void addKnownWords(Iterable<Identifier> wordIds) {
		for (Identifier id : wordIds) {
			addKnownWord(id);
		}
	}

	public boolean knowsWord(Identifier wordId) {
		return wordId != null && knownWords.contains(wordId);
	}

	public Map<String, CodexEntry> codex() {
		return Collections.unmodifiableMap(codex);
	}

	public @Nullable CodexEntry codexEntry(String signature) {
		return signature == null ? null : codex.get(signature);
	}

	public void putCodexEntry(CodexEntry entry) {
		Objects.requireNonNull(entry, "entry");
		codex.put(entry.signature(), entry);
	}

	public @Nullable CodexEntry removeCodexEntry(String signature) {
		return signature == null ? null : codex.remove(signature);
	}

	public void replaceCodex(Map<String, CodexEntry> entries) {
		codex.clear();
		if (entries != null) {
			for (Map.Entry<String, CodexEntry> entry : entries.entrySet()) {
				if (entry.getValue() != null) {
					codex.put(entry.getValue().signature(), entry.getValue());
				}
			}
		}
	}

	public Map<UUID, GrimoirePage> pages() {
		return Collections.unmodifiableMap(pages);
	}

	public @Nullable GrimoirePage page(UUID pageId) {
		return pageId == null ? null : pages.get(pageId);
	}

	public void addPage(GrimoirePage page) {
		Objects.requireNonNull(page, "page");
		pages.put(page.id(), page);
	}

	public @Nullable GrimoirePage removePage(UUID pageId) {
		GrimoirePage removed = pageId == null ? null : pages.remove(pageId);
		if (removed != null) {
			attunedOrder.remove(pageId);
			cooldownEndTicks.remove(pageId);
			spokenAliases.remove(pageId);
			castStats.remove(pageId);
		}
		return removed;
	}

	/** Per-page cast statistics keyed by owned page UUID; unknown pages have no entry. */
	public Map<UUID, PageCastStats> castStats() {
		return Collections.unmodifiableMap(castStats);
	}

	public PageCastStats castStats(UUID pageId) {
		PageCastStats stats = pageId == null ? null : castStats.get(pageId);
		return stats == null ? PageCastStats.NONE : stats;
	}

	/**
	 * Records one server-validated completed cast for an owned page. The built-in
	 * cantrip and unknown page ids are ignored so no orphan statistics persist.
	 */
	public boolean recordCompletedCast(@Nullable UUID pageId, int channelTicks) {
		if (pageId == null || !pages.containsKey(pageId)) {
			return false;
		}
		PageCastStats updated = castStats(pageId).plusCompletedCast(channelTicks);
		if (updated.isEmpty()) {
			castStats.remove(pageId);
		} else {
			castStats.put(pageId, updated);
		}
		return true;
	}

	private void replaceCastStats(Map<UUID, PageCastStats> entries) {
		castStats.clear();
		if (entries == null) {
			return;
		}
		for (Map.Entry<UUID, PageCastStats> entry : entries.entrySet()) {
			UUID id = entry.getKey();
			PageCastStats stats = entry.getValue();
			if (id == null || stats == null || stats.isEmpty() || !pages.containsKey(id)) {
				continue;
			}
			castStats.put(id, stats);
		}
	}

	/** Spoken (voice recognition) names are separate from page display names. */
	public Map<UUID, String> spokenAliases() {
		return Collections.unmodifiableMap(spokenAliases);
	}

	public @Nullable String spokenAlias(UUID pageId) {
		return pageId == null ? null : spokenAliases.get(pageId);
	}

	public void setSpokenAlias(UUID pageId, @Nullable String alias) {
		if (pageId == null) {
			return;
		}
		if (alias == null || alias.isBlank()) {
			spokenAliases.remove(pageId);
		} else {
			spokenAliases.put(pageId, alias);
		}
	}

	public List<UUID> attunedOrder() {
		return Collections.unmodifiableList(attunedOrder);
	}

	public void setAttunedOrder(List<UUID> order) {
		attunedOrder.clear();
		if (order != null) {
			for (UUID id : order) {
				if (id != null && pages.containsKey(id) && !attunedOrder.contains(id)) {
					attunedOrder.add(id);
				}
			}
		}
	}

	public boolean isAttuned(UUID pageId) {
		return pageId != null && attunedOrder.contains(pageId);
	}

	public int attunedIndex(UUID pageId) {
		return pageId == null ? -1 : attunedOrder.indexOf(pageId);
	}

	/**
	 * A page is active when it is in the attuned order before the held wand's
	 * tier cap. Pages after the cap remain stored but inactive after downgrade.
	 */
	public boolean isAttunedActive(UUID pageId, int activeCap) {
		if (pageId == null || activeCap <= 0) {
			return false;
		}
		int index = attunedOrder.indexOf(pageId);
		return index >= 0 && index < activeCap;
	}

	public boolean addAttuned(UUID pageId) {
		if (pageId == null || !pages.containsKey(pageId) || attunedOrder.contains(pageId)) {
			return false;
		}
		attunedOrder.add(pageId);
		return true;
	}

	public boolean removeAttuned(UUID pageId) {
		return pageId != null && attunedOrder.remove(pageId);
	}

	public void clearAttuned() {
		attunedOrder.clear();
	}

	public boolean cantripEnrolled() {
		return cantripEnrolled;
	}

	public void setCantripEnrolled(boolean cantripEnrolled) {
		this.cantripEnrolled = cantripEnrolled;
	}

	public int aether() {
		return aether;
	}

	public void setAether(int value) {
		this.aether = Math.max(0, value);
	}

	public void clampAether(int max) {
		if (max >= 0 && aether > max) {
			aether = max;
		}
	}

	public boolean spendAether(int amount) {
		if (amount < 0 || aether < amount) {
			return false;
		}
		aether -= amount;
		return true;
	}

	public void addAether(int amount) {
		if (amount > 0) {
			aether += amount;
		}
	}

	public Map<UUID, Long> cooldownEndTicks() {
		return Collections.unmodifiableMap(cooldownEndTicks);
	}

	public long cooldownEnd(UUID pageId) {
		Long value = pageId == null ? null : cooldownEndTicks.get(pageId);
		return value == null ? 0L : value;
	}

	public void setCooldown(UUID pageId, long endGameTick) {
		if (pageId != null) {
			cooldownEndTicks.put(pageId, endGameTick);
		}
	}

	public void clearCooldown(UUID pageId) {
		if (pageId != null) {
			cooldownEndTicks.remove(pageId);
		}
	}

	public void clearCooldowns() {
		cooldownEndTicks.clear();
	}

	public long lastCastActivityTick() {
		return lastCastActivityTick;
	}

	public void setLastCastActivityTick(long gameTick) {
		this.lastCastActivityTick = gameTick;
	}

	public void markCastActivity(long gameTick) {
		this.lastCastActivityTick = gameTick;
	}

	public double regenAccumulator() {
		return regenAccumulator;
	}

	public void setRegenAccumulator(double regenAccumulator) {
		this.regenAccumulator = regenAccumulator;
	}

	public void tickRegen(long gameTick, int maxAether, int delayTicks, double regenPerSecond) {
		if (gameTick - lastCastActivityTick < delayTicks) {
			return;
		}
		if (regenPerSecond <= 0.0) {
			return;
		}
		regenAccumulator += regenPerSecond / 20.0;
		int whole = (int) regenAccumulator;
		if (whole > 0) {
			regenAccumulator -= whole;
			aether = Math.min(maxAether, aether + whole);
		}
	}

	public boolean firstAttunementComplete() {
		return firstAttunementComplete;
	}

	public void setFirstAttunementComplete(boolean complete) {
		this.firstAttunementComplete = complete;
	}

	public @Nullable GrimoirePage cantripPage() {
		return cantripEnrolled ? GrimoirePage.cantripTemplate() : null;
	}

	/** Resolve a castable page by id, including the synthetic built-in cantrip. */
	public @Nullable GrimoirePage resolveCastablePage(UUID pageId) {
		if (pageId == null) {
			return null;
		}
		if (CANTRIP_PAGE_ID.equals(pageId)) {
			return cantripPage();
		}
		return pages.get(pageId);
	}

	/** Clear mutable data while keeping schema fields; used by tests/debug. */
	public void clearAll() {
		if (blocked) {
			return;
		}
		knownWords.clear();
		codex.clear();
		pages.clear();
		castStats.clear();
		attunedOrder.clear();
		cantripEnrolled = false;
		aether = 0;
		cooldownEndTicks.clear();
		spokenAliases.clear();
		lastCastActivityTick = NO_CAST_TICK;
		regenAccumulator = 0.0;
		firstAttunementComplete = false;
	}

	public void copyFromData(
			Set<Identifier> knownWords,
			Map<String, CodexEntry> codex,
			Map<UUID, GrimoirePage> pages,
			Map<UUID, String> spokenAliases,
			List<UUID> attunedOrder,
			boolean cantripEnrolled,
			int aether,
			Map<UUID, Long> cooldownEndTicks,
			long lastCastActivityTick,
			double regenAccumulator,
			boolean firstAttunementComplete
	) {
		copyFromData(knownWords, codex, pages, Map.of(), spokenAliases, attunedOrder,
				cantripEnrolled, aether, cooldownEndTicks, lastCastActivityTick,
				regenAccumulator, firstAttunementComplete);
	}

	public void copyFromData(
			Set<Identifier> knownWords,
			Map<String, CodexEntry> codex,
			Map<UUID, GrimoirePage> pages,
			Map<UUID, PageCastStats> castStats,
			Map<UUID, String> spokenAliases,
			List<UUID> attunedOrder,
			boolean cantripEnrolled,
			int aether,
			Map<UUID, Long> cooldownEndTicks,
			long lastCastActivityTick,
			double regenAccumulator,
			boolean firstAttunementComplete
	) {
		this.knownWords.clear();
		if (knownWords != null) {
			this.knownWords.addAll(knownWords);
		}
		replaceCodex(codex);
		this.pages.clear();
		if (pages != null) {
			this.pages.putAll(pages);
		}
		replaceCastStats(castStats);
		this.spokenAliases.clear();
		if (spokenAliases != null) {
			for (Map.Entry<UUID, String> entry : spokenAliases.entrySet()) {
				UUID id = entry.getKey();
				String alias = entry.getValue();
				if (id == null || alias == null || alias.isBlank()) {
					continue;
				}
				if (CANTRIP_PAGE_ID.equals(id) || this.pages.containsKey(id)) {
					this.spokenAliases.put(id, alias);
				}
			}
		}
		this.attunedOrder.clear();
		if (attunedOrder != null) {
			for (UUID id : attunedOrder) {
				if (id != null && this.pages.containsKey(id) && !this.attunedOrder.contains(id)) {
					this.attunedOrder.add(id);
				}
			}
		}
		this.cantripEnrolled = cantripEnrolled;
		this.aether = Math.max(0, aether);
		this.cooldownEndTicks.clear();
		if (cooldownEndTicks != null) {
			this.cooldownEndTicks.putAll(cooldownEndTicks);
		}
		this.lastCastActivityTick = lastCastActivityTick;
		this.regenAccumulator = regenAccumulator;
		this.firstAttunementComplete = firstAttunementComplete;
	}

	public Blueprint effectiveBlueprintFor(UUID pageId) {
		GrimoirePage page = pages.get(pageId);
		return page == null ? null : page.effectiveBlueprint();
	}

	// Exists to make accidental direct mutation of schema fields explicit.
	public void migrateToCurrentSchema() {
		if (!blocked) {
			schemaVersion = CURRENT_SCHEMA_VERSION;
		}
	}

	public boolean hasAttunedCapacityForAnother(int activeCap) {
		return attunedOrder.size() < activeCap;
	}

	public int activeAttunedCount(int activeCap) {
		return Math.min(attunedOrder.size(), Math.max(0, activeCap));
	}
}
