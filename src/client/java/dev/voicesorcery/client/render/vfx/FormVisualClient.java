package dev.voicesorcery.client.render.vfx;

import java.util.List;
import java.util.Objects;

import dev.voicesorcery.client.input.CastInputController;
import dev.voicesorcery.client.render.vfx.FormVisualManager.ParticleSpawn;
import dev.voicesorcery.client.voice.ClientConfig;
import dev.voicesorcery.network.FormVisualS2C;
import dev.voicesorcery.registry.ModSounds;
import dev.voicesorcery.vfx.EffectVisualProfile;
import dev.voicesorcery.vfx.EffectVisualProfiles;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Client glue for form visuals: receives bounded cosmetic payloads, advances
 * the pure {@link FormVisualManager} clock, spawns its capped vanilla particle
 * accents (with distance culling), plays the reused impact sound hook, and
 * clears local state on disconnect, world/dimension change, or stop.
 */
public final class FormVisualClient {
	public static final double MAX_PARTICLE_DISTANCE = 64.0;
	private static final FormVisualManager MANAGER = new FormVisualManager();
	private static @Nullable ClientConfig config;
	private static @Nullable ClientLevel lastLevel;
	private static @Nullable ResourceKey<Level> lastDimension;
	private static long localTick;

	private FormVisualClient() {
	}

	public static void init(ClientConfig clientConfig) {
		config = clientConfig;
		clear();
	}

	public static FormVisualManager manager() {
		return MANAGER;
	}

	public static long localTick() {
		return localTick;
	}

	public static ClientConfig.VfxDetail currentDetail() {
		CastInputController controller = CastInputController.instance();
		ClientConfig active = controller != null ? controller.config() : config;
		return active == null ? ClientConfig.VfxDetail.FULL : active.vfxDetail();
	}

	/** Handles an incoming cosmetic server event on the client thread. */
	public static void accept(FormVisualS2C payload) {
		if (payload == null) {
			return;
		}
		ClientConfig.VfxDetail detail = currentDetail();
		Minecraft client = Minecraft.getInstance();
		double viewerX = Double.NaN;
		double viewerY = Double.NaN;
		double viewerZ = Double.NaN;
		if (client != null && client.player != null) {
			Vec3 viewer = client.player.position();
			viewerX = viewer.x;
			viewerY = viewer.y;
			viewerZ = viewer.z;
		}
		route(MANAGER, ActiveSpellVfxClient.manager(), payload, localTick, detail,
				viewerX, viewerY, viewerZ);
		if (payload.action() == FormVisualS2C.Action.IMPACT && detail != ClientConfig.VfxDetail.OFF
				&& client != null && client.level != null && client.player != null) {
			playImpactHook(client.level, client.player.position(), payload, detail);
		}
	}

	/**
	 * Single-dispatch router: all 9 forms plus chain/detonate event forms
	 * (beam/chain/flick/cone/split/pierce/zone/blink/detonate/sigil/ward/
	 * skyfall/aura) go exclusively to the new manager. Never mirrors a migrated
	 * event into the legacy path, even when the new path ignores it under
	 * {@code OFF}.
	 */
	static boolean route(FormVisualManager legacy, ActiveSpellVfxManager active, FormVisualS2C payload,
			long tick, ClientConfig.VfxDetail detail, double viewerX, double viewerY, double viewerZ) {
		if (payload == null) {
			return false;
		}
		if (ActiveSpellVfxManager.ownsForm(payload.form())) {
			return active != null && active.accept(payload, tick, detail, viewerX, viewerY, viewerZ);
		}
		return legacy != null && legacy.accept(payload, tick, detail, viewerX, viewerY, viewerZ);
	}

