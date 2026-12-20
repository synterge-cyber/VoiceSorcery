package dev.voicesorcery.spell.modifiers;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.spell.FormVisualEvents;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Pierce Modifier rules shared by the Flick projectile and Beam ray. Target
 * index 0 is primary at full potency; later targets are non-primary with
 * {@code pierceFalloff^index} potency, bounded by the configured/hard cap.
 * Pierce is metadata-compatible only with Flick and Beam (see FormWord).
 */
public final class PierceModifier {
	private PierceModifier() {
	}

	public static boolean isActive(@Nullable Blueprint blueprint) {
		return blueprint != null && blueprint.modifiers().contains(WordRegistry.PIERCE);
	}

	/** Effective pierced-target cap, clamped to the hard ceiling. */
	public static int maxTargets(ServerConfig config) {
		if (config == null || config.caps == null) {
			return 1;
		}
		int configured = config.caps.maxPierceTargets;
		return Math.max(1, Math.min(ServerConfig.HARD_MAX_PIERCE_TARGETS, configured));
	}

	/** Potency for a zero-based hit index (0 = full 1.0, i > 0 = pierceFalloff^i). */
	public static double potency(ServerConfig config, int index) {
		if (index <= 0) {
			return 1.0;
		}
		double falloff = config == null || config.spells == null ? 0.7 : config.spells.pierceFalloff;
		if (!Double.isFinite(falloff)) {
			falloff = 0.7;
		}
		falloff = Math.max(0.1, Math.min(1.0, falloff));
		return Math.pow(falloff, index);
	}

	/**
	 * Cosmetic-only directional breakthrough visual at a hit point using the
	 * active Effect material. Broadcast range scales with the resolved extent.
	 */
	public static void emitPierceVisual(ServerLevel level, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 point, Vec3 direction, double extent,
			int count, int weight, double visualMagnitude) {
		if (level == null || point == null) {
			return;
		}
		double safeExtent = Double.isFinite(extent) ? Math.max(0.0, extent) : 0.0;
		int safeCount = Math.max(1, Math.min(64, count));
		long visualId = FormVisualEvents.nextVisualId();
		FormVisualEvents.sendNearby(level, point, () -> FormVisualEvents.pierce(
				visualId, effect, mutation, point, direction, safeExtent, safeCount,
				weight, visualMagnitude), safeExtent);
	}
}
