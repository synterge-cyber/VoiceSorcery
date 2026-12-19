package dev.voicesorcery.progression;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.program.model.TriggerNode;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

/**
 * Server-observed trial events. v0.1.4 events are appended after the v0.1.3
 * definitions so existing pages keep the same eligible order and deterministic
 * selections.
 */
public enum TrialDefinition {
	AFFECT_HOSTILE("affect_hostile", true),
	KILL_HOSTILE("kill_hostile", false),
	LONG_RANGE_AFFECT("long_range_affect", false),
	AFFECT_TWO_IN_ONE_CAST("affect_two_in_one_cast", false),
	CAST_LOW_HEALTH("cast_low_health", true),
	CAST_IN_NEW_BIOME("cast_in_new_biome", true),
	IGNITE_HOSTILE("ignite_hostile", true),
	SLOW_HOSTILE("slow_hostile", true),
	KNOCKBACK_HOSTILE("knockback_hostile", true),
	WARD_BLOCK("ward_block", true),
	SHOCK_HOSTILE("shock_hostile", true),
	BLEED_HOSTILE("bleed_hostile", true),
	BEAM_HOSTILE("beam_hostile", true),
	CONE_HOSTILE("cone_hostile", true),
	QUAKE_HOSTILE("quake_hostile", true),
	AURA_HOSTILE("aura_hostile", true),
	ZONE_HOSTILE("zone_hostile", true),
	SIGIL_TRIGGER("sigil_trigger", true),
	SKYFALL_HOSTILE("skyfall_hostile", true),
	VORTEX_PULL("vortex_pull", true),
	VORTEX_CRUSH("vortex_crush", false);

	private final Identifier id;
	private final boolean averageCompletable;

	TrialDefinition(String path, boolean averageCompletable) {
		this.id = VoiceSorcery.id(path);
		this.averageCompletable = averageCompletable;
	}

	public Identifier id() {
		return id;
	}

	public String translationKey() {
		return "voicesorcery.trial." + id.getPath();
	}

	/** Whether an average player can reasonably complete this trial with that page. */
	public boolean averageCompletable() {
		return averageCompletable;
	}

	public boolean isApplicable(Blueprint blueprint) {
		if (blueprint == null || blueprint.isCantrip() || blueprint.form() == null || blueprint.effect() == null) {
			return false;
		}
		Identifier form = blueprint.form();
		Identifier effect = blueprint.effect();
		boolean flick = WordRegistry.FLICK.equals(form);
		boolean ward = WordRegistry.WARD.equals(form);
		boolean blink = WordRegistry.BLINK.equals(form);
		boolean beam = WordRegistry.BEAM.equals(form);
		boolean cone = WordRegistry.CONE.equals(form);
		boolean aura = WordRegistry.AURA.equals(form);
		boolean zone = WordRegistry.ZONE.equals(form);
		boolean sigil = WordRegistry.SIGIL.equals(form);
		boolean skyfall = WordRegistry.SKYFALL.equals(form);
		boolean ember = WordRegistry.EMBER.equals(effect);
		boolean gale = WordRegistry.GALE.equals(effect);
		boolean rime = WordRegistry.RIME.equals(effect);
		boolean shock = WordRegistry.SHOCK.equals(effect);
		boolean rend = WordRegistry.REND.equals(effect);
		boolean quake = WordRegistry.QUAKE.equals(effect);
		boolean vortex = WordRegistry.VORTEX.equals(effect);
		boolean split = blueprint.modifiers().contains(WordRegistry.SPLIT);
		boolean deliveryModifier = blueprint.modifiers().contains(WordRegistry.CHAIN)
				|| blueprint.modifiers().contains(WordRegistry.PIERCE)
				|| blueprint.modifiers().contains(WordRegistry.DETONATE);

		return switch (this) {
			case AFFECT_HOSTILE -> true;
			case KILL_HOSTILE -> ember || rime || shock || rend || quake;
			case LONG_RANGE_AFFECT -> flick || beam || zone || sigil || skyfall;
			case AFFECT_TWO_IN_ONE_CAST ->
					(flick && split)
							|| ((flick || blink) && blueprint.sizeLevel() >= 1)
							|| cone
							|| quake
							|| aura
							|| zone
							|| sigil
							|| skyfall
							|| vortex
							|| deliveryModifier;
			case CAST_LOW_HEALTH -> true;
			case CAST_IN_NEW_BIOME -> true;
			case IGNITE_HOSTILE -> ember;
			case SLOW_HOSTILE -> rime;
			case KNOCKBACK_HOSTILE -> gale || quake;
			case WARD_BLOCK -> ward;
			case SHOCK_HOSTILE -> shock;
			case BLEED_HOSTILE -> rend;
			case BEAM_HOSTILE -> beam;
			case CONE_HOSTILE -> cone;
			case QUAKE_HOSTILE -> quake;
			case AURA_HOSTILE -> aura;
			case ZONE_HOSTILE -> zone;
			case SIGIL_TRIGGER -> sigil;
			case SKYFALL_HOSTILE -> skyfall;
			case VORTEX_PULL -> vortex;
			case VORTEX_CRUSH -> vortex && MutationRegistry.CRUSH.equals(blueprint.mutation());
		};
	}

