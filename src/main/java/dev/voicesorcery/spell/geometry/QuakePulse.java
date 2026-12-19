package dev.voicesorcery.spell.geometry;

import java.util.Objects;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.spell.SpellContext;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Pure Quake pulse sphere centered at the Form's impact point with radius from
 * the shared area-radius formula. Every Quake mutation keeps this sphere
 * shape; Aftershock adds an implosion phase before its delayed pulse and
 * Concussion changes the stagger/Weakness outcome instead of the geometry.
 */
public final class QuakePulse {
	private static final Vec3 FALLBACK_DIRECTION = new Vec3(0.0, 0.0, 1.0);
	private static final double EPSILON = 1.0E-9;

	public record Pulse(
			Vec3 center,
			Vec3 direction,
			double radius
	) {
		public Pulse {
			Objects.requireNonNull(center, "center");
			direction = normalize(direction);
			radius = sanitize(radius);
		}

		public AABB queryBox() {
			return new AABB(center, center).inflate(radius + 2.0);
		}

		public boolean contains(Vec3 targetCenter, double targetWidth, @Nullable AABB targetBox) {
			if (targetCenter == null) {
				return false;
			}
			if (radius <= 0.0) {
				return false;
			}
			double reach = radius + Math.max(0.0, targetWidth) * 0.5;
			return targetCenter.distanceToSqr(center) <= reach * reach + EPSILON;
		}

		public boolean contains(Vec3 targetCenter, double targetWidth) {
			return contains(targetCenter, targetWidth, null);
		}

		public boolean contains(AABB targetBox) {
			if (targetBox == null) {
				return false;
			}
			Vec3 boxCenter = targetBox.getCenter();
			double width = Math.max(targetBox.getXsize(), targetBox.getZsize());
			return contains(boxCenter, width, null);
		}
	}

	private QuakePulse() {
	}

	public static Pulse of(SpellContext context, Vec3 center, Vec3 direction) {
		return forBlueprint(context.blueprint(), context.config(), center, direction);
	}

	public static Pulse forBlueprint(Blueprint blueprint, ServerConfig config, Vec3 center, Vec3 direction) {
		Objects.requireNonNull(blueprint, "blueprint");
		Objects.requireNonNull(config, "config");
		Objects.requireNonNull(center, "center");
		Vec3 dir = normalize(direction);
		double radius = EffectApplier.areaRadius(blueprint, config);
		return new Pulse(center, dir, radius);
	}

	private static Vec3 normalize(@Nullable Vec3 direction) {
		if (direction == null || direction.lengthSqr() < 1.0E-8) {
			return FALLBACK_DIRECTION;
		}
		return direction.normalize();
	}

	private static double sanitize(double value) {
		return Double.isFinite(value) && value > 0.0 ? value : 0.0;
	}
}
