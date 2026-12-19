package dev.voicesorcery.progression;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramCodec;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import org.jetbrains.annotations.Nullable;

/**
 * Deterministic trial selection and server-observed trial event tracking.
 * Assignment depends only on the page UUID and its Words; progress only moves
 * through events emitted by the real cast/effect/Ward paths.
 */
public final class TrialService {
	private record CastTrack(Set<UUID> targets, long expiresAtTick) {
	}

	private static final long CAST_TRACK_LIFETIME_TICKS = 600L;
	private static final int MAX_CAST_TRACKS = 1024;
	private static final Map<UUID, CastTrack> CAST_TRACKS = new HashMap<>();

	private TrialService() {
	}

	/**
	 * Selects exactly three applicable trials deterministically. At least two are
	 * always chosen from the average-completable pool (the three generic trials
	 * are always applicable).
	 */
	public static List<Identifier> selectTrials(UUID pageId, Blueprint blueprint) {
		// No trials are applicable to an effect-less page (e.g. effect-less Blink)
		// or the built-in cantrip; these pages simply stay at Rank 0.
		if (blueprint == null || blueprint.isCantrip() || blueprint.effect() == null) {
			return List.of();
		}
		List<TrialDefinition> eligible = new ArrayList<>();
		for (TrialDefinition definition : TrialDefinition.values()) {
			if (definition.isApplicable(blueprint)) {
				eligible.add(definition);
			}
		}
		List<TrialDefinition> easy = new ArrayList<>();
		for (TrialDefinition definition : eligible) {
			if (definition.averageCompletable()) {
				easy.add(definition);
			}
		}
		if (easy.size() < 2 || eligible.size() < 3) {
			throw new IllegalStateException("Not enough applicable trials for blueprint " + blueprint
					+ ": eligible=" + eligible.size() + " easy=" + easy.size());
		}
		Random random = new Random(seed(pageId, blueprint));
		Collections.shuffle(easy, random);
		List<TrialDefinition> selected = new ArrayList<>(3);
		selected.add(easy.get(0));
		selected.add(easy.get(1));
		List<TrialDefinition> remaining = new ArrayList<>(eligible);
		remaining.removeAll(selected);
		Collections.shuffle(remaining, random);
		selected.add(remaining.get(0));
		Collections.shuffle(selected, random);
		return selected.stream().map(TrialDefinition::id).toList();
	}

	/** Deterministic three-trial selection for a schema-2 SpellProgram page. */
	public static List<Identifier> selectTrials(UUID pageId, SpellProgram program) {
		if (program == null) {
			return List.of();
		}
		boolean hasEffect = program.nodes().stream().anyMatch(node ->
				node instanceof dev.voicesorcery.program.model.EffectNode effect && effect.effect() != null);
		if (!hasEffect) {
			return List.of();
		}
		List<TrialDefinition> eligible = new ArrayList<>();
		for (TrialDefinition definition : TrialDefinition.values()) {
			if (definition.isApplicable(program)) {
				eligible.add(definition);
			}
		}
		List<TrialDefinition> easy = new ArrayList<>();
		for (TrialDefinition definition : eligible) {
			if (definition.averageCompletable()) {
				easy.add(definition);
			}
		}
		if (easy.size() < 2 || eligible.size() < 3) {
			throw new IllegalStateException("Not enough applicable trials for graph page " + pageId
					+ ": eligible=" + eligible.size() + " easy=" + easy.size());
		}
		Random random = new Random(programSeed(pageId, program));
		Collections.shuffle(easy, random);
		List<TrialDefinition> selected = new ArrayList<>(3);
		selected.add(easy.get(0));
		selected.add(easy.get(1));
		List<TrialDefinition> remaining = new ArrayList<>(eligible);
		remaining.removeAll(selected);
		Collections.shuffle(remaining, random);
		selected.add(remaining.get(0));
		Collections.shuffle(selected, random);
		return selected.stream().map(TrialDefinition::id).toList();
	}

	public static List<Identifier> selectTrials(UUID pageId, CompiledSpell compiled) {
		if (compiled == null) {
			return List.of();
		}
		Blueprint legacy = compiled.legacyBlueprint();
		if (legacy != null) {
			return selectTrials(pageId, legacy);
		}
		return selectTrials(pageId, compiled.canonicalProgram());
	}

