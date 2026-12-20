package dev.voicesorcery.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramCodec;
import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellShareCode;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.word.WordRegistry;

import io.netty.buffer.Unpooled;

import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;

import org.junit.jupiter.api.Test;

class AdvancedForgePayloadTest {
	private static RegistryFriendlyByteBuf newBuffer() {
		return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
	}

	private static SpellProgram sample() {
		return SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM)
				.shape(ShapeKind.LINE)
				.effect(WordRegistry.SHOCK)
				.build();
	}

	@Test
	void draftAndConfirmPayloadsRoundTripBoundedStrings() {
		SpellProgram program = sample();
		String json = SpellProgramCodec.encodeCanonical(program);
		AdvancedForgeDraftC2S draft = new AdvancedForgeDraftC2S(42, "Arc", SpellShareCode.encode(program));
		RegistryFriendlyByteBuf draftBuffer = newBuffer();
		AdvancedForgeDraftC2S.STREAM_CODEC.encode(draftBuffer, draft);
		assertEquals(draft, AdvancedForgeDraftC2S.STREAM_CODEC.decode(draftBuffer));

		AdvancedForgeConfirmC2S confirm = new AdvancedForgeConfirmC2S(42, "Arc", json, "sig");
		RegistryFriendlyByteBuf confirmBuffer = newBuffer();
		AdvancedForgeConfirmC2S.STREAM_CODEC.encode(confirmBuffer, confirm);
		assertEquals(confirm, AdvancedForgeConfirmC2S.STREAM_CODEC.decode(confirmBuffer));
		assertEquals("", new AdvancedForgeDraftC2S(1, null, null).name());
	}

	@Test
	void advancedPreviewRoundTripsErrorsBudgetAndShoutComparison() {
		AdvancedForgePreviewS2C preview = new AdvancedForgePreviewS2C(
				9, true,
				List.of(new AdvancedForgePreviewS2C.PreviewError("word_not_known", "detail", "key")),
				"", "{\"schema\":2}", "VS2-abc", "sig", 4, 15, 22, 40, 10, 30, 2.0,
				3, 12.5, 20.0, "summary", "targets=3", 10, 20, 8, 16, 16, 2, 3, true,
				false, 2, 10, 1, 100, true, true, true, true, true, true, true, "adept",
				"adept", 1.0, 1.5, 1, true, "", 23, 50, 22, 19.5, 20.0,
				List.of("voicesorcery:affect_hostile"), 18, 32, "{\"schema\":2}");
		RegistryFriendlyByteBuf buffer = newBuffer();
		AdvancedForgePreviewS2C.STREAM_CODEC.encode(buffer, preview);
		AdvancedForgePreviewS2C decoded = AdvancedForgePreviewS2C.STREAM_CODEC.decode(buffer);
		assertEquals(preview, decoded);
		assertEquals(1, decoded.errors().size());
		assertEquals(10, decoded.complexityUsed());
		assertTrue(decoded.shoutAvailable());
		assertEquals(23, decoded.shoutAetherCost());
		assertEquals("", decoded.heldTier());
		assertTrue(decoded.missingWords().isEmpty());

		AdvancedForgePreviewS2C invalid = AdvancedForgePreviewS2C.invalid(3, "invalid_program", "bad");
		assertFalse(invalid.previewAvailable());
		assertEquals("invalid_program", invalid.errors().get(0).code());
		RegistryFriendlyByteBuf invalidBuffer = newBuffer();
		AdvancedForgePreviewS2C.STREAM_CODEC.encode(invalidBuffer, invalid);
		assertEquals(invalid, AdvancedForgePreviewS2C.STREAM_CODEC.decode(invalidBuffer));
	}

	@Test
	void advancedPreviewRoundTripsHeldTierMissingWordsAndNormalizesLists() {
		AdvancedForgePreviewS2C preview = new AdvancedForgePreviewS2C(
				11, false,
				List.of(new AdvancedForgePreviewS2C.PreviewError("masters_required", "requiredTier=masters",
						"voicesorcery.table.reason.masters_required")),
				"", "{\"schema\":2}", "VS2-abc", "sig", 4, 15, 22, 40, 10, 30, 2.0,
				3, 12.5, 20.0, "summary", "targets=3", 10, 20, 8, 16, 16, 2, 3, true,
				false, 2, 10, 1, 100, true, false, true, true, true, false, false, "masters",
				"adept", 1.0, 1.5, 1, true, "", 23, 50, 22, 19.5, 20.0,
				List.of("voicesorcery:affect_hostile"), 18, 32, "{\"schema\":2}", "adept",
				List.of("voicesorcery:vortex", "voicesorcery:skyfall", "voicesorcery:vortex", " "));
		RegistryFriendlyByteBuf buffer = newBuffer();
		AdvancedForgePreviewS2C.STREAM_CODEC.encode(buffer, preview);
		AdvancedForgePreviewS2C decoded = AdvancedForgePreviewS2C.STREAM_CODEC.decode(buffer);
		assertEquals(preview, decoded);
		assertEquals("adept", decoded.heldTier());
		assertEquals(List.of("voicesorcery:skyfall", "voicesorcery:vortex"), decoded.missingWords());
		assertTrue(decoded.missingWords().size() <= AdvancedForgePreviewS2C.MAX_MISSING_WORDS);
	}

	@Test
	void wandUpgradePayloadRoundTripsTarget() {
		RegistryFriendlyByteBuf buffer = newBuffer();
		WandUpgradeC2S.STREAM_CODEC.encode(buffer, new WandUpgradeC2S(WandUpgradeC2S.Target.MASTERS));
		assertEquals(new WandUpgradeC2S(WandUpgradeC2S.Target.MASTERS),
				WandUpgradeC2S.STREAM_CODEC.decode(buffer));
		assertEquals(WandUpgradeC2S.Target.ADEPT, new WandUpgradeC2S(null).target());
		assertEquals(WandUpgradeC2S.Target.ADEPT, WandUpgradeC2S.Target.fromOrdinal(99));
	}
}
