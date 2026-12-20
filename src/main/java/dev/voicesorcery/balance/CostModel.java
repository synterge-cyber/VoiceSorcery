package dev.voicesorcery.balance;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CostPlan;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.spell.plan.EffectiveValueNote;
import dev.voicesorcery.spell.plan.PlanResolver;
import dev.voicesorcery.spell.plan.ResolvedCastPlan;
import dev.voicesorcery.spell.plan.ResolvedOperation;
import dev.voicesorcery.word.EffectWord;
import dev.voicesorcery.word.FormWord;
import dev.voicesorcery.word.ModifierWord;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

/**
 * Pure pricing for valid blueprints using the formulas in section 6.3 of the
 * plan. All numbers come from {@link BalanceDefaults}.
 */
public final class CostModel {
	private final BalanceDefaults balance;

	public CostModel() {
		this(BalanceDefaults.defaults());
	}

	public CostModel(BalanceDefaults balance) {
		this.balance = Objects.requireNonNull(balance, "balance");
	}

	/** Preview returned before committing a forge or cast. */
	public record Preview(
			int weight,
			int aetherCost,
			int channelTicks,
			int cooldownTicks,
			String effectSummary
	) {
	}

	public Preview preview(Blueprint blueprint) {
		Objects.requireNonNull(blueprint, "blueprint");
		CompiledSpell compiled = SpellCompiler.compile(blueprint,
				new CompileContext(balance, new ServerConfig(), null)).orThrow();
		return preview(compiled);
	}

	/** Preview from the shared compiled representation. */
	public Preview preview(CompiledSpell compiled) {
		return preview(compiled, new ServerConfig());
	}

	/** Preview from the shared compiled representation with resolved-plan values. */
	public Preview preview(CompiledSpell compiled, ServerConfig config) {
		Objects.requireNonNull(compiled, "compiled");
		CostPlan plan = compiled.costPlan();
		Blueprint blueprint = compiled.legacyBlueprint();
		String summary;
		if (blueprint == null) {
			ResolvedCastPlan resolved = PlanResolver.resolveProgram(compiled,
					config == null ? new ServerConfig() : config);
			summary = graphSummary(compiled, plan, resolved);
		} else {
			summary = summarize(blueprint, plan.weight(), blueprint.isCantrip());
		}
		return new Preview(plan.weight(), plan.aetherCost(), plan.channelTicks(), plan.cooldownTicks(), summary);
	}

	public Preview preview(SpellDocument document) {
		Objects.requireNonNull(document, "document");
		CompiledSpell compiled = SpellCompiler.compile(document,
				new CompileContext(balance, new ServerConfig(), null)).orThrow();
		return preview(compiled);
	}

	private static String graphSummary(CompiledSpell compiled, CostPlan plan, ResolvedCastPlan resolved) {
		StringBuilder summary = new StringBuilder("Graph spell: weight ").append(plan.weight())
				.append(", ").append(compiled.opCount()).append(" compiled ops");
		if (resolved != null && !resolved.operations().isEmpty()) {
			summary.append("; resolved values: ");
			boolean first = true;
			for (ResolvedOperation operation : resolved.operations()) {
				if (!first) {
					summary.append(" | ");
				}
				first = false;
				summary.append(operation.describeValues());
			}
			for (EffectiveValueNote note : resolved.notes()) {
				summary.append("; technical limit ").append(note.describe());
			}
		}
		if (plan.hasHealthToll()) {
			summary.append("; health toll ").append(plan.healthToll());
		}
		summary.append("; cast cost: aether ").append(plan.aetherCost())
				.append(", channel ").append(plan.channelTicks())
				.append(" ticks, cooldown ").append(plan.cooldownTicks()).append(" ticks");
		summary.append("; maximum if all firings occur: aether ").append(plan.aetherCost());
		summary.append("; breakdown: base weight ").append(plan.weight())
				.append(", area, reach, repeats/count, potency and mutation contributions");
		summary.append('.');
		return summary.toString();
	}

	/**
	 * Weight = sum(word weights) + rangeLevel * range surcharge
	 * + sizeLevel * size surcharge * effect area factor + mutation Weight.
	 */
	public int weight(Blueprint blueprint) {
		Objects.requireNonNull(blueprint, "blueprint");
		CompiledSpell compiled = SpellCompiler.compile(blueprint,
				new CompileContext(balance, new ServerConfig(), null)).orThrow();
		return compiled.costPlan().weight();
	}

	public int weight(CompiledSpell compiled) {
		Objects.requireNonNull(compiled, "compiled");
		return compiled.costPlan().weight();
	}

