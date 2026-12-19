package dev.voicesorcery.spell.status;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.registry.ModDamageTypes;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellTargeting;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Bounded, in-memory server-side combat status service for Rend bleed and
 * Sunder armor break. Targets are resolved only through loaded server levels
 * ({@code getEntity(entityId)}), never block/chunk scans or chunk loads. Every
 * status is capped in count, stacks, and duration; all lifecycle paths clear
 * statuses and restore transient Sunder armor modifiers.
 */
public final class CombatStatusService {
	public record StatusKey(ResourceKey<Level> dimension, UUID targetId, int entityId) {
		public StatusKey {
			if (dimension == null || targetId == null) {
				throw new IllegalArgumentException("status key requires dimension and target UUID");
			}
		}

		public static StatusKey of(Entity entity) {
			return new StatusKey(entity.level().dimension(), entity.getUUID(), entity.getId());
		}
	}

	private record BleedStatus(
			StatusKey key,
			UUID casterId,
			@Nullable UUID pageId,
			@Nullable ServerPlayer casterRef,
			double perStackDamage,
			int stacks,
			long expiryTick,
			long nextPulseTick
	) {
		StatusMath.BleedState state() {
			return new StatusMath.BleedState(stacks, perStackDamage, expiryTick, nextPulseTick);
		}

		BleedStatus withNextPulse(long next) {
			return new BleedStatus(key, casterId, pageId, casterRef, perStackDamage, stacks, expiryTick, next);
		}
	}

	private record SunderStatus(
			StatusKey key,
			UUID casterId,
			@Nullable ServerPlayer casterRef,
			long expiryTick
	) {
	}

	private record ResolvedTarget(ServerLevel level, LivingEntity living) {
	}

	private final Map<StatusKey, BleedStatus> bleeds = new HashMap<>();
	private final Map<StatusKey, SunderStatus> sunders = new HashMap<>();
	private @Nullable MinecraftServer lastServer;

	/** Adds/refreshes one bleed stack on a live target; returns false if capped out. */
	public boolean applyBleed(SpellContext context, LivingEntity target, double perStackDamage, boolean deepCut) {
		if (context == null || target == null || context.caster() == null) {
			return false;
		}
		if (target.isRemoved() || !target.isAlive() || target.isSpectator()) {
			return false;
		}
		ServerConfig config = context.config();
		ServerLevel level = context.level();
		long now = level.getGameTime();
		StatusKey key = StatusKey.of(target);
		BleedStatus existing = bleeds.get(key);
		boolean active = existing != null && now <= existing.expiryTick();
		if (!active && !hasCapacity(config, bleeds.containsKey(key))) {
			return false;
		}
		ServerConfig.Spells spells = config.spells;
		int maxStacks = clamp(config.caps.maxBleedStacksPerTarget, 1, ServerConfig.HARD_MAX_BLEED_STACKS_PER_TARGET);
		int interval = clamp(spells.rendBleedIntervalTicks, 10, 100);
		int baseDuration = clamp(spells.rendBleedDurationTicks, 20, 600);
		int bonusDuration = deepCut ? clamp(spells.deepCutBonusDurationTicks, 0, 600) : 0;
		int maxDuration = clamp(spells.rendBleedMaxDurationTicks, 20, 1200);
		StatusMath.BleedState previous = active ? existing.state() : null;
		StatusMath.BleedState next = StatusMath.applyBleed(
				previous, now, perStackDamage, maxStacks, baseDuration, bonusDuration, maxDuration, interval);
		bleeds.put(key, new BleedStatus(
				key,
				context.caster().getUUID(),
				context.pageId(),
				context.caster(),
				next.perStackDamage(),
				next.stacks(),
				next.expiryTick(),
				next.nextPulseTick()));
		lastServer = level.getServer();
		return true;
	}