	private static long programSeed(UUID pageId, SpellProgram program) {
		long seed = pageId == null ? 0x9E3779B97F4A7C15L
				: pageId.getMostSignificantBits() * 31L + pageId.getLeastSignificantBits();
		String canonical;
		try {
			canonical = SpellProgramCodec.encodeCanonical(program);
		} catch (RuntimeException exception) {
			canonical = String.valueOf(program);
		}
		seed = seed * 31L + canonical.hashCode();
		return seed;
	}

	private static long seed(UUID pageId, Blueprint blueprint) {
		long seed = pageId == null ? 0x9E3779B97F4A7C15L
				: pageId.getMostSignificantBits() * 31L + pageId.getLeastSignificantBits();
		seed = seed * 31L + (blueprint.form() == null ? 0 : blueprint.form().hashCode());
		seed = seed * 31L + (blueprint.effect() == null ? 0 : blueprint.effect().hashCode());
		for (Identifier modifier : blueprint.canonical().modifiers()) {
			seed = seed * 31L + modifier.hashCode();
		}
		return seed;
	}

	/** Records one observed trial event for a forged page. Returns true if it newly completed. */
	public static boolean recordEvent(ServerPlayer player, @Nullable UUID pageId, @Nullable TrialDefinition event) {
		if (player == null || pageId == null || event == null) {
			return false;
		}
		PlayerProgress progress = ProgressionService.progress(player);
		if (progress.isBlocked()) {
			return false;
		}
		GrimoirePage page = progress.page(pageId);
		if (page == null) {
			return false;
		}
		if (!page.trials().contains(event.id())) {
			return false;
		}
		boolean added = page.markTrialCompleted(event.id());
		if (added) {
			ProgressionService.sync(player);
		}
		return added;
	}

	public static boolean recordEvent(ServerPlayer player, @Nullable UUID pageId, @Nullable Identifier trialId) {
		return recordEvent(player, pageId, TrialDefinition.byId(trialId));
	}

	/** Called when a cast completes, for the completion-time generic trials. */
	public static void recordCastCompleted(ServerPlayer player, @Nullable UUID pageId, long now) {
		if (player == null || pageId == null) {
			return;
		}
		PlayerProgress progress = ProgressionService.progress(player);
		GrimoirePage page = progress.page(pageId);
		if (page == null) {
			return;
		}
		float maxHealth = player.getMaxHealth();
		if (maxHealth > 0.0f && player.getHealth() <= maxHealth * 0.5f) {
			recordEvent(player, pageId, TrialDefinition.CAST_LOW_HEALTH);
		}
		Identifier currentBiome = currentBiomeId(player);
		if (currentBiome != null && page.forgeBiome() != null && !currentBiome.equals(page.forgeBiome())) {
			recordEvent(player, pageId, TrialDefinition.CAST_IN_NEW_BIOME);
		}
	}

	public static @Nullable Identifier currentBiomeId(ServerPlayer player) {
		if (player == null || player.level() == null) {
			return null;
		}
		return biomeId(player.level(), player.blockPosition());
	}

	public static @Nullable Identifier biomeId(net.minecraft.world.level.Level level, BlockPos pos) {
		if (level == null || pos == null) {
			return null;
		}
		return level.getBiome(pos).unwrapKey().map(key -> key.identifier()).orElse(null);
	}

