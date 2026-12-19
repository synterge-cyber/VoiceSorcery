package dev.voicesorcery.spell.effects;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.progression.TrialService;
import dev.voicesorcery.registry.ModDamageTypes;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellFeedback;
import dev.voicesorcery.spell.SpellTargeting;
import dev.voicesorcery.spell.damage.DamageService;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Shock: instant, non-fire lightning damage with no lingering effect.
 * Overload boosts the primary direct hit; Chain jumps deterministically to
 * nearby eligible targets with per-hop falloff and a hard jump/candidate cap.
 * Area bursts and Blink arrival never recursively chain.
 */
public final class ShockEffect implements SpellEffect {
	public static final int MAX_CHAIN_JUMPS = ServerConfig.HARD_MAX_SHOCK_CHAIN_JUMPS;

	/** Pure damage output for one Shock hit. {@code damage} includes Overload when requested. */
	public record Scaled(double baseDamage, double damage) {
	}

	/** Pure chain target input: entity center, width, and stable UUID tie-break. */
	public record ChainCandidate(UUID id, Vec3 center, double width) {
	}

	/** Computes Shock's base damage and primary hit damage with optional Overload. */
	public static Scaled scaled(
			ServerConfig.Spells spells,
			SpellPower power,
			SpellTargeting.Scaling scaling,
			boolean overload
	) {
		double base = spells.shockDamage * power.damage() * scaling.damageScale();
		double primary = overload ? base * spells.overloadDamageMultiplier : base;
		return new Scaled(base, primary);
	}

	/** 1-based chain hop damage with per-hop falloff and the target's own scaling. */
	public static double chainHopDamage(
			ServerConfig.Spells spells,
			SpellPower power,
			SpellTargeting.Scaling scaling,
			int hop
	) {
		if (hop < 1 || !Double.isFinite(spells.shockChainFalloff)) {
			return 0.0;
		}
		return spells.shockDamage
				* Math.pow(spells.shockChainFalloff, hop)
				* power.damage()
				* scaling.damageScale();
	}

	/**
	 * Pure deterministic chain selection. Candidates are ordered by
	 * {@code (distanceSquared ascending, UUID)}; at most {@code maxEvaluated}
	 * candidates are inspected per jump. Excludes already-chained/primary ids,
	 * out-of-range targets, and targets inside a nonzero area radius so area
	 * bursts and Chain never double-hit the same target.
	 */
	public static Optional<ChainCandidate> selectNextChainTarget(
			List<ChainCandidate> candidates,
			Vec3 origin,
			Vec3 areaCenter,
			double areaRadius,
			double range,
			int maxEvaluated,
			Set<UUID> excluded,
			Predicate<ChainCandidate> eligible
	) {
		if (candidates == null || origin == null || excluded == null || eligible == null
				|| !Double.isFinite(range) || range < 0.0 || maxEvaluated <= 0) {
			return Optional.empty();
		}
		List<ChainCandidate> sorted = new ArrayList<>(candidates.size());
		for (ChainCandidate candidate : candidates) {
			if (candidate != null && candidate.id() != null && candidate.center() != null) {
				sorted.add(candidate);
			}
		}
		sorted.sort(Comparator
				.comparingDouble((ChainCandidate candidate) -> candidate.center().distanceToSqr(origin))
				.thenComparing(ChainCandidate::id));
		double rangeSq = range * range;
		int evaluated = 0;
		for (ChainCandidate candidate : sorted) {
			if (evaluated >= maxEvaluated) {
				break;
			}
			evaluated++;
			if (excluded.contains(candidate.id())) {
				continue;
			}
			if (candidate.center().distanceToSqr(origin) > rangeSq) {
				continue;
			}
			if (areaCenter != null && areaRadius > 0.0) {
				double reach = areaRadius + Math.max(0.0, candidate.width()) * 0.5;
				if (candidate.center().distanceToSqr(areaCenter) <= reach * reach) {
					continue;
				}
			}
			if (!eligible.test(candidate)) {
				continue;
			}
			return Optional.of(candidate);
		}
		return Optional.empty();
	}