	private String summarize(Blueprint blueprint, int weight, boolean cantrip) {
		if (cantrip) {
			FormWord flick = WordRegistry.form(blueprint.form()).orElseThrow();
			return capitalize(displayName(flick.id()))
					+ " cantrip: zero-Aether seed projectile with low knockback"
					+ " (range " + blueprint.rangeLevel() + ", size disabled).";
		}

		FormWord form = WordRegistry.form(blueprint.form()).orElseThrow();
		StringBuilder summary = new StringBuilder();
		if (blueprint.effect() == null) {
			summary.append(formDescription(form.id()));
			summary.append(" (").append(dialDescription(blueprint, form)).append("): ");
			if (WordRegistry.BLINK.equals(form.id())) {
				summary.append("teleports to the aimed location; no Effect on arrival");
			} else {
				summary.append("casts with no Effect on arrival");
			}
			summary.append('.');
			appendModifiersAndMutation(summary, blueprint);
			return summary.toString();
		}

		EffectWord effect = WordRegistry.effect(blueprint.effect()).orElseThrow();
		summary.append(formDescription(form.id()));
		summary.append(" + ").append(capitalize(displayName(effect.id())));
		summary.append(" (").append(dialDescription(blueprint, form)).append("): ");
		summary.append(effectDescription(form.id(), effect.id()));
		summary.append('.');
		appendModifiersAndMutation(summary, blueprint);
		return summary.toString();
	}

	private void appendModifiersAndMutation(StringBuilder summary, Blueprint blueprint) {
		List<Identifier> modifiers = blueprint.canonical().modifiers();
		for (Identifier modifierId : modifiers) {
			ModifierWord modifier = WordRegistry.modifier(modifierId).orElseThrow();
			if (modifierId.equals(WordRegistry.SPLIT)) {
				summary.append(" Split: spawns two child projectiles on impact at 60% effect potency.");
			} else if (modifierId.equals(WordRegistry.CHAIN)) {
				summary.append(" Chain: jumps deterministically to nearby targets with per-hop falloff.");
			} else if (modifierId.equals(WordRegistry.PIERCE)) {
				summary.append(" Pierce: passes through additional targets with falloff.");
			} else if (modifierId.equals(WordRegistry.DETONATE)) {
				double burst = EffectApplier.areaRadius(blueprint, new ServerConfig());
				summary.append(" Detonate: adds an impact area burst; Impact burst: ")
						.append(formatNumber(burst)).append(" blocks.");
			} else {
				summary.append(' ').append(capitalize(displayName(modifier.id()))).append('.');
			}
		}
		if (blueprint.mutation() != null) {
			MutationRegistry.Definition mutation = MutationRegistry.get(blueprint.mutation())
					.orElseThrow(() -> new IllegalArgumentException("Unknown mutation: " + blueprint.mutation()));
			summary.append(" Mutation ").append(titleCase(mutation.id()))
					.append(" (+").append(balance.mutationWeight(mutation.id())).append(" Weight): ")
					.append(mutationDescription(mutation.id()))
					.append('.');
		}
	}

	private String dialDescription(Blueprint blueprint, FormWord form) {
		String range = form.supportsRange()
				? "range " + blueprint.rangeLevel()
				: "range disabled";
		// Size needs an Effect even on Forms that normally support the dial.
		String size = form.supportsSize() && blueprint.effect() != null
				? "size " + blueprint.sizeLevel()
				: "size disabled";
		return range + ", " + size;
	}

	private static String formDescription(Identifier formId) {
		if (formId.equals(WordRegistry.FLICK)) {
			return "Flick projectile";
		}
		if (formId.equals(WordRegistry.WARD)) {
			return "Ward shield";
		}
		if (formId.equals(WordRegistry.BLINK)) {
			return "Blink teleport";
		}
		if (formId.equals(WordRegistry.BEAM)) {
			return "Beam line";
		}
		if (formId.equals(WordRegistry.CONE)) {
			return "Cone blast";
		}
		if (formId.equals(WordRegistry.AURA)) {
			return "Aura pulse field";
		}
		if (formId.equals(WordRegistry.ZONE)) {
			return "Zone field";
		}
		if (formId.equals(WordRegistry.SIGIL)) {
			return "Sigil trap";
		}
		if (formId.equals(WordRegistry.SKYFALL)) {
			return "Skyfall volley";
		}
		return capitalize(displayName(formId));
	}

	private static String effectDescription(Identifier formId, Identifier effectId) {
		String effect = effectDetail(effectId);
		if (formId.equals(WordRegistry.WARD)) {
			return "applies " + effect + " to a melee attacker when the Ward blocks a hit";
		}
		if (formId.equals(WordRegistry.BLINK)) {
			return "applies " + effect + " in a burst on arrival";
		}
		if (formId.equals(WordRegistry.BEAM)) {
			return "applies " + effect + " along a bounded line";
		}
		if (formId.equals(WordRegistry.CONE)) {
			return "applies " + effect + " in a forward cone";
		}
		if (formId.equals(WordRegistry.AURA)) {
			return "pulses " + effect + " around the caster";
		}
		if (formId.equals(WordRegistry.ZONE)) {
			return "pulses " + effect + " in a placed zone";
		}
		if (formId.equals(WordRegistry.SIGIL)) {
			return "triggers " + effect + " when a target enters the sigil";
		}
		if (formId.equals(WordRegistry.SKYFALL)) {
			return "calls " + effect + " down in a deterministic volley";
		}
		return "applies " + effect + " on impact";
	}