	/** Called after an Effect lands on a target; emits every applicable hostile trial. */
	public static void recordEffectApplied(SpellContext context, LivingEntity target) {
		if (context == null || target == null || context.pageId() == null) {
			return;
		}
		ServerPlayer caster = context.caster();
		UUID pageId = context.pageId();
		GrimoirePage page = ProgressionService.progress(caster).page(pageId);
		if (page == null) {
			return;
		}
		if (target instanceof Enemy) {
			recordEvent(caster, pageId, TrialDefinition.AFFECT_HOSTILE);
			if (!target.isAlive()) {
				recordEvent(caster, pageId, TrialDefinition.KILL_HOSTILE);
			}
			Identifier effect = context.effectId();
			if (WordRegistry.EMBER.equals(effect) && target.getRemainingFireTicks() > 0) {
				recordEvent(caster, pageId, TrialDefinition.IGNITE_HOSTILE);
			}
			if (WordRegistry.RIME.equals(effect) && target.hasEffect(net.minecraft.world.effect.MobEffects.SLOWNESS)) {
				recordEvent(caster, pageId, TrialDefinition.SLOW_HOSTILE);
			}
			if (WordRegistry.GALE.equals(effect) || WordRegistry.QUAKE.equals(effect)) {
				recordEvent(caster, pageId, TrialDefinition.KNOCKBACK_HOSTILE);
			}
			if (WordRegistry.SHOCK.equals(effect)) {
				recordEvent(caster, pageId, TrialDefinition.SHOCK_HOSTILE);
			}
			if (WordRegistry.REND.equals(effect)) {
				recordEvent(caster, pageId, TrialDefinition.BLEED_HOSTILE);
			}
			if (WordRegistry.QUAKE.equals(effect)) {
				recordEvent(caster, pageId, TrialDefinition.QUAKE_HOSTILE);
			}
			if (WordRegistry.VORTEX.equals(effect)) {
				recordEvent(caster, pageId, TrialDefinition.VORTEX_PULL);
				if (MutationRegistry.CRUSH.equals(context.blueprint().mutation())) {
					recordEvent(caster, pageId, TrialDefinition.VORTEX_CRUSH);
				}
			}
			if (WordRegistry.BEAM.equals(context.blueprint().form())) {
				recordEvent(caster, pageId, TrialDefinition.BEAM_HOSTILE);
			}
			if (WordRegistry.CONE.equals(context.blueprint().form())) {
				recordEvent(caster, pageId, TrialDefinition.CONE_HOSTILE);
			}
			if (caster.distanceTo(target) >= 10.0) {
				recordEvent(caster, pageId, TrialDefinition.LONG_RANGE_AFFECT);
			}
			recordAffectedInCast(caster, pageId, context.castId(), target);
		}
	}

	/** Records form-specific trials for graph/new-Form casts based on compiled emitter kinds. */
	public static void recordFormAffected(ServerPlayer caster, @Nullable UUID pageId,
			@Nullable SpellProgram program, LivingEntity target) {
		if (caster == null || pageId == null || program == null || target == null) {
			return;
		}
		for (ProgramNode node : program.nodes()) {
			if (!(node instanceof EmitterNode emitter)) {
				continue;
			}
			EmitterKind kind = emitter.kind();
			if (kind == EmitterKind.AURA) {
				recordEvent(caster, pageId, TrialDefinition.AURA_HOSTILE);
			} else if (kind == EmitterKind.ZONE) {
				recordEvent(caster, pageId, TrialDefinition.ZONE_HOSTILE);
			} else if (kind == EmitterKind.SIGIL) {
				recordEvent(caster, pageId, TrialDefinition.SIGIL_TRIGGER);
			} else if (kind == EmitterKind.SKYFALL) {
				recordEvent(caster, pageId, TrialDefinition.SKYFALL_HOSTILE);
			}
		}
	}

	private static void recordAffectedInCast(
			ServerPlayer caster,
			UUID pageId,
			@Nullable UUID castId,
			LivingEntity target
	) {
		if (castId == null) {
			return;
		}
		PlayerProgress progress = ProgressionService.progress(caster);
		GrimoirePage page = progress.page(pageId);
		if (page == null
				|| !page.trials().contains(TrialDefinition.AFFECT_TWO_IN_ONE_CAST.id())
				|| page.isTrialCompleted(TrialDefinition.AFFECT_TWO_IN_ONE_CAST.id())) {
			return;
		}
		long now = caster.level().getGameTime();
		pruneCastTracks(now);
		CastTrack track = CAST_TRACKS.get(castId);
		if (track == null || now > track.expiresAtTick()) {
			track = new CastTrack(new HashSet<>(), now + CAST_TRACK_LIFETIME_TICKS);
			CAST_TRACKS.put(castId, track);
		}
		track.targets().add(target.getUUID());
		if (track.targets().size() >= 2) {
			if (recordEvent(caster, pageId, TrialDefinition.AFFECT_TWO_IN_ONE_CAST)) {
				CAST_TRACKS.remove(castId);
			}
		}
	}

	private static void pruneCastTracks(long now) {
		if (CAST_TRACKS.size() > MAX_CAST_TRACKS) {
			CAST_TRACKS.clear();
			return;
		}
		CAST_TRACKS.entrySet().removeIf(entry -> now > entry.getValue().expiresAtTick());
	}

	public static void clearRuntimeState() {
		CAST_TRACKS.clear();
	}

	public static List<TrialDefinition> assignedDefinitions(GrimoirePage page) {
		List<TrialDefinition> result = new ArrayList<>();
		if (page == null) {
			return result;
		}
		for (Identifier id : page.trials()) {
			TrialDefinition definition = TrialDefinition.byId(id);
			if (definition != null) {
				result.add(definition);
			}
		}
		return result;
	}
}
