package dev.voicesorcery.progression;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.program.ProgramCanonicalizer;
import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.program.SpellProgram;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * One owned forged page. Schema-1 Blueprint pages keep the exact v0.1.4 base
 * and effective blueprint behavior; schema-2 SpellProgram pages are debug/test
 * documents with their own versioned signatures.
 */
public final class GrimoirePage {
	private final UUID id;
	private final SpellDocument source;
	private SpellDocument effectiveSource;
	private String displayName;
	private int rank;
	private List<Identifier> trials;
	private final Set<Identifier> completedTrials = new LinkedHashSet<>();
	private @Nullable Identifier mutation;
	private @Nullable Identifier forgeBiome;
	private final long createdAt;
	private final int rulesVersion;

	public GrimoirePage(
			UUID id,
			Blueprint blueprint,
			@Nullable Blueprint effectiveBlueprint,
			String displayName,
			int rank,
			List<Identifier> trials,
			Set<Identifier> completedTrials,
			@Nullable Identifier mutation,
			@Nullable Identifier forgeBiome,
			long createdAt
	) {
		this(id,
				(SpellDocument) Objects.requireNonNull(blueprint, "blueprint").canonical(),
				(SpellDocument) (effectiveBlueprint == null ? null : effectiveBlueprint.canonical()),
				displayName, rank, trials, completedTrials, mutation, forgeBiome, createdAt, 0);
	}

	public GrimoirePage(
			UUID id,
			SpellDocument source,
			@Nullable SpellDocument effectiveSource,
			String displayName,
			int rank,
			List<Identifier> trials,
			Set<Identifier> completedTrials,
			@Nullable Identifier mutation,
			@Nullable Identifier forgeBiome,
			long createdAt
	) {
		this(id, source, effectiveSource, displayName, rank, trials, completedTrials, mutation, forgeBiome,
				createdAt, 0);
	}

	public GrimoirePage(
			UUID id,
			SpellDocument source,
			@Nullable SpellDocument effectiveSource,
			String displayName,
			int rank,
			List<Identifier> trials,
			Set<Identifier> completedTrials,
			@Nullable Identifier mutation,
			@Nullable Identifier forgeBiome,
			long createdAt,
			int rulesVersion
	) {
		this.id = Objects.requireNonNull(id, "id");
		this.source = canonicalize(Objects.requireNonNull(source, "source"));
		this.effectiveSource = canonicalize(effectiveSource == null ? this.source : effectiveSource);
		this.displayName = displayName == null ? "" : displayName;
		this.rank = Math.max(0, rank);
		this.trials = List.copyOf(trials == null ? List.of() : trials);
		if (completedTrials != null) {
			for (Identifier completed : completedTrials) {
				if (completed != null && this.trials.contains(completed)) {
					this.completedTrials.add(completed);
				}
			}
		}
		this.mutation = mutation;
		this.forgeBiome = forgeBiome;
		this.createdAt = createdAt;
		this.rulesVersion = this.source instanceof Blueprint ? 0 : Math.max(0, rulesVersion);
	}

	public int rulesVersion() {
		return rulesVersion;
	}

	/** Schema-2 pages inscribed under current player rules (rules_version >= 1). */
	public boolean isPlayerGraph() {
		return !isLegacyBlueprint() && rulesVersion >= 1;
	}

	private static SpellDocument canonicalize(SpellDocument document) {
		if (document instanceof Blueprint blueprint) {
			return blueprint.canonical();
		}
		if (document instanceof SpellProgram program) {
			return ProgramCanonicalizer.canonicalize(program);
		}
		throw new IllegalArgumentException("Unknown spell document: " + document);
	}

	public static GrimoirePage create(
			UUID id,
			Blueprint blueprint,
			String displayName,
			List<Identifier> trials,
			@Nullable Identifier forgeBiome,
			long createdAt
	) {
		Blueprint canonical = Objects.requireNonNull(blueprint, "blueprint").canonical();
		return new GrimoirePage(
				id,
				canonical,
				canonical,
				displayName,
				0,
				trials,
				Set.of(),
				null,
				forgeBiome,
				createdAt
		);
	}

