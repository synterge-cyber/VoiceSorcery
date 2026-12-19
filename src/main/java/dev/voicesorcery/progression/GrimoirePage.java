package dev.voicesorcery.progression;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.SpellSignature;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * One owned forged page. The base blueprint never changes; Rank 1 mutation
 * selection updates {@code effectiveBlueprint} and therefore the evolved
 * signature, while display name, rank, trials and timestamps stay on the page.
 */
public final class GrimoirePage {
	private final UUID id;
	private final Blueprint blueprint;
	private Blueprint effectiveBlueprint;
	private String displayName;
	private int rank;
	private List<Identifier> trials;
	private final Set<Identifier> completedTrials = new LinkedHashSet<>();
	private @Nullable Identifier mutation;
	private @Nullable Identifier forgeBiome;
	private final long createdAt;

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
		this.id = Objects.requireNonNull(id, "id");
		this.blueprint = Objects.requireNonNull(blueprint, "blueprint").canonical();
		this.effectiveBlueprint = (effectiveBlueprint == null ? this.blueprint : effectiveBlueprint).canonical();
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

	public Blueprint blueprint() {
		return blueprint;
	}

	public Blueprint effectiveBlueprint() {
		return effectiveBlueprint;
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

	/**
	 * Marks one assigned trial complete. Unknown or already-completed trials
	 * return false, so each trial counts at most once per page.
	 */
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

	/** Completing any two assigned trials satisfies the Rank 1 requirement. */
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

	/** Signature of the base forged blueprint. */
	public String baseSignature() {
		return SpellSignature.of(blueprint);
	}

	/** Signature of the effective (possibly evolved) blueprint. */
	public String signature() {
		return SpellSignature.of(effectiveBlueprint);
	}

	public void applyMutation(Identifier mutationId, Blueprint evolved, int newRank) {
		Objects.requireNonNull(mutationId, "mutationId");
		Blueprint evolvedCanonical = Objects.requireNonNull(evolved, "evolved").canonical();
		this.mutation = mutationId;
		this.effectiveBlueprint = evolvedCanonical;
		this.rank = Math.max(0, newRank);
	}

	public List<Identifier> mutableTrialsCopy() {
		return new ArrayList<>(trials);
	}
}
