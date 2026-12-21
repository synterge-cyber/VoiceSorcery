package dev.voicesorcery.client.render.vfx;

/**
 * Pure-Java animation phase mapping for GeckoLib hybrid forms. Lifecycle maps
 * to {@code spawn} (played once and held), {@code idle} (looping while active),
 * and {@code trigger} (played once on PULSE/IMPACT and held for its duration).
 * Kept free of GeckoLib/Minecraft imports so phase transitions can be unit
 * tested directly.
 */
public final class GeckoAnimationState {
	public static final float SIGIL_SPAWN_SECONDS = 0.35f;
	public static final float SIGIL_TRIGGER_SECONDS = 0.40f;
	public static final float WARD_SPAWN_SECONDS = 0.30f;
	public static final float WARD_TRIGGER_SECONDS = 0.35f;
	public static final float SKYFALL_SPAWN_SECONDS = 0.30f;
	public static final float SKYFALL_TRIGGER_SECONDS = 0.35f;
	public static final float AURA_SPAWN_SECONDS = 0.40f;
	public static final float AURA_TRIGGER_SECONDS = 0.35f;

	public static final String MODEL_SIGIL = "sigil_rings";
	public static final String MODEL_WARD = "ward_plate";
	public static final String MODEL_SKYFALL = "skyfall_meteor";
	public static final String MODEL_AURA = "aura_shards";

	public enum Phase {
		SPAWN,
		IDLE,
		TRIGGER
	}

	private GeckoAnimationState() {
	}

	public static float spawnDurationSeconds(String modelId) {
		if (MODEL_SIGIL.equals(modelId)) {
			return SIGIL_SPAWN_SECONDS;
		}
		if (MODEL_WARD.equals(modelId)) {
			return WARD_SPAWN_SECONDS;
		}
		if (MODEL_SKYFALL.equals(modelId)) {
			return SKYFALL_SPAWN_SECONDS;
		}
		if (MODEL_AURA.equals(modelId)) {
			return AURA_SPAWN_SECONDS;
		}
		return 0.30f;
	}

	public static float triggerDurationSeconds(String modelId) {
		if (MODEL_SIGIL.equals(modelId)) {
			return SIGIL_TRIGGER_SECONDS;
		}
		if (MODEL_WARD.equals(modelId)) {
			return WARD_TRIGGER_SECONDS;
		}
		if (MODEL_SKYFALL.equals(modelId)) {
			return SKYFALL_TRIGGER_SECONDS;
		}
		if (MODEL_AURA.equals(modelId)) {
			return AURA_TRIGGER_SECONDS;
		}
		return 0.35f;
	}

	/**
	 * Resolves the current animation phase. A fresh visual starts in
	 * {@code SPAWN}, moves to looping {@code IDLE} once the spawn clip has
	 * finished, and briefly enters {@code TRIGGER} on PULSE/IMPACT before
	 * returning to {@code IDLE}. Ending visuals can still play a trigger clip
	 * (e.g. Ward block recoil) while the renderer fades/collapses them.
	 */
	public static Phase phaseFor(float ageSeconds, float triggerAgeSeconds, float spawnSeconds,
			float triggerSeconds, boolean ending) {
		float age = Float.isFinite(ageSeconds) ? Math.max(0.0f, ageSeconds) : 0.0f;
		float spawn = Float.isFinite(spawnSeconds) ? Math.max(0.001f, spawnSeconds) : 0.30f;
		float trigger = Float.isFinite(triggerSeconds) ? Math.max(0.001f, triggerSeconds) : 0.35f;
		if (Float.isFinite(triggerAgeSeconds)
				&& triggerAgeSeconds >= 0.0f && triggerAgeSeconds < trigger) {
			return Phase.TRIGGER;
		}
		if (age < spawn) {
			return Phase.SPAWN;
		}
		return Phase.IDLE;
	}

	/** Convenience overload using the per-model clip durations. */
	public static Phase phaseFor(String modelId, float ageSeconds, float triggerAgeSeconds, boolean ending) {
		return phaseFor(ageSeconds, triggerAgeSeconds,
				spawnDurationSeconds(modelId), triggerDurationSeconds(modelId), ending);
	}
}
