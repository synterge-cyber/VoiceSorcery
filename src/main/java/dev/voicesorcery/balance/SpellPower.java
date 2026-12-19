package dev.voicesorcery.balance;

import java.util.Objects;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.word.WordRegistry;

/**
 * Deterministic, server-authoritative spell power resolved at cast start.
 *
 * <p>Damage and control are separate channels so damage can be tuned for PvE
 * benchmarks without making Gale launch targets absurd distances or Rime slow
 * them for too long. Focus points come from explicit investment: the size
 * dial, a chosen mutation, and the Split modifier, capped at 4. Forms, Effect
 * words, and range levels contribute zero focus points.</p>
 */
public record SpellPower(WandTier tier, double damage, double control, int focusPoints) {
	public static final int MAX_FOCUS_POINTS = 4;

	public SpellPower {
		Objects.requireNonNull(tier, "tier");
		if (!Double.isFinite(damage) || damage < 0.0) {
			throw new IllegalArgumentException("damage must be finite and non-negative");
		}
		if (!Double.isFinite(control) || control < 0.0) {
			throw new IllegalArgumentException("control must be finite and non-negative");
		}
		if (focusPoints < 0) {
			throw new IllegalArgumentException("focusPoints must be non-negative");
		}
	}

	public static SpellPower of(Blueprint blueprint, WandTier tier, BalanceDefaults balance) {
		Objects.requireNonNull(blueprint, "blueprint");
		Objects.requireNonNull(tier, "tier");
		Objects.requireNonNull(balance, "balance");
		if (blueprint.isCantrip()) {
			// The cantrip has no Effect and keeps its own unscaled knockback
			// path; carry a harmless uniform power so the context stays valid.
			return new SpellPower(tier, 1.0, 1.0, 0);
		}
		CompiledSpell compiled = SpellCompiler.compile(blueprint,
				new CompileContext(balance, new ServerConfig(), null)).orThrow();
		return of(compiled, tier, balance);
	}

	/** Shared compiled overload; legacy focus is exact, schema-2 focus is 0 in v0.1.5. */
	public static SpellPower of(CompiledSpell compiled, WandTier tier, BalanceDefaults balance) {
		Objects.requireNonNull(compiled, "compiled");
		Objects.requireNonNull(tier, "tier");
		Objects.requireNonNull(balance, "balance");
		return compiled.powerPlan().resolve(tier, balance);
	}

	public static SpellPower of(SpellDocument document, WandTier tier, BalanceDefaults balance, ServerConfig config) {
		Objects.requireNonNull(document, "document");
		CompiledSpell compiled = SpellCompiler.compile(document,
				new CompileContext(balance, config == null ? new ServerConfig() : config, null)).orThrow();
		return of(compiled, tier, balance);
	}

	/**
	 * Explicit focus rule: size level + 1 for any mutation + 1 for Split,
	 * capped at {@value #MAX_FOCUS_POINTS}. Range, Form, and Effect do not
	 * contribute.
	 */
	public static int focusPoints(Blueprint blueprint, BalanceDefaults balance) {
		Objects.requireNonNull(blueprint, "blueprint");
		Objects.requireNonNull(balance, "balance");
		int points = Math.max(0, blueprint.sizeLevel());
		if (blueprint.mutation() != null) {
			points++;
		}
		if (blueprint.modifiers().contains(WordRegistry.SPLIT)) {
			points++;
		}
		return Math.min(MAX_FOCUS_POINTS, points);
	}

	/** Scales both channels by a child potency exactly once. */
	public SpellPower scale(double childPotency) {
		if (!Double.isFinite(childPotency) || childPotency < 0.0) {
			throw new IllegalArgumentException("childPotency must be finite and non-negative");
		}
		return new SpellPower(tier, damage * childPotency, control * childPotency, focusPoints);
	}
}