	public static GrimoirePage createDocument(
			UUID id,
			SpellDocument source,
			String displayName,
			List<Identifier> trials,
			@Nullable Identifier forgeBiome,
			long createdAt
	) {
		return createDocument(id, source, displayName, trials, forgeBiome, createdAt, 0);
	}

	public static GrimoirePage createDocument(
			UUID id,
			SpellDocument source,
			String displayName,
			List<Identifier> trials,
			@Nullable Identifier forgeBiome,
			long createdAt,
			int rulesVersion
	) {
		SpellDocument canonical = canonicalize(Objects.requireNonNull(source, "source"));
		return new GrimoirePage(id, canonical, canonical, displayName, 0, trials, Set.of(), null, forgeBiome,
				createdAt, rulesVersion);
	}

	public static GrimoirePage cantripTemplate() {
		return new GrimoirePage(
				PlayerProgress.CANTRIP_PAGE_ID,
				Blueprint.cantrip(),
				Blueprint.cantrip(),
				"Flick Cantrip",
				0,
				List.of(),
				Set.of(),
				null,
				null,
				0L
		);
	}

	public UUID id() {
		return id;
	}

	/** Versioned schema-1 Blueprint or schema-2 SpellProgram source document. */
	public SpellDocument source() {
		return source;
	}

	public SpellDocument effectiveSource() {
		return effectiveSource;
	}

	public boolean isLegacyBlueprint() {
		return source instanceof Blueprint;
	}

	/** Schema-1 compatibility accessor; null for schema-2 debug pages. */
	public @Nullable Blueprint blueprint() {
		return source instanceof Blueprint blueprint ? blueprint : null;
	}

	/** Schema-1 compatibility accessor; null for schema-2 debug pages. */
	public @Nullable Blueprint effectiveBlueprint() {
		return effectiveSource instanceof Blueprint blueprint ? blueprint : null;
	}

	public String displayName() {
		return displayName;
	}

	public void setDisplayName(String displayName) {
		this.displayName = displayName == null ? "" : displayName;
	}

	public int rank() {
		return rank;
	}

	public void setRank(int rank) {
		this.rank = Math.max(0, rank);
	}

	public List<Identifier> trials() {
		return trials;
	}

	public void setTrials(List<Identifier> trials) {
		this.trials = List.copyOf(trials == null ? List.of() : trials);
		this.completedTrials.retainAll(this.trials);
	}

	public Set<Identifier> completedTrials() {
		return Set.copyOf(completedTrials);
	}

	public boolean isTrialCompleted(Identifier trialId) {
		return trialId != null && completedTrials.contains(trialId);
	}

	public boolean markTrialCompleted(Identifier trialId) {
		if (trialId == null || !trials.contains(trialId) || completedTrials.contains(trialId)) {
			return false;
		}
		completedTrials.add(trialId);
		return true;
	}

	public int completedTrialCount() {
		return completedTrials.size();
	}

	public boolean hasCompletedTrialRequirement() {
		return completedTrials.size() >= 2;
	}

	public @Nullable Identifier mutation() {
		return mutation;
	}

	public void setMutation(@Nullable Identifier mutation) {
		this.mutation = mutation;
	}

	public @Nullable Identifier forgeBiome() {
		return forgeBiome;
	}

	public void setForgeBiome(@Nullable Identifier forgeBiome) {
		this.forgeBiome = forgeBiome;
	}

	public long createdAt() {
		return createdAt;
	}

	public boolean isMutated() {
		return mutation != null;
	}

	public String baseSignature() {
		return SpellSignature.of(source);
	}

	public String signature() {
		return SpellSignature.of(effectiveSource);
	}

	public void applyMutation(Identifier mutationId, Blueprint evolved, int newRank) {
		Objects.requireNonNull(mutationId, "mutationId");
		Blueprint evolvedCanonical = Objects.requireNonNull(evolved, "evolved").canonical();
		this.mutation = mutationId;
		this.effectiveSource = evolvedCanonical;
		this.rank = Math.max(0, newRank);
	}

	public List<Identifier> mutableTrialsCopy() {
		return new ArrayList<>(trials);
	}
}
