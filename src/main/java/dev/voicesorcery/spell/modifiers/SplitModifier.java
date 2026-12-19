package dev.voicesorcery.spell.modifiers;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import java.util.Objects;
import java.util.UUID;

import dev.voicesorcery.spell.FlickProjectile;
import dev.voicesorcery.word.FormWord;
import dev.voicesorcery.word.WordRegistry;

import java.util.List;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Split modifier: spawns at most two short-lived child Flick projectiles at
 * 60% child power. Children never split again. Compatibility comes from
 * {@link FormWord#isProjectileProducing()} and
 * {@link FormWord#supportsModifier(Identifier)} metadata rather than a
 * hard-coded Form check, so future projectile-producing Forms can opt in.
 */
public final class SplitModifier {
	public static final int HARD_MAX_CHILDREN = 2;

	private SplitModifier() {
	}

	/** Metadata gate: only projectile-producing Forms declaring Split opt in. */
	public static boolean supportsSplit(@Nullable FormWord form) {
		return form != null
				&& form.isProjectileProducing()
				&& form.supportsModifier(WordRegistry.SPLIT);
	}

	/** Pure metadata path used by runtime and tests for future projectile Forms. */
	public static boolean shouldSplit(@Nullable FormWord form, @Nullable List<Identifier> modifiers) {
		return supportsSplit(form)
				&& modifiers != null
				&& modifiers.contains(WordRegistry.SPLIT);
	}

	/** Runtime gate for a forged Blueprint. */
	public static boolean shouldSplit(@Nullable Blueprint blueprint) {
		if (blueprint == null) {
			return false;
		}
		FormWord form = WordRegistry.form(blueprint.form()).orElse(null);
		return shouldSplit(form, blueprint.modifiers());
	}

	public static int spawnChildren(
			ServerLevel level,
			ServerPlayer caster,
			Blueprint blueprint,
			Vec3 impactPosition,
			Vec3 parentVelocity,
			SpellPower parentPower
	) {
		return spawnChildren(level, caster, blueprint, impactPosition, parentVelocity, parentPower, null, null);
	}

	public static int spawnChildren(
			ServerLevel level,
			ServerPlayer caster,
			Blueprint blueprint,
			Vec3 impactPosition,
			Vec3 parentVelocity,
			SpellPower parentPower,
			@Nullable UUID pageId,
			@Nullable UUID castId
	) {
		Objects.requireNonNull(parentPower, "parentPower");
		ServerConfig config = VoiceSorcery.serverConfig();
		int children = Math.min(config.caps.maxSplitChildrenPerProjectile, HARD_MAX_CHILDREN);
		if (children <= 0) {
			return 0;
		}
		double speed = parentVelocity.length();
		if (speed < 0.05) {
			speed = config.spells.flickSpeed;
		}
		Vec3 baseDirection = parentVelocity.lengthSqr() > 1.0E-8
				? parentVelocity.normalize()
				: caster.getLookAngle().normalize();
		if (baseDirection.lengthSqr() < 1.0E-8) {
			baseDirection = new Vec3(0.0, 0.0, 1.0);
		}
		double spreadRadians = Math.toRadians(config.spells.splitSpreadDegrees);
		SpellPower childPower = parentPower.scale(config.spells.splitChildPotency);
		int spawned = 0;
		for (int i = 0; i < children; i++) {
			double angle = children == 1
					? 0.0
					: (i == 0 ? spreadRadians : -spreadRadians);
			double cos = Math.cos(angle);
			double sin = Math.sin(angle);
			Vec3 direction = new Vec3(
					baseDirection.x * cos - baseDirection.z * sin,
					baseDirection.y,
					baseDirection.x * sin + baseDirection.z * cos
			).normalize();
			FlickProjectile child = FlickProjectile.spawn(
					level,
					caster,
					blueprint,
					childPower,
					false,
					config.spells.splitChildLifetimeTicks,
					impactPosition,
					direction.scale(speed),
					pageId,
					castId
			);
			if (child != null) {
				spawned++;
				VoiceSorcery.castService().recordSplitChildSpawned();
			}
		}
		return spawned;
	}
}