	@Override
	public void apply(SpellContext context, LivingEntity target, SpellTargeting.Scaling scaling) {
		applyShock(context, target, scaling, false);
	}

	@Override
	public void applyPrimary(SpellContext context, LivingEntity target, SpellTargeting.Scaling scaling) {
		boolean overload = MutationRegistry.OVERLOAD.equals(context.blueprint().mutation());
		applyShock(context, target, scaling, overload);
		if (!overload && MutationRegistry.SHOCK_CHAIN.equals(context.blueprint().mutation())) {
			applyChain(context, target);
		}
	}

	private static DamageService.DamageOutcome applyShock(
			SpellContext context,
			LivingEntity target,
			SpellTargeting.Scaling scaling,
			boolean overload
	) {
		Scaled output = scaled(context.config().spells, context.power(), scaling, overload);
		return DamageService.apply(context, target, ModDamageTypes.SHOCK, output.damage());
	}

	private static void applyChain(SpellContext context, LivingEntity primary) {
		ServerConfig config = context.config();
		ServerConfig.Spells spells = config.spells;
		int maxJumps = Math.min(MAX_CHAIN_JUMPS, Math.max(0, spells.shockChainMaxJumps));
		double range = Math.max(0.0, spells.shockChainRange);
		int candidateCap = Math.max(1, config.caps.maxCandidateEntitiesPerHit);
		if (maxJumps <= 0 || range <= 0.0) {
			return;
		}
		ServerLevel level = context.level();
		double areaRadius = EffectApplier.areaRadius(context);
		Vec3 areaCenter = context.origin();
		Set<UUID> excluded = new HashSet<>();
		excluded.add(primary.getUUID());
		LivingEntity previous = primary;

		for (int hop = 1; hop <= maxJumps; hop++) {
			Vec3 origin = bodyCenter(previous);
			AABB box = new AABB(origin, origin).inflate(range + 2.0);
			List<ChainCandidate> candidates = new ArrayList<>();
			Map<UUID, LivingEntity> entities = new HashMap<>();
			for (Entity entity : level.getEntities(context.caster(), box,
					entity -> entity instanceof LivingEntity living
							&& !living.isRemoved()
							&& living.isAlive()
							&& !living.isSpectator())) {
				if (!(entity instanceof LivingEntity living)) {
					continue;
				}
				if (entities.putIfAbsent(living.getUUID(), living) == null) {
					candidates.add(new ChainCandidate(living.getUUID(), bodyCenter(living), living.getBbWidth()));
				}
			}
			Vec3 fromEye = previous.getEyePosition();
			Optional<ChainCandidate> selected = selectNextChainTarget(
					candidates,
					origin,
					areaCenter,
					areaRadius,
					range,
					candidateCap,
					excluded,
					candidate -> {
						LivingEntity candidateEntity = entities.get(candidate.id());
						if (candidateEntity == null) {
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
			ChainCandidate selectedCandidate = selected.get();
			LivingEntity chosen = entities.get(selectedCandidate.id());
			if (chosen == null) {
				break;
			}
			Optional<SpellTargeting.Scaling> chosenScaling = SpellTargeting.resolve(context, chosen);
			if (chosenScaling.isEmpty()) {
				excluded.add(selectedCandidate.id());
				continue;
			}
			double damage = chainHopDamage(spells, context.power(), chosenScaling.get(), hop);
			DamageService.apply(context, chosen, ModDamageTypes.SHOCK, damage);
			TrialService.recordEffectApplied(context, chosen);
			SpellFeedback.send(level, selectedCandidate.center(), "shock_chain", WordRegistry.SHOCK);
			excluded.add(selectedCandidate.id());
			previous = chosen;
		}
	}

	private static Vec3 bodyCenter(LivingEntity entity) {
		return entity.position().add(0.0, entity.getBbHeight() * 0.5, 0.0);
	}
}
