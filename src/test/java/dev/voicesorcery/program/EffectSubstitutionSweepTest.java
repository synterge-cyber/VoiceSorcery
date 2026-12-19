package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.PreviewMetrics;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompiledOp;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.ProgramPreview;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.program.validate.ProgramValidator;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.progression.ProficiencyService;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

class EffectSubstitutionSweepTest {
	private static final List<Identifier> EFFECTS = List.of(
			WordRegistry.EMBER, WordRegistry.GALE, WordRegistry.RIME, WordRegistry.SHOCK,
			WordRegistry.REND, WordRegistry.QUAKE, WordRegistry.VORTEX);

	private static Map<String, SpellProgram> templates(Identifier effect) {
		Map<String, SpellProgram> map = new LinkedHashMap<>();
		map.put("charged_beam", SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM).shape(ShapeKind.LINE).timing(Timing.charge(20))
				.effect(effect).build());
		map.put("tempest_cone", SpellProgramBuilder.program()
				.entryEmitter(Kind.CONE).shape(ShapeKind.CONE).timing(Timing.charge(10))
				.effect(effect).build());
		map.put("toll_aura", SpellProgramBuilder.program()
				.entryEmitter(Kind.AURA).shape(ShapeKind.SELF).select("aura")
				.timing(Timing.persist(40, 20)).select("aura")
				.trigger(TriggerKind.EACH_TICK, 2).effect(effect)
				.cost(SpellProgramBuilder.Cost.healthToll(1.0)).build());
		map.put("persistent_zone", SpellProgramBuilder.program()
				.entryEmitter(Kind.ZONE).shape(ShapeKind.ZONE).select("zone")
				.timing(Timing.persist(40, 20)).select("zone")
				.trigger(TriggerKind.EACH_TICK, 2).effect(effect).build());
		map.put("skyfall_volley", SpellProgramBuilder.program()
				.entryEmitter(Kind.SKYFALL).shape(ShapeKind.SPHERE).effect(effect).build());
		return map;
	}

	@Test
	void swappingEffectsAcrossCompatibleTemplatesIsValidAndEffectDriven() {
		ServerConfig config = new ServerConfig();
		ProficiencyProfile mastersMax = ProficiencyService.profile(WandTier.MASTERS, 8, 4, config);
		Map<String, Double> apprenticeBeamDamage = new LinkedHashMap<>();
		int checked = 0;
		for (Identifier effect : EFFECTS) {
			Set<String> signatures = new HashSet<>();
			for (Map.Entry<String, SpellProgram> entry : templates(effect).entrySet()) {
				String template = entry.getKey();
				SpellProgram program = entry.getValue();
				ProgramValidator.ValidationContext context = new ProgramValidator.ValidationContext(config)
						.withBudget(mastersMax, WordRegistry.allIds());
				ProgramValidator.Result validation = ProgramValidator.validate(program, context);
				assertTrue(validation.valid(), template + " effect=" + effect + " -> " + validation.errors());
				CompiledSpell compiled = SpellCompiler.compile(program,
						new CompileContext(config.toBalanceDefaults(), config, context)).orThrow();
				assertTrue(allEffectWords(compiled.entryOp()).contains(effect), template + " effect propagated");
				assertTrue(SpellProgramCodec.encodeCanonical(program).contains(effect.toString()));
				assertTrue(signatures.add(SpellSignatureLabel.of(program)), "unique signature " + template);
				ProgramPreview preview = ProgramPreview.compute(compiled, config, WandTier.MASTERS, mastersMax);
				assertTrue(preview.withinBudget());
				assertTrue(compiled.inspectionLines().stream().anyMatch(line -> line.contains("effect:" + effect)));
				if ("charged_beam".equals(template)) {
					PreviewMetrics metrics = PreviewMetrics.compute(compiled, config, WandTier.APPRENTICE);
					assertEquals(3, metrics.maxTargets());
					apprenticeBeamDamage.put(effect.getPath(), metrics.expectedTotalDamage());
				}
				checked++;
			}
		}
		assertTrue(checked >= 35);
		// Effect-specific nominal damage follows the shared Formulas with no name branches.
		Map<String, Double> expected = Map.of(
				"ember", 15.0, "gale", 0.0, "rime", 12.0, "shock", 30.0,
				"rend", 15.0, "quake", 18.0, "vortex", 0.0);
		assertEquals(expected.keySet(), apprenticeBeamDamage.keySet());
		for (Map.Entry<String, Double> entry : expected.entrySet()) {
			assertEquals(entry.getValue(), apprenticeBeamDamage.get(entry.getKey()), 1.0E-9, entry.getKey());
		}
	}

	@Test
	void sameTemplateAcrossEffectsDiffersOnlyByEffectSemantics() {
		ServerConfig config = new ServerConfig();
		CompiledSpell ember = SpellCompiler.compile(templates(WordRegistry.EMBER).get("charged_beam"),
				new CompileContext(config.toBalanceDefaults(), config, null)).orThrow();
		CompiledSpell shock = SpellCompiler.compile(templates(WordRegistry.SHOCK).get("charged_beam"),
				new CompileContext(config.toBalanceDefaults(), config, null)).orThrow();
		CompiledSpell gale = SpellCompiler.compile(templates(WordRegistry.GALE).get("charged_beam"),
				new CompileContext(config.toBalanceDefaults(), config, null)).orThrow();
		assertNotEquals(ember.sourceSignature(), shock.sourceSignature());
		assertNotEquals(ember.sourceSignature(), gale.sourceSignature());
		assertEquals(WordRegistry.EMBER, compileEffect(ember.entryOp()));
		assertEquals(WordRegistry.SHOCK, compileEffect(shock.entryOp()));
		assertEquals(WordRegistry.GALE, compileEffect(gale.entryOp()));
		assertEquals(30.0, PreviewMetrics.compute(shock, config, WandTier.APPRENTICE).expectedTotalDamage(), 1.0E-9);
		assertEquals(15.0, PreviewMetrics.compute(ember, config, WandTier.APPRENTICE).expectedTotalDamage(), 1.0E-9);
		assertEquals(0.0, PreviewMetrics.compute(gale, config, WandTier.APPRENTICE).expectedTotalDamage(), 1.0E-9);
	}

	private static Set<Identifier> allEffectWords(CompiledOp op) {
		Set<Identifier> result = new HashSet<>();
		collectEffects(op, result);
		return result;
	}

	private static void collectEffects(CompiledOp op, Set<Identifier> out) {
		if (op instanceof CompiledOp.EffectOp effectOp && effectOp.node().effect() != null) {
			out.add(effectOp.node().effect());
		}
		for (CompiledOp.Child child : op.children()) {
			collectEffects(child.op(), out);
		}
	}

	private static Identifier compileEffect(CompiledOp op) {
		if (op instanceof CompiledOp.EffectOp effectOp) {
			return effectOp.node().effect();
		}
		for (CompiledOp.Child child : op.children()) {
			Identifier found = compileEffect(child.op());
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static final class SpellSignatureLabel {
		static String of(SpellProgram program) {
			return dev.voicesorcery.blueprint.SpellSignature.of(program);
		}
	}
}
