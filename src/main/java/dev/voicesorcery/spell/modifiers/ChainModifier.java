package dev.voicesorcery.spell.modifiers;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.spell.FormVisualEvents;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellFeedback;
import dev.voicesorcery.spell.SpellTargeting;
import dev.voicesorcery.spell.geometry.TargetChainMath;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * General Chain Modifier: after a Form's initial delivery resolves, jumps
 * deterministically from the Form's primary/initial target to nearby eligible
 * targets with per-hop falloff. Hops exclude the caster, every target already
 * reserved/applied by the same cast delivery, and each previously visited hop;
 * the jump count is bounded by the configured/hard cap and hops never recurse.
 */
public final class ChainModifier {
	private ChainModifier() {
	}

	/** Effective jump cap after the hard server ceiling. */
	public static int maxJumps(ServerConfig config) {
		if (config == null || config.spells == null) {
			return 0;
		}
		int configured = config.spells.chainMaxJumps;
		return Math.max(0, Math.min(ServerConfig.HARD_MAX_CHAIN_JUMPS, configured));
	}

	/** 1-based hop potency multiplier: chainFalloff^hop. */
	public static double potency(ServerConfig config, int hop) {
		if (config == null || config.spells == null || hop < 1) {
			return 0.0;
		}
		double falloff = config.spells.chainFalloff;
		if (!Double.isFinite(falloff)) {
			falloff = 0.65;
		}
		falloff = Math.max(0.1, Math.min(1.0, falloff));
		return Math.pow(falloff, hop);
	}

	/** Pure deterministic next-hop selection shared with unit tests. */
	public static Optional<TargetChainMath.Candidate> selectNextHop(
			List<TargetChainMath.Candidate> candidates,
			Vec3 previousCenter,
			double range,
			int maxEvaluated,
			Set<UUID> excluded,
			Predicate<TargetChainMath.Candidate> eligible
	) {
		return TargetChainMath.selectNext(
				candidates,
				previousCenter,
				null,
				0.0,
				range,
				maxEvaluated,
				excluded,
				eligible);
	}

	/**
	 * Runs the general Chain Modifier after a Form's initial delivery. A null
	 * origin (no primary/initial target hit) does nothing.
	 */
	public static int apply(SpellContext context, @Nullable LivingEntity originTarget) {
		if (context == null || originTarget == null || context.effectId() == null
				|| context.isCantrip() || !context.hasModifier(WordRegistry.CHAIN)) {
			return 0;
		}
		ServerConfig config = context.config();
		int maxJumps = maxJumps(config);
		double range = config.spells.chainRange;
		if (!Double.isFinite(range)) {
			range = 0.0;
		}
		range = Math.max(0.0, range);
		int candidateCap = Math.max(1, config.caps.maxCandidateEntitiesPerHit);
		if (maxJumps <= 0) {
			return 0;
		}
		ServerLevel level = context.level();
		Set<UUID> excluded = new HashSet<>();
		excluded.add(originTarget.getUUID());
		LivingEntity previous = originTarget;
		int appliedHops = 0;
		for (int hop = 1; hop <= maxJumps; hop++) {
			Vec3 previousCenter = EffectApplier.bodyCenter(previous);
			AABB box = new AABB(previousCenter, previousCenter).inflate(range);
			List<TargetChainMath.Candidate> candidates = new ArrayList<>();
			Map<UUID, LivingEntity> entities = new HashMap<>();
			int[] evaluated = { 0 };
			List<Entity> found = level.getEntities(context.caster(), box, entity -> {
				if (evaluated[0] >= candidateCap) {
					return false;
				}
				evaluated[0]++;
				return entity instanceof LivingEntity living
						&& living != context.caster()
						&& !living.isRemoved()
						&& living.isAlive()
						&& !living.isSpectator();
			});
			for (Entity entity : found) {
				if (!(entity instanceof LivingEntity living)) {
					continue;
				}
				if (entities.putIfAbsent(living.getUUID(), living) == null) {
					candidates.add(new TargetChainMath.Candidate(
							living.getUUID(),
							EffectApplier.bodyCenter(living),
							living.getBbWidth()));
				}
			}
			Vec3 fromEye = previous.getEyePosition();
			Optional<TargetChainMath.Candidate> selected = selectNextHop(
					candidates,
					previousCenter,
					range,
					candidateCap,
					excluded,
					candidate -> {
						LivingEntity candidateEntity = entities.get(candidate.id());
						if (candidateEntity == null || candidateEntity == context.caster()) {
							return false;
						}
						if (context.hits().isReservedOrApplied(candidate.id())) {
							return false;
						}
						if (SpellTargeting.resolve(context, candidateEntity).isEmpty()) {
							return false;
						}
						return EffectApplier.hasLineOfSight(context, fromEye, candidateEntity);
					});
			if (selected.isEmpty()) {
				break;
			}
			TargetChainMath.Candidate chosenCandidate = selected.get();
			LivingEntity chosen = entities.get(chosenCandidate.id());
			if (chosen == null) {
				break;
			}
			boolean applied = EffectApplier.applyTo(
					context,
					chosen,
					false,
					context.power().scale(potency(config, hop)));
			excluded.add(chosenCandidate.id());
			if (!applied) {
				continue;
			}
			appliedHops++;
			Vec3 jumpTo = EffectApplier.bodyCenter(chosen);
			SpellFeedback.send(level, jumpTo, "modifier_chain", context.effectId());
			long visualId = FormVisualEvents.nextVisualId();
			int visualWeight = context.resolvedWeight();
			double visualMagnitude = context.resolvedVisualMagnitude();
			double jumpExtent = previousCenter.distanceTo(jumpTo);
			Vec3 jumpFrom = previousCenter;
			FormVisualEvents.sendChain(level, jumpFrom, jumpTo, () -> FormVisualEvents.chain(
					visualId, context.effectId(), context.blueprint().mutation(), jumpFrom, jumpTo, 1,
					visualWeight, visualMagnitude), jumpExtent);
			previous = chosen;
		}
		return appliedHops;
	}
}
