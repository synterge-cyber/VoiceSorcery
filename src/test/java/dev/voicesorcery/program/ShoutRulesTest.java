package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompiledOp;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.ShoutProfile;
import dev.voicesorcery.program.compile.ShoutRules;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.spell.CastMode;
import dev.voicesorcery.word.WordRegistry;

class ShoutRulesTest {
	private static ServerConfig config() {
		return new ServerConfig();
	}

	private static CompiledSpell compile(dev.voicesorcery.program.SpellDocument document) {
		ServerConfig config = config();
		return SpellCompiler.compile(document, new CompileContext(config.toBalanceDefaults(), config, null)).orThrow();
	}

	@Test
	void flickAndBeamShoutCostsGeometryAndDamageAreExact() {
		ServerConfig config = config();
		Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, java.util.List.of(), 0, 2);
		CompiledSpell compiled = compile(fireDart);
		ShoutProfile profile = ShoutRules.profile(compiled, config, WandTier.APPRENTICE);
		assertTrue(profile.supported());
		assertEquals(25, profile.baseAetherCost());
		assertEquals(38, profile.shoutAetherCost());
		assertEquals(45, profile.baseCooldownTicks());
		assertEquals(57, profile.shoutCooldownTicks());
		assertEquals(25, profile.baseChannelTicks());
		assertEquals(25, profile.shoutChannelTicks());
		assertEquals(1.25, profile.radiusMultiplier(), 1.0E-9);
		assertEquals(1.25, profile.rangeMultiplier(), 1.0E-9);
		assertEquals(1.20, profile.knockbackMultiplier(), 1.0E-9);
		assertEquals(profile.normalExpectedDamage(), profile.shoutExpectedDamage(), 1.0E-9,
				"Shout never multiplies damage");
		assertEquals(profile.normalMaxTargets(), profile.shoutMaxTargets());

		CompiledSpell resolved = ShoutRules.resolve(compiled, config, WandTier.APPRENTICE).resolved();
		CompiledOp.EmitterOp emitter = (CompiledOp.EmitterOp) resolved.entryOp();
		assertEquals(100, emitter.node().lifetimeTicks(), "Shout extends projectile lifetime/range");
		assertEquals(3.0 * 1.25, emitter.node().radius(), 1.0E-9);
		CompiledOp.ShapeOp shape = (CompiledOp.ShapeOp) emitter.children().stream()
				.filter(child -> child.op() instanceof CompiledOp.ShapeOp)
				.map(CompiledOp.Child::op).findFirst().orElseThrow();
		assertEquals(3.0 * 1.25, shape.node().radius(), 1.0E-9);