	private static void playImpactHook(ClientLevel level, Vec3 listener, FormVisualS2C payload,
			ClientConfig.VfxDetail detail) {
		if (payload.form() != null && (payload.form().trim().equalsIgnoreCase("ward")
				|| payload.form().trim().equalsIgnoreCase("aura"))) {
			// Ward block audio is preserved through the SpellFeedback "ward_block"
			// cue; Aura had no prior impact sound. Skip the generic FormVisual
			// impact sound to avoid adding/doubling audio.
			return;
		}
		Vec3 point = new Vec3(payload.x(), payload.y(), payload.z());
		if (listener.distanceToSqr(point) > MAX_PARTICLE_DISTANCE * MAX_PARTICLE_DISTANCE) {
			return;
		}
		EffectVisualProfile profile = EffectVisualProfiles.resolvePath(payload.effect(), payload.mutation());
		SoundEvent sound = switch (profile.impactSound()) {
			case EMBER -> ModSounds.EMBER_IMPACT;
			case GALE -> ModSounds.GALE_BURST;
			case RIME -> ModSounds.RIME_FROST;
			case SHOCK -> ModSounds.SHOCK_IMPACT;
			case REND -> ModSounds.REND_IMPACT;
			case QUAKE -> ModSounds.GALE_BURST;
			case ARCANE -> ModSounds.FLICK_IMPACT;
		};
		try {
			level.playLocalSound(point.x, point.y, point.z, sound, SoundSource.PLAYERS,
					detail == ClientConfig.VfxDetail.FULL ? 0.55f : 0.32f, 1.0f, false);
		} catch (RuntimeException exception) {
			// Audio is cosmetic; never let a sound failure affect rendering.
		}
	}

	/** Client end-tick: lifecycle cleanup, timeline advance, and capped particles. */
	public static void tick(Minecraft client) {
		if (client == null) {
			return;
		}
		ClientLevel level = client.level;
		if (level == null) {
			if (lastLevel != null || MANAGER.activeCount() > 0 || MANAGER.oneShotCount() > 0
					|| ActiveSpellVfxClient.manager().activeCount() > 0
					|| ActiveSpellVfxClient.manager().oneShotCount() > 0) {
				clear();
			}
			return;
		}
		ResourceKey<Level> dimension = level.dimension();
		if (level != lastLevel || !Objects.equals(dimension, lastDimension)) {
			clear();
			lastLevel = level;
			lastDimension = dimension;
		}
		ActiveSpellVfxClient.onWorldOrDimensionChange(level, dimension);
		localTick++;
		ClientConfig.VfxDetail detail = currentDetail();
		ActiveSpellVfxClient.tick(client, localTick, detail);
		List<ParticleSpawn> spawns = MANAGER.tick(localTick, detail);
		if (detail == ClientConfig.VfxDetail.OFF || spawns.isEmpty()) {
			return;
		}
		Vec3 center = client.player != null ? client.player.position() : Vec3.ZERO;
		double maxDistanceSq = MAX_PARTICLE_DISTANCE * MAX_PARTICLE_DISTANCE;
		for (ParticleSpawn spawn : spawns) {
			double dx = spawn.x() - center.x;
			double dy = spawn.y() - center.y;
			double dz = spawn.z() - center.z;
			if (dx * dx + dy * dy + dz * dz > maxDistanceSq) {
				continue;
			}
			ParticleOptions option = particleType(spawn.particle());
			level.addParticle(option, spawn.x(), spawn.y(), spawn.z(),
					spawn.vx(), spawn.vy(), spawn.vz());
		}
	}

	private static ParticleOptions particleType(EffectVisualProfile.AccentParticle particle) {
		if (particle == null) {
			return ParticleTypes.ENCHANT;
		}
		return switch (particle) {
			case FLAME -> ParticleTypes.FLAME;
			case LAVA -> ParticleTypes.LAVA;
			case WIND_GUST -> ParticleTypes.SMALL_GUST;
			case CLOUD -> ParticleTypes.CLOUD;
			case SNOWFLAKE -> ParticleTypes.SNOWFLAKE;
			case SNOWBALL -> ParticleTypes.ITEM_SNOWBALL;
			case ELECTRIC_SPARK -> ParticleTypes.ELECTRIC_SPARK;
			case END_ROD -> ParticleTypes.END_ROD;
			case CRIT -> ParticleTypes.CRIT;
			case ENCHANTED_HIT -> ParticleTypes.ENCHANTED_HIT;
			case PORTAL -> ParticleTypes.REVERSE_PORTAL;
			case ENCHANT -> ParticleTypes.ENCHANT;
		};
	}

	public static void clear() {
		MANAGER.clear();
		ActiveSpellVfxClient.clear();
		localTick = 0L;
		lastLevel = null;
		lastDimension = null;
	}

	/** Disconnect cleanup for both legacy and migrated VFX managers. */
	public static void onDisconnect() {
		clear();
		ActiveSpellVfxClient.onDisconnect();
	}

	/** Client stop cleanup for both legacy and migrated VFX managers. */
	public static void onClientStop() {
		clear();
		ActiveSpellVfxClient.onClientStop();
	}
}
