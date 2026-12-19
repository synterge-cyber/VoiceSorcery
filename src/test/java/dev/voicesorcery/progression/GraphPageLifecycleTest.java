package dev.voicesorcery.progression;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.DataResult;
import org.junit.jupiter.api.Test;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.SpellDocumentCodec;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramCodec;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;

class GraphPageLifecycleTest {
	private static final UUID PAGE_ID = UUID.fromString("00000000-0000-4000-8000-00000000c001");

	private static SpellProgram graph() {
		return SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM)
				.shape(ShapeKind.LINE)
				.effect(WordRegistry.SHOCK)
				.build();
	}

	private static CompoundTag encode(PlayerProgress progress) {
		DataResult<Tag> result = ProgressCodec.CODEC.encodeStart(NbtOps.INSTANCE, progress);
		return (CompoundTag) result.getOrThrow().copy();
	}

	private static PlayerProgress decode(CompoundTag tag) {
		DataResult<Pair<PlayerProgress, Tag>> result = ProgressCodec.CODEC.decode(NbtOps.INSTANCE, tag);
		return result.getOrThrow().getFirst();
	}

	@Test
	void playerGraphPagesRoundTripRulesVersionOneAndCodexEntries() {
		SpellProgram program = graph();
		String canonical = SpellProgramCodec.encodeCanonical(program);
		String signature = SpellSignature.of(program);
		List<Identifier> trials = TrialService.selectTrials(PAGE_ID, program);
		assertEquals(3, trials.size());
		GrimoirePage page = GrimoirePage.createDocument(PAGE_ID, program, "Arc Beam", trials,
				Identifier.parse("minecraft:plains"), 123L, 1);
		assertTrue(page.isPlayerGraph());
		assertEquals(1, page.rulesVersion());
		CodexEntry entry = CodexEntry.firstForged(program, 55L);
		assertTrue(entry.document() instanceof SpellProgram);
		assertNull(entry.blueprint());
		assertEquals(signature, entry.signature());
		assertEquals(canonical, entry.canonicalJson());

		PlayerProgress progress = new PlayerProgress();
		progress.putCodexEntry(entry);
		progress.addPage(page);
		progress.addAttuned(PAGE_ID);
		CompoundTag encoded = encode(progress);
		CompoundTag pageTag = encoded.getListOrEmpty("pages").getCompoundOrEmpty(0);
		assertEquals(1, pageTag.getIntOr("rules_version", -1));
		PlayerProgress decoded = decode(encoded);
		GrimoirePage loaded = decoded.page(PAGE_ID);
		assertNotNull(loaded);
		assertEquals(1, loaded.rulesVersion());
		assertTrue(loaded.isPlayerGraph());
		assertEquals(canonical, SpellDocumentCodec.encode(loaded.effectiveSource()));
		assertEquals(trials, loaded.trials());
		CodexEntry loadedEntry = decoded.codexEntry(signature);
		assertNotNull(loadedEntry);
		assertTrue(loadedEntry.document() instanceof SpellProgram);
		assertNull(loadedEntry.blueprint());
		assertEquals(canonical, loadedEntry.canonicalJson());
		assertEquals(1, decoded.attunedOrder().size());
	}

	@Test
	void oldDebugGraphPagesDefaultRulesVersionZeroAndLegacyDestinationsStayZero() {
		SpellProgram program = graph();
		GrimoirePage debugPage = GrimoirePage.createDocument(PAGE_ID, program, "Debug", List.of(), null, 1L);
		assertEquals(0, debugPage.rulesVersion());
		assertFalse(debugPage.isPlayerGraph());
		PlayerProgress progress = new PlayerProgress();
		progress.addPage(debugPage);
		GrimoirePage loaded = decode(encode(progress)).page(PAGE_ID);
		assertNotNull(loaded);
		assertEquals(0, loaded.rulesVersion());
		assertFalse(loaded.isPlayerGraph());

		Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
		GrimoirePage legacy = GrimoirePage.create(PAGE_ID, fireDart, "Dart", List.of(), null, 2L);
		assertEquals(0, legacy.rulesVersion());
		assertFalse(legacy.isPlayerGraph());
	}

	@Test
	void graphTrialSelectionIsDeterministicAndScoped() {
		SpellProgram program = graph();
		List<Identifier> first = TrialService.selectTrials(PAGE_ID, program);
		List<Identifier> second = TrialService.selectTrials(PAGE_ID, program);
		assertEquals(first, second);
		assertEquals(3, Set.copyOf(first).size());
		for (Identifier id : first) {
			assertNotNull(TrialDefinition.byId(id));
			assertTrue(TrialDefinition.byId(id).isApplicable(program));
		}
		SpellProgram effectless = SpellProgramBuilder.program()
				.entryEmitter(Kind.TELEPORT)
				.shape(ShapeKind.SELF)
				.build();
		assertTrue(TrialService.selectTrials(PAGE_ID, effectless).isEmpty());
	}
}