	/** Applies/refreshes non-stacking Sunder armor break as a transient modifier. */
	public boolean applySunder(SpellContext context, LivingEntity target) {
		if (context == null || target == null || context.caster() == null) {
			return false;
		}
		if (target.isRemoved() || !target.isAlive() || target.isSpectator()) {
			return false;
		}
		ServerConfig config = context.config();
		double reduction = config.spells.sunderArmorReduction;
		int duration = clamp(config.spells.sunderDurationTicks, 20, StatusMath.MAX_SUNDER_DURATION_TICKS);
		if (!Double.isFinite(reduction) || reduction <= 0.0 || duration <= 0) {
			return false;
		}
		AttributeInstance armor = target.getAttribute(Attributes.ARMOR);
		if (armor == null || armor.getValue() <= 0.0) {
			return false;
		}
		StatusKey key = StatusKey.of(target);
		if (!sunders.containsKey(key) && !hasCapacity(config, false)) {
			return false;
		}
		ServerLevel level = context.level();
		long now = level.getGameTime();
		StatusMath.SunderState next = StatusMath.applySunder(now, duration);
		armor.removeModifier(StatusMath.SUNDER_MODIFIER_ID);
		AttributeModifier modifier = StatusMath.sunderModifier(reduction);
		armor.addTransientModifier(modifier);
		sunders.put(key, new SunderStatus(
				key,
				context.caster().getUUID(),
				context.caster(),
				next.expiryTick()));
		lastServer = level.getServer();
		return true;
	}

	/** Processes bleed pulses and Sunder expiry over a bounded snapshot of active statuses. */
	public void tick(MinecraftServer server, long now) {
		if (server == null) {
			return;
		}
		lastServer = server;
		ServerConfig config = VoiceSorcery.serverConfig();
		int interval = clamp(config.spells.rendBleedIntervalTicks, 10, 100);

		List<Map.Entry<StatusKey, BleedStatus>> bleedSnapshot = new ArrayList<>(bleeds.entrySet());
		for (Map.Entry<StatusKey, BleedStatus> entry : bleedSnapshot) {
			StatusKey key = entry.getKey();
			BleedStatus status = entry.getValue();
			if (bleeds.get(key) != status) {
				continue;
			}
			ResolvedTarget resolved = resolve(server, key);
			if (resolved == null) {
				bleeds.remove(key);
				continue;
			}
			LivingEntity target = resolved.living();
			if (!target.isAlive() || target.isRemoved() || target.isSpectator()) {
				bleeds.remove(key);
				continue;
			}
			if (now > status.expiryTick()) {
				bleeds.remove(key);
				continue;
			}
			ServerPlayer caster = resolveCaster(server, resolved.level(), status.casterId(), status.casterRef());
			if (caster == null || !SpellTargeting.isEligible(caster, target, config)) {
				bleeds.remove(key);
				continue;
			}
			if (now >= status.nextPulseTick()) {
				double damage = status.stacks() * status.perStackDamage();
				if (Double.isFinite(damage) && damage > 0.0) {
					target.hurtServer(resolved.level(), ModDamageTypes.rend(resolved.level(), caster), (float) damage);
				}
				if (!target.isAlive() || target.isRemoved()) {
					bleeds.remove(key);
					continue;
				}
				long nextPulse = StatusMath.nextPulseAfter(status.nextPulseTick(), now, interval);
				bleeds.put(key, status.withNextPulse(nextPulse));
			}
		}

		List<Map.Entry<StatusKey, SunderStatus>> sunderSnapshot = new ArrayList<>(sunders.entrySet());
		for (Map.Entry<StatusKey, SunderStatus> entry : sunderSnapshot) {
			StatusKey key = entry.getKey();
			SunderStatus status = entry.getValue();
			if (sunders.get(key) != status) {
				continue;
			}
			ResolvedTarget resolved = resolve(server, key);
			if (resolved == null) {
				sunders.remove(key);
				continue;
			}
			LivingEntity target = resolved.living();
			ServerPlayer caster = resolveCaster(server, resolved.level(), status.casterId(), status.casterRef());
			if (!target.isAlive() || target.isRemoved() || target.isSpectator()
					|| now > status.expiryTick()
					|| caster == null
					|| !SpellTargeting.isEligible(caster, target, config)) {
				removeSunderModifier(target);
				sunders.remove(key);
			}
		}
	}

