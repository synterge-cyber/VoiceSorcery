package dev.voicesorcery.client.render;

import dev.voicesorcery.network.SpellFeedbackS2C;
import dev.voicesorcery.registry.ModSounds;
import dev.voicesorcery.spell.FlickProjectile;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * Client-only visual particle trails and spell feedback cues. Bounded to a
 * couple of trail particles per projectile every other tick and at most 10
 * burst particles per feedback event; no gameplay state is derived from
 * visuals. All feedback is purely cosmetic and client-side.
 */
public final class ParticleTrails {
	private ParticleTrails() {
	}

	public static void flickTrail(FlickProjectile projectile) {
		if (projectile == null || projectile.level() == null || !projectile.level().isClientSide()) {
			return;
		}
		if ((projectile.tickCount + projectile.getId()) % 2 != 0) {
			return;
		}
		Vec3 position = projectile.position();
		Vec3 velocity = projectile.getDeltaMovement();
		double backX = position.x - velocity.x * 0.35;
		double backY = position.y - velocity.y * 0.35;
		double backZ = position.z - velocity.z * 0.35;
		net.minecraft.world.level.Level level = projectile.level();
		level.addParticle(ParticleTypes.ENCHANT, backX, backY, backZ, 0.0, 0.02, 0.0);
		if ((projectile.tickCount % 4) == 0) {
			level.addParticle(ParticleTypes.END_ROD, position.x, position.y, position.z, 0.0, 0.0, 0.0);
		}
	}

	/** Handles a server-broadcast cosmetic spell cue: particles + localized sound. */
	public static void showFeedback(SpellFeedbackS2C payload) {
		if (payload == null) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		if (client == null || client.level == null) {
			return;
		}
		ClientLevel level = client.level;
		Vec3 center = new Vec3(payload.x(), payload.y(), payload.z());
		String kind = payload.kind() == null ? "" : payload.kind();
		String effect = payload.effect() == null ? "" : payload.effect();
		switch (kind) {
			case "flick_cast" -> {
				ring(level, ParticleTypes.ENCHANT, center, 4, 0.18, 0.04);
				playAt(level, ModSounds.FLICK_CAST, center, 0.65f, 1.0f);
			}
			case "impact" -> {
				impactBurst(level, center, effect);
				playAt(level, impactSound(effect), center, 0.8f, 1.0f);
			}
			case "ward" -> {
				ring(level, ParticleTypes.END_ROD, center.add(0.0, 0.9, 0.0), 8, 0.75, 0.02);
				ring(level, ParticleTypes.ENCHANT, center.add(0.0, 0.9, 0.0), 6, 0.6, 0.05);
				playAt(level, ModSounds.WARD_SHIMMER, center, 0.8f, 1.0f);
			}
			case "ward_block" -> {
				for (int i = 0; i < 8; i++) {
					double angle = (Math.PI * 2.0 * i) / 8.0;
					level.addParticle(ParticleTypes.CRIT,
							center.x + Math.cos(angle) * 0.7, center.y + 1.0 + Math.sin(angle) * 0.5,
							center.z + Math.sin(angle) * 0.7,
							Math.cos(angle) * 0.12, 0.08, Math.sin(angle) * 0.12);
				}
				playAt(level, ModSounds.WARD_BLOCK, center, 0.9f, 1.0f);
			}
			case "blink" -> {
				ring(level, ParticleTypes.REVERSE_PORTAL, center.add(0.0, 1.0, 0.0), 8, 0.45, 0.08);
				ring(level, ParticleTypes.END_ROD, center.add(0.0, 1.0, 0.0), 4, 0.3, 0.03);
				playAt(level, ModSounds.BLINK_ARRIVAL, center, 0.8f, 1.0f);
			}
			case "shock_chain" -> {
				ring(level, ParticleTypes.ELECTRIC_SPARK, center, 6, 0.22, 0.06);
				playAt(level, ModSounds.SHOCK_IMPACT, center, 0.6f, 1.35f);
			}
			case "beam_cast" -> {
				ring(level, ParticleTypes.END_ROD, center, 6, 0.16, 0.05);
				ring(level, ParticleTypes.ENCHANT, center, 4, 0.22, 0.02);
				playAt(level, ModSounds.FLICK_CAST, center, 0.7f, 1.25f);
			}
			case "cone_cast" -> {
				ring(level, ParticleTypes.SMALL_GUST, center, 8, 0.4, 0.08);
				playAt(level, ModSounds.GALE_BURST, center, 0.65f, 1.15f);
			}
			case "quake_pulse" -> {
				ring(level, ParticleTypes.CLOUD, center, 10, 0.7, 0.08);
				ring(level, ParticleTypes.CRIT, center, 6, 0.4, 0.05);
				playAt(level, ModSounds.GALE_BURST, center, 0.85f, 0.7f);
			}
			case "modifier_chain" -> {
				// Visual arc is rendered by ActiveSpellVfxClient/ChainGeometryBuilder;
				// keep the existing localized impact audio unchanged.
				playAt(level, ModSounds.SHOCK_IMPACT, center, 0.6f, 1.35f);
			}
			case "modifier_detonate" -> {
				impactBurst(level, center, effect);
				playAt(level, impactSound(effect), center, 0.85f, 0.95f);
			}
			case "damage_immune" -> {
				ring(level, ParticleTypes.SMOKE, center, 4, 0.22, 0.02);
				playAt(level, ModSounds.WARD_BLOCK, center, 0.45f, 0.75f);
			}
			case "damage_resisted" -> {
				ring(level, ParticleTypes.CRIT, center, 4, 0.2, 0.02);
				playAt(level, ModSounds.FLICK_IMPACT, center, 0.5f, 0.7f);
			}
			default -> {
				// Unknown cue: ignore safely so a newer server cannot crash an older client.
			}
		}
	}