	/** Graph-page trial applicability derived only from typed node kinds/words. */
	public boolean isApplicable(SpellProgram program) {
		if (program == null) {
			return false;
		}
		boolean hasEffect = false;
		boolean ember = false;
		boolean gale = false;
		boolean rime = false;
		boolean shock = false;
		boolean rend = false;
		boolean quake = false;
		boolean vortex = false;
		boolean crush = false;
		boolean projectile = false;
		boolean beam = false;
		boolean cone = false;
		boolean aura = false;
		boolean zone = false;
		boolean sigil = false;
		boolean skyfall = false;
		boolean wardTrigger = false;
		boolean enterOrExit = false;
		boolean area = false;
		for (ProgramNode node : program.nodes()) {
			if (node instanceof EffectNode effect && effect.effect() != null) {
				hasEffect = true;
				Identifier id = effect.effect();
				ember |= WordRegistry.EMBER.equals(id);
				gale |= WordRegistry.GALE.equals(id);
				rime |= WordRegistry.RIME.equals(id);
				shock |= WordRegistry.SHOCK.equals(id);
				rend |= WordRegistry.REND.equals(id);
				quake |= WordRegistry.QUAKE.equals(id);
				vortex |= WordRegistry.VORTEX.equals(id);
				crush |= vortex && MutationRegistry.CRUSH.equals(effect.mutation());
			} else if (node instanceof EmitterNode emitter) {
				projectile |= emitter.kind() == EmitterKind.PROJECTILE;
				beam |= emitter.kind() == EmitterKind.BEAM;
				cone |= emitter.kind() == EmitterKind.CONE;
				aura |= emitter.kind() == EmitterKind.AURA;
				zone |= emitter.kind() == EmitterKind.ZONE;
				sigil |= emitter.kind() == EmitterKind.SIGIL;
				skyfall |= emitter.kind() == EmitterKind.SKYFALL;
			} else if (node instanceof ShapeNode shape) {
				area |= shape.kind() == ShapeKind.SPHERE || shape.kind() == ShapeKind.ZONE
						|| shape.kind() == ShapeKind.CONE || shape.kind() == ShapeKind.SEEK;
			} else if (node instanceof TriggerNode trigger) {
				wardTrigger |= trigger.kind() == TriggerKind.ON_DAMAGE_TAKEN;
				enterOrExit |= trigger.kind() == TriggerKind.ON_ENTER || trigger.kind() == TriggerKind.ON_EXIT;
			}
		}
		if (!hasEffect) {
			return false;
		}
		return switch (this) {
			case AFFECT_HOSTILE -> true;
			case KILL_HOSTILE -> ember || rime || shock || rend || quake;
			case LONG_RANGE_AFFECT -> projectile || beam || zone || sigil || skyfall;
			case AFFECT_TWO_IN_ONE_CAST -> cone || quake || aura || zone || sigil || skyfall || vortex
					|| area || enterOrExit;
			case CAST_LOW_HEALTH -> true;
			case CAST_IN_NEW_BIOME -> true;
			case IGNITE_HOSTILE -> ember;
			case SLOW_HOSTILE -> rime;
			case KNOCKBACK_HOSTILE -> gale || quake;
			case WARD_BLOCK -> wardTrigger;
			case SHOCK_HOSTILE -> shock;
			case BLEED_HOSTILE -> rend;
			case BEAM_HOSTILE -> beam;
			case CONE_HOSTILE -> cone;
			case QUAKE_HOSTILE -> quake;
			case AURA_HOSTILE -> aura;
			case ZONE_HOSTILE -> zone;
			case SIGIL_TRIGGER -> sigil;
			case SKYFALL_HOSTILE -> skyfall;
			case VORTEX_PULL -> vortex;
			case VORTEX_CRUSH -> vortex && crush;
		};
	}

	public static TrialDefinition byId(Identifier id) {
		if (id == null) {
			return null;
		}
		for (TrialDefinition definition : values()) {
			if (definition.id.equals(id)) {
				return definition;
			}
		}
		return null;
	}
}
