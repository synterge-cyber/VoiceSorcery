package dev.voicesorcery.spell.status;

import java.util.Objects;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;

/**
 * Pure, deterministic math for server-side combat statuses (Rend bleed and
 * Sunder armor break). Kept free of world/entity access so stack, expiry,
 * pulse-cadence, and modifier rules can be unit-tested directly.
 */
public final class StatusMath {
	/** Fixed modifier id so Sunder can always be replaced/removed and never stacks. */
	public static final Identifier SUNDER_MODIFIER_ID = VoiceSorcery.id("sunder_armor");
	public static final int MAX_SUNDER_DURATION_TICKS = 1200;

	private StatusMath() {
	}

	/** Bounded bleed snapshot for one target. */
	public record BleedState(int stacks, double perStackDamage, long expiryTick, long nextPulseTick) {
		public BleedState {
			if (!Double.isFinite(perStackDamage) || perStackDamage < 0.0) {
				perStackDamage = 0.0;
			}
		}

		public boolean activeAt(long now) {
			return now <= expiryTick;
		}

		public boolean pulseDue(long now) {
			return activeAt(now) && now >= nextPulseTick;
		}
	}

	/** Non-stacking armor-break snapshot for one target. */
	public record SunderState(long expiryTick) {
		public boolean activeAt(long now) {
			return now <= expiryTick;
		}
	}

	/**
	 * Applies one Rend bleed hit. Active statuses gain one stack up to the cap
	 * (including at cap, refresh damage/duration without adding stacks), extend
	 * expiry using the settled max-duration formula, and preserve their pulse
	 * timer. New or expired statuses start at one stack with a fresh pulse timer.
	 */
	public static BleedState applyBleed(
			BleedState current,
			long now,
			double perStackDamage,
			int maxStacks,
			int baseDurationTicks,
			int bonusDurationTicks,
			int maxDurationTicks,
			int intervalTicks
	) {
		int cap = Math.max(1, maxStacks);
		int interval = Math.max(1, intervalTicks);
		boolean active = current != null && current.activeAt(now);
		int priorStacks = active ? Math.max(0, current.stacks()) : 0;
		int stacks = Math.min(cap, priorStacks + 1);

		long duration = Math.max(0L, baseDurationTicks) + Math.max(0L, bonusDurationTicks);
		long base = active ? Math.max(current.expiryTick(), now) : now;
		long expiry = Math.min(saturatedAdd(now, Math.max(0L, maxDurationTicks)),
				saturatedAdd(base, duration));
		long nextPulse = active ? current.nextPulseTick() : saturatedAdd(now, interval);
		double damage = Double.isFinite(perStackDamage) && perStackDamage > 0.0 ? perStackDamage : 0.0;
		return new BleedState(stacks, damage, expiry, nextPulse);
	}

	/** Next pulse tick after a pulse fired at/after {@code now}; missed pulses do not burst. */
	public static long nextPulseAfter(long currentNextPulse, long now, int intervalTicks) {
		int interval = Math.max(1, intervalTicks);
		long next = saturatedAdd(currentNextPulse, interval);
		if (next <= now) {
			next = saturatedAdd(now, interval);
		}
		return next;
	}

	public static boolean isBleedExpired(BleedState state, long now) {
		return state == null || now > state.expiryTick();
	}

	/** Refreshable, non-stacking Sunder expiry clamped to the safe ceiling. */
	public static SunderState applySunder(long now, int durationTicks) {
		int duration = Math.max(0, Math.min(MAX_SUNDER_DURATION_TICKS, durationTicks));
		return new SunderState(saturatedAdd(now, duration));
	}

	public static boolean isSunderExpired(SunderState state, long now) {
		return state == null || now > state.expiryTick();
	}

	/** Fixed-id transient armor modifier; amount is negative fraction of total armor. */
	public static AttributeModifier sunderModifier(double armorReduction) {
		double reduction = Double.isFinite(armorReduction)
				? Math.max(0.0, Math.min(0.8, armorReduction))
				: 0.0;
		return new AttributeModifier(SUNDER_MODIFIER_ID, -reduction,
				AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
	}

	public static Identifier sunderModifierId() {
		Objects.requireNonNull(SUNDER_MODIFIER_ID, "SUNDER_MODIFIER_ID");
		return SUNDER_MODIFIER_ID;
	}

	private static long saturatedAdd(long left, long right) {
		if (right > 0L && left > Long.MAX_VALUE - right) {
			return Long.MAX_VALUE;
		}
		if (right < 0L && left < Long.MIN_VALUE - right) {
			return Long.MIN_VALUE;
		}
		return left + right;
	}
}