		CompiledSpell beamCompiled = compile(SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM).shape(ShapeKind.LINE).effect(WordRegistry.SHOCK).build());
		CompiledSpell beamResolved = ShoutRules.resolve(beamCompiled, config, WandTier.APPRENTICE).resolved();
		CompiledOp.EmitterOp beamEmitter = (CompiledOp.EmitterOp) beamResolved.entryOp();
		assertEquals(12.0 * 1.25, beamEmitter.node().range(), 1.0E-9);
		assertEquals(0.35 * 1.25, beamEmitter.node().hitRadius(), 1.0E-9);
		CompiledOp.ShapeOp beamShape = (CompiledOp.ShapeOp) beamEmitter.children().stream()
				.filter(child -> child.op() instanceof CompiledOp.ShapeOp)
				.map(CompiledOp.Child::op).findFirst().orElseThrow();
		assertEquals(12.0 * 1.25, beamShape.node().length(), 1.0E-9);
		assertEquals(0.7 * 1.25, beamShape.node().width(), 1.0E-9);
		ShoutProfile beamProfile = ShoutRules.profile(beamCompiled, config, WandTier.APPRENTICE);
		assertEquals(beamProfile.normalExpectedDamage(), beamProfile.shoutExpectedDamage(), 1.0E-9);
	}

	@Test
	void coneZoneAuraSkyfallAndCapsAreMappedDeterministically() {
		ServerConfig config = config();
		CompiledSpell cone = compile(SpellProgramBuilder.program()
				.entryEmitter(Kind.CONE).shape(ShapeKind.CONE).effect(WordRegistry.GALE).build());
		CompiledSpell coneResolved = ShoutRules.resolve(cone, config, WandTier.ADEPT).resolved();
		CompiledOp.EmitterOp coneEmitter = (CompiledOp.EmitterOp) coneResolved.entryOp();
		assertEquals(4.0 * 1.25, coneEmitter.node().range(), 1.0E-9);
		assertEquals(30.0 * 1.20, coneEmitter.node().halfAngleDegrees(), 1.0E-9);
		assertEquals(6, coneEmitter.node().maxTargets(), "Cone target cap unchanged by Shout");

		CompiledSpell zone = compile(SpellProgramBuilder.program()
				.entryEmitter(Kind.ZONE).shape(new ShapeNode("shape", ShapeKind.SPHERE, 2.0, 8.0, 0.0, 0.0, 0.0, "aim"))
				.timing(Timing.persist(40, 10)).select("zone").effect(WordRegistry.EMBER).build());
		ShoutProfile zoneProfile = ShoutRules.profile(zone, config, WandTier.ADEPT);
		assertEquals(zoneProfile.normalMaxTargets(), zoneProfile.shoutMaxTargets());
		assertTrue(zoneProfile.shoutAreaBlocks() > zoneProfile.normalAreaBlocks());
		CompiledSpell zoneResolved = ShoutRules.resolve(zone, config, WandTier.ADEPT).resolved();
		CompiledOp.ShapeOp zoneShape = (CompiledOp.ShapeOp) ((CompiledOp.EmitterOp) zoneResolved.entryOp())
				.children().stream().filter(c -> c.op() instanceof CompiledOp.ShapeOp)
				.map(CompiledOp.Child::op).findFirst().orElseThrow();
		assertEquals(2.5, zoneShape.node().radius(), 1.0E-9);

		CompiledSpell aura = compile(SpellProgramBuilder.program()
				.entryEmitter(Kind.AURA).shape(new ShapeNode("shape", ShapeKind.SELF, 3.0, 0.0, 0.0, 0.0, 0.0, "self"))
				.timing(Timing.persist(40, 10)).select("aura").effect(WordRegistry.RIME).build());
		CompiledOp.EmitterOp auraEmitter = (CompiledOp.EmitterOp) ShoutRules.resolve(aura, config,
				WandTier.ADEPT).resolved().entryOp();
		assertEquals(3.75, auraEmitter.node().radius(), 1.0E-9);

		CompiledSpell skyfall = compile(SpellProgramBuilder.program()
				.entryEmitter(Kind.SKYFALL).shape(ShapeKind.SPHERE).effect(WordRegistry.EMBER).build());
		CompiledOp.EmitterOp skyfallEmitter = (CompiledOp.EmitterOp) ShoutRules.resolve(skyfall, config,
				WandTier.APPRENTICE).resolved().entryOp();
		assertEquals(1.25, skyfallEmitter.node().spacing(), 1.0E-9);
		assertEquals(2.5, skyfallEmitter.node().radius(), 1.0E-9);
		assertEquals(4, skyfallEmitter.node().count(), "Skyfall count unchanged");

		ServerConfig tight = config();
		tight.spells.maxAreaRadius = 3.0;
		CompiledSpell capped = compile(SpellProgramBuilder.program()
				.entryEmitter(Kind.ZONE).shape(new ShapeNode("shape", ShapeKind.SPHERE, 4.0, 8.0, 0.0, 0.0, 0.0, "aim"))
				.timing(Timing.persist(40, 10)).select("zone").effect(WordRegistry.EMBER).build());
		CompiledOp.EmitterOp cappedEmitter = (CompiledOp.EmitterOp) ShoutRules.resolve(capped, tight,
				WandTier.APPRENTICE).resolved().entryOp();
		assertEquals(3.0, cappedEmitter.node().radius(), 1.0E-9);
	}

	@Test
	void blinkAndLegacyWardAreUnsupportedWithoutFakeBenefit() {
		ServerConfig config = config();
		CompiledSpell blink = compile(Blueprint.forged(WordRegistry.BLINK, WordRegistry.EMBER));
		ShoutProfile blinkProfile = ShoutRules.profile(blink, config, WandTier.ADEPT);
		assertFalse(blinkProfile.supported());
		assertEquals("shout_unsupported", blinkProfile.reason());
		assertEquals(0, blinkProfile.shoutAetherCost());
		assertEquals(blinkProfile.normalExpectedDamage(), blinkProfile.shoutExpectedDamage(), 1.0E-9);

		CompiledSpell ward = compile(Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER));
		ShoutProfile wardProfile = ShoutRules.profile(ward, config, WandTier.ADEPT);
		assertFalse(wardProfile.supported());
		assertEquals("shout_unsupported", wardProfile.reason());

		CompiledSpell cantrip = compile(Blueprint.cantrip());
		assertFalse(ShoutRules.profile(cantrip, config, WandTier.APPRENTICE).supported());
	}

	@Test
	void shoutNeverChangesSignaturesOrCanonicalDocuments() {
		ServerConfig config = config();
		CompiledSpell compiled = compile(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				java.util.List.of(), 1, 0));
		var resolution = ShoutRules.resolve(compiled, config, WandTier.APPRENTICE);
		assertEquals(compiled.sourceSignature(), resolution.resolved().sourceSignature());
		assertEquals(compiled.canonicalDocumentJson(), resolution.resolved().canonicalDocumentJson());
		assertEquals(compiled.costPlan().weight(), resolution.resolved().costPlan().weight());
		assertEquals(compiled.costPlan().healthToll(), resolution.resolved().costPlan().healthToll());
	}

	@Test
	void castModeHelpersRoundTripSafely() {
		assertEquals(CastMode.NORMAL, CastMode.fromNullable(null));
		assertEquals(CastMode.SHOUT, CastMode.fromNullable(CastMode.SHOUT));
		assertEquals(CastMode.SHOUT, CastMode.fromCode("shout"));
		assertEquals(CastMode.NORMAL, CastMode.fromCode("bogus"));
		assertEquals(CastMode.SHOUT, CastMode.fromOrdinal(CastMode.SHOUT.ordinal()));
		assertEquals(CastMode.NORMAL, CastMode.fromOrdinal(99));
		assertTrue(CastMode.SHOUT.isShout());
		assertFalse(CastMode.NORMAL.isShout());
	}
}