	private static String effectDetail(Identifier effectId) {
		if (effectId.equals(WordRegistry.EMBER)) {
			return "Ember (fire damage and stacking burn)";
		}
		if (effectId.equals(WordRegistry.GALE)) {
			return "Gale (knockback with no direct damage)";
		}
		if (effectId.equals(WordRegistry.RIME)) {
			return "Rime (cold damage, Slow and Freeze; Deep Chill extends both,"
					+ " Frostbite shatters already slowed or frozen targets)";
		}
		if (effectId.equals(WordRegistry.SHOCK)) {
			return "instant Shock lightning damage with no lingering effect"
					+ " (Overload boosts the primary hit, Chain jumps with falloff)";
		}
		if (effectId.equals(WordRegistry.REND)) {
			return "Rend impact damage plus stacking bleed"
					+ " (Deep Cut strengthens bleed, Sunder breaks armor)";
		}
		if (effectId.equals(WordRegistry.QUAKE)) {
			return "Quake physical area impact with knockback and stagger"
					+ " (Aftershock implodes at the impact point then erupts in a delayed pulse,"
					+ " Concussion extends stagger and weakens targets)";
		}
		if (effectId.equals(WordRegistry.VORTEX)) {
			return "Vortex deterministic pull toward the effect center (Collapse widens and strengthens,"
					+ " Crush adds impact damage when displaced)";
		}
		return capitalize(displayName(effectId));
	}

	private static String mutationDescription(Identifier mutationId) {
		if (mutationId.equals(MutationRegistry.CINDER)) {
			return "Ignite lasts 2 seconds longer";
		}
		if (mutationId.equals(MutationRegistry.FLARE)) {
			return "Effect radius +1 block";
		}
		if (mutationId.equals(MutationRegistry.GUST)) {
			return "Horizontal knockback +25%";
		}
		if (mutationId.equals(MutationRegistry.UPDRAFT)) {
			return "Adds 0.35 upward lift";
		}
		if (mutationId.equals(MutationRegistry.DEEP_CHILL)) {
			return "Slow +2 s and Freeze +1.5 s";
		}
		if (mutationId.equals(MutationRegistry.FROSTBITE)) {
			return "+3 cold damage to already slowed or frozen targets";
		}
		if (mutationId.equals(MutationRegistry.SHOCK_CHAIN)) {
			return "Shock Chain jumps to nearby targets with 65% falloff per jump, up to 2 jumps";
		}
		if (mutationId.equals(MutationRegistry.OVERLOAD)) {
			return "Overload multiplies the primary Shock hit by 1.6; no chain";
		}
		if (mutationId.equals(MutationRegistry.DEEP_CUT)) {
			return "Deep Cut multiplies bleed damage by 1.5 and extends it by 1 second";
		}
		if (mutationId.equals(MutationRegistry.SUNDER)) {
			return "Sunder breaks 25% of armor for 6 seconds";
		}
		if (mutationId.equals(MutationRegistry.AFTERSHOCK)) {
			return "Aftershock implodes targets toward the impact point, then erupts in a delayed second Quake pulse at 60% potency";
		}
		if (mutationId.equals(MutationRegistry.CONCUSSION)) {
			return "Concussion extends Quake stagger and applies Weakness";
		}
		if (mutationId.equals(MutationRegistry.COLLAPSE)) {
			return "Collapse widens Vortex pull radius and strength with a bounded vertical component";
		}
		if (mutationId.equals(MutationRegistry.CRUSH)) {
			return "Crush deals impact damage when Vortex displaces a target far enough";
		}
		return capitalize(displayName(mutationId));
	}

	private static String formatNumber(double value) {
		if (Double.isFinite(value) && value == Math.rint(value)) {
			return String.valueOf((long) value);
		}
		return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
	}

	static String displayName(Identifier id) {
		String path = id.getPath();
		String[] parts = path.split("_");
		StringBuilder builder = new StringBuilder();
		for (String part : parts) {
			if (part.isEmpty()) {
				continue;
			}
			if (!builder.isEmpty()) {
				builder.append(' ');
			}
			builder.append(part);
		}
		return builder.toString();
	}

	private static String titleCase(Identifier id) {
		String name = displayName(id);
		String[] words = name.split(" ");
		StringBuilder builder = new StringBuilder();
		for (String word : words) {
			if (word.isEmpty()) {
				continue;
			}
			if (!builder.isEmpty()) {
				builder.append(' ');
			}
			builder.append(capitalize(word));
		}
		return builder.toString();
	}

	private static String capitalize(String text) {
		if (text.isEmpty()) {
			return text;
		}
		return text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1).toLowerCase(Locale.ROOT);
	}
}