	/** Death of a target removes its statuses; death of a caster drops statuses it owns. */
	public void onDeath(Entity entity) {
		if (entity == null) {
			return;
		}
		LivingEntity living = entity instanceof LivingEntity candidate ? candidate : null;
		removeStatusesForTarget(entity.getUUID(), living);
		removeStatusesOwnedBy(entity.getUUID());
	}

	/** Unloading a target or caster drops associated statuses and Sunder modifiers. */
	public void onUnload(Entity entity) {
		if (entity == null) {
			return;
		}
		LivingEntity living = entity instanceof LivingEntity candidate ? candidate : null;
		removeStatusesForTarget(entity.getUUID(), living);
		removeStatusesOwnedBy(entity.getUUID());
	}

	/** Player logout drops target/owned statuses; owned Sunder modifiers are removed from remaining targets. */
	public void onPlayerLeave(ServerPlayer player) {
		if (player == null) {
			return;
		}
		removeStatusesForTarget(player.getUUID(), player);
		removeStatusesOwnedBy(player.getUUID());
	}

	/** Guard against stray persistent Sunder modifiers on entity load. */
	public void onEntityLoad(Entity entity) {
		if (entity instanceof LivingEntity living) {
			removeSunderModifier(living);
		}
	}

	/** Clears all statuses, restoring Sunder armor modifiers on loaded targets first. */
	public void clear() {
		if (lastServer != null) {
			Set<StatusKey> keys = new HashSet<>(sunders.keySet());
			for (StatusKey key : keys) {
				ResolvedTarget resolved = resolve(lastServer, key);
				if (resolved != null) {
					removeSunderModifier(resolved.living());
				}
			}
		}
		bleeds.clear();
		sunders.clear();
		lastServer = null;
	}

	private void removeStatusesForTarget(UUID targetId, @Nullable LivingEntity targetEntity) {
		Iterator<Map.Entry<StatusKey, BleedStatus>> bleedIterator = bleeds.entrySet().iterator();
		while (bleedIterator.hasNext()) {
			if (bleedIterator.next().getKey().targetId().equals(targetId)) {
				bleedIterator.remove();
			}
		}
		Iterator<Map.Entry<StatusKey, SunderStatus>> sunderIterator = sunders.entrySet().iterator();
		while (sunderIterator.hasNext()) {
			Map.Entry<StatusKey, SunderStatus> entry = sunderIterator.next();
			if (!entry.getKey().targetId().equals(targetId)) {
				continue;
			}
			if (targetEntity != null) {
				removeSunderModifier(targetEntity);
			} else if (lastServer != null) {
				ResolvedTarget resolved = resolve(lastServer, entry.getKey());
				if (resolved != null) {
					removeSunderModifier(resolved.living());
				}
			}
			sunderIterator.remove();
		}
	}

	private void removeStatusesOwnedBy(UUID casterId) {
		Iterator<Map.Entry<StatusKey, BleedStatus>> bleedIterator = bleeds.entrySet().iterator();
		while (bleedIterator.hasNext()) {
			BleedStatus status = bleedIterator.next().getValue();
			if (status.casterId().equals(casterId)) {
				bleedIterator.remove();
			}
		}
		Iterator<Map.Entry<StatusKey, SunderStatus>> sunderIterator = sunders.entrySet().iterator();
		while (sunderIterator.hasNext()) {
			Map.Entry<StatusKey, SunderStatus> entry = sunderIterator.next();
			if (!entry.getValue().casterId().equals(casterId)) {
				continue;
			}
			if (lastServer != null) {
				ResolvedTarget resolved = resolve(lastServer, entry.getKey());
				if (resolved != null) {
					removeSunderModifier(resolved.living());
				}
			}
			sunderIterator.remove();
		}
	}