	private static void impactBurst(ClientLevel level, Vec3 center, String effect) {
		ParticleOptions primary = switch (effect) {
			case "ember" -> ParticleTypes.FLAME;
			case "gale" -> ParticleTypes.SMALL_GUST;
			case "rime" -> ParticleTypes.SNOWFLAKE;
			case "shock" -> ParticleTypes.ELECTRIC_SPARK;
			case "rend" -> ParticleTypes.CRIT;
			case "quake" -> ParticleTypes.CLOUD;
			default -> ParticleTypes.ENCHANT;
		};
		ParticleOptions secondary = switch (effect) {
			case "ember" -> ParticleTypes.LAVA;
			case "gale" -> ParticleTypes.CLOUD;
			case "rime" -> ParticleTypes.ITEM_SNOWBALL;
			case "shock" -> ParticleTypes.END_ROD;
			case "rend" -> ParticleTypes.ENCHANTED_HIT;
			case "quake" -> ParticleTypes.CRIT;
			default -> ParticleTypes.END_ROD;
		};
		ring(level, primary, center, 8, 0.28, 0.05);
		ring(level, secondary, center, 2, 0.18, 0.02);
	}

	private static SoundEvent impactSound(String effect) {
		return switch (effect) {
			case "ember" -> ModSounds.EMBER_IMPACT;
			case "gale" -> ModSounds.GALE_BURST;
			case "rime" -> ModSounds.RIME_FROST;
			case "shock" -> ModSounds.SHOCK_IMPACT;
			case "rend" -> ModSounds.REND_IMPACT;
			case "quake" -> ModSounds.GALE_BURST;
			default -> ModSounds.FLICK_IMPACT;
		};
	}

	private static void ring(ClientLevel level, ParticleOptions option, Vec3 center, int count, double radius,
			double speed) {
		int bounded = Math.max(1, Math.min(10, count));
		for (int i = 0; i < bounded; i++) {
			double angle = (Math.PI * 2.0 * i) / bounded;
			level.addParticle(option,
					center.x + Math.cos(angle) * radius,
					center.y + 0.1 + Math.sin(angle * 2.0) * 0.08,
					center.z + Math.sin(angle) * radius,
					Math.cos(angle) * speed,
					0.04,
					Math.sin(angle) * speed);
		}
	}

	private static void playAt(ClientLevel level, SoundEvent event, Vec3 center, float volume, float pitch) {
		if (event == null) {
			return;
		}
		try {
			level.playLocalSound(center.x, center.y, center.z, event, SoundSource.PLAYERS, volume, pitch, false);
		} catch (RuntimeException exception) {
			// Audio is cosmetic; never let a sound failure affect rendering or gameplay.
		}
	}
}
