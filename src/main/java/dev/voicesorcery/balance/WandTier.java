package dev.voicesorcery.balance;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.resources.Identifier;

/** The two v0.1 wand tiers. Numeric caps live in {@link BalanceDefaults}. */
public enum WandTier {
	APPRENTICE("apprentice"),
	ADEPT("adept"),
	MASTERS("masters");

	/**
	 * Server-configurable caps for a tier: maximum effective Weight, maximum
	 * Aether, active forged attuned pages, and highest Rank permitted.
	 */
	public record Caps(int weightCap, int maxAether, int attunedPages, int rankCap) {
		public Caps {
			if (weightCap <= 0) {
				throw new IllegalArgumentException("weightCap must be positive");
			}
			if (maxAether < 0) {
				throw new IllegalArgumentException("maxAether must be non-negative");
			}
			if (attunedPages < 0) {
				throw new IllegalArgumentException("attunedPages must be non-negative");
			}
			if (rankCap < 0) {
				throw new IllegalArgumentException("rankCap must be non-negative");
			}
		}
	}

	/**
	 * Per-tier spell power multipliers: one channel for damage and one for
	 * control/utility. Both values must be finite and strictly positive.
	 */
	public record Power(double damage, double control) {
		public Power {
			if (!Double.isFinite(damage) || damage <= 0.0) {
				throw new IllegalArgumentException("damage must be finite and positive");
			}
			if (!Double.isFinite(control) || control <= 0.0) {
				throw new IllegalArgumentException("control must be finite and positive");
			}
		}
	}

	private final String id;

	WandTier(String id) {
		this.id = id;
	}

	public String id() {
		return id;
	}

	public Identifier resourceId() {
		return VoiceSorcery.id(id);
	}
}