	private static void removeSunderModifier(LivingEntity target) {
		AttributeInstance armor = target.getAttribute(Attributes.ARMOR);
		if (armor != null) {
			armor.removeModifier(StatusMath.SUNDER_MODIFIER_ID);
		}
	}

	private boolean hasCapacity(ServerConfig config, boolean replacingExistingKey) {
		if (replacingExistingKey) {
			return true;
		}
		int cap = clamp(config.caps.maxActiveStatuses, 1, ServerConfig.HARD_MAX_ACTIVE_STATUSES);
		return activeStatusCount() < cap;
	}

	private static @Nullable ResolvedTarget resolve(MinecraftServer server, StatusKey key) {
		ServerLevel level = server.getLevel(key.dimension());
		if (level == null) {
			return null;
		}
		Entity entity = level.getEntity(key.entityId());
		if (entity == null || !entity.getUUID().equals(key.targetId())) {
			return null;
		}
		if (!(entity instanceof LivingEntity living)) {
			return null;
		}
		return new ResolvedTarget(level, living);
	}

	private static @Nullable ServerPlayer resolveCaster(
			MinecraftServer server,
			ServerLevel level,
			UUID casterId,
			@Nullable ServerPlayer casterRef
	) {
		ServerPlayer online = server.getPlayerList().getPlayer(casterId);
		if (online != null && !online.isRemoved()) {
			return online;
		}
		Entity loaded = level.getEntity(casterId);
		if (loaded instanceof ServerPlayer player && !player.isRemoved()) {
			return player;
		}
		if (casterRef != null && !casterRef.isRemoved() && casterRef.getUUID().equals(casterId)) {
			return casterRef;
		}
		return null;
	}

	// ---- Read-only diagnostics and bounded test hooks ----

	public int activeStatusCount() {
		return bleeds.size() + sunders.size();
	}

	public int bleedStatusCount() {
		return bleeds.size();
	}

	public int sunderStatusCount() {
		return sunders.size();
	}

	public int bleedStacks(LivingEntity target) {
		if (target == null) {
			return 0;
		}
		BleedStatus status = bleeds.get(StatusKey.of(target));
		return status == null ? 0 : status.stacks();
	}

	public @Nullable StatusMath.BleedState bleedState(LivingEntity target) {
		if (target == null) {
			return null;
		}
		BleedStatus status = bleeds.get(StatusKey.of(target));
		return status == null ? null : status.state();
	}

	public boolean hasBleed(LivingEntity target) {
		return target != null && bleeds.containsKey(StatusKey.of(target));
	}

	public boolean hasSunder(LivingEntity target) {
		return target != null && sunders.containsKey(StatusKey.of(target));
	}

	public boolean hasSunderModifier(LivingEntity target) {
		if (target == null) {
			return false;
		}
		AttributeInstance armor = target.getAttribute(Attributes.ARMOR);
		return armor != null && armor.getModifier(StatusMath.SUNDER_MODIFIER_ID) != null;
	}

	/**
	 * Test-only hook: tracks a bleed state for an entity id that may not be
	 * loaded, so world self-tests can prove tick resolution drops it without
	 * loading chunks.
	 */
	public boolean trackOrphanBleedForTest(
			ResourceKey<Level> dimension,
			int entityId,
			UUID targetId,
			double perStackDamage,
			int stacks,
			long expiryTick,
			long nextPulseTick
	) {
		if (bleeds.size() + sunders.size() >= ServerConfig.HARD_MAX_ACTIVE_STATUSES) {
			return false;
		}
		StatusKey key = new StatusKey(dimension, targetId, entityId);
		if (bleeds.containsKey(key) || sunders.containsKey(key)) {
			return false;
		}
		bleeds.put(key, new BleedStatus(
				key, new UUID(0L, 0L), null, null, perStackDamage, stacks, expiryTick, nextPulseTick));
		return true;
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}
}
