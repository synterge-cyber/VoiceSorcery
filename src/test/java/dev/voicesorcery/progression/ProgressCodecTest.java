package dev.voicesorcery.progression;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.mojang.serialization.DataResult;
import com.mojang.datafixers.util.Pair;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintCodec;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class ProgressCodecTest {
	private static final UUID PAGE_A = UUID.fromString("00000000-0000-4000-8000-00000000a001");
	private static final UUID PAGE_B = UUID.fromString("00000000-0000-4000-8000-00000000b002");
	private static final Identifier FORGE_BIOME = Identifier.fromNamespaceAndPath("minecraft", "plains");

	@Test
	void roundTripsEveryField() {
		PlayerProgress progress = new PlayerProgress();
		progress.addKnownWords(List.of(
				WordRegistry.FLICK, WordRegistry.WARD, WordRegistry.EMBER, WordRegistry.GALE,
				WordRegistry.RIME, WordRegistry.SPLIT, WordRegistry.BLINK
		));
		progress.setFirstAttunementComplete(true);
		progress.setCantripEnrolled(true);
		progress.setAether(73);
		progress.setLastCastActivityTick(1234L);
		progress.setRegenAccumulator(0.75);

		Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		Blueprint evolved = fireDart.withMutation(MutationRegistry.CINDER).canonical();
		CodexEntry baseEntry = CodexEntry.firstForged(fireDart, 111L).withInscription();
		CodexEntry evolvedEntry = new CodexEntry(
				dev.voicesorcery.blueprint.SpellSignature.of(evolved), evolved, 222L, 1);
		progress.putCodexEntry(baseEntry);
		progress.putCodexEntry(evolvedEntry);

		List<Identifier> trialsA = TrialService.selectTrials(PAGE_A, fireDart);
		GrimoirePage pageA = new GrimoirePage(
				PAGE_A,
				fireDart,
				evolved,
				"Fire Dart",
				1,
				trialsA,
				Set.of(trialsA.get(0), trialsA.get(1)),
				MutationRegistry.CINDER,
				FORGE_BIOME,
				333L
		);
		Blueprint wardEmber = Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER, List.of(), 0, 1);
		List<Identifier> trialsB = TrialService.selectTrials(PAGE_B, wardEmber);
		GrimoirePage pageB = GrimoirePage.create(
				PAGE_B, wardEmber, "Ember Ward", trialsB, FORGE_BIOME, 444L);
		progress.addPage(pageA);
		progress.addPage(pageB);
		progress.addAttuned(PAGE_A);
		progress.addAttuned(PAGE_B);
		progress.setSpokenAlias(PAGE_A, "fire dart");
		progress.setSpokenAlias(PlayerProgress.CANTRIP_PAGE_ID, "flick cantrip");
		progress.setCooldown(PAGE_A, 9999L);
		progress.setCooldown(PlayerProgress.CANTRIP_PAGE_ID, 8888L);
		progress.recordCompletedCast(PAGE_A, 24);
		progress.recordCompletedCast(PAGE_A, 16);

		CompoundTag encoded = encode(progress);
		PlayerProgress decoded = decode(encoded);

		assertFalse(decoded.isBlocked());
		assertEquals(PlayerProgress.CURRENT_SCHEMA_VERSION, decoded.schemaVersion());
		assertEquals(progress.knownWords(), decoded.knownWords());
		assertTrue(decoded.firstAttunementComplete());
		assertTrue(decoded.cantripEnrolled());
		assertEquals(73, decoded.aether());
		assertEquals(1234L, decoded.lastCastActivityTick());
		assertEquals(0.75, decoded.regenAccumulator(), 1.0E-9);
		assertEquals(List.of(PAGE_A, PAGE_B), decoded.attunedOrder());
		assertEquals(9999L, decoded.cooldownEnd(PAGE_A));
		assertEquals(8888L, decoded.cooldownEnd(PlayerProgress.CANTRIP_PAGE_ID));
		assertEquals("fire dart", decoded.spokenAlias(PAGE_A));
		assertEquals("flick cantrip", decoded.spokenAlias(PlayerProgress.CANTRIP_PAGE_ID));
		assertEquals(2, decoded.codex().size());
		assertEquals(new PageCastStats(2L, 40L), decoded.castStats(PAGE_A));
		assertEquals(PageCastStats.NONE, decoded.castStats(PAGE_B));

		CodexEntry decodedBase = decoded.codexEntry(baseEntry.signature());
		assertNotNull(decodedBase);
		assertEquals(BlueprintCodec.encode(fireDart), BlueprintCodec.encode(decodedBase.blueprint()));
		assertEquals(111L, decodedBase.firstForgedAt());
		assertEquals(2, decodedBase.inscriptionCount());
		CodexEntry decodedEvolved = decoded.codexEntry(evolvedEntry.signature());
		assertNotNull(decodedEvolved);
		assertEquals(BlueprintCodec.encode(evolved), BlueprintCodec.encode(decodedEvolved.blueprint()));

		GrimoirePage decodedA = decoded.page(PAGE_A);
		assertNotNull(decodedA);
		assertEquals("Fire Dart", decodedA.displayName());
		assertEquals(1, decodedA.rank());
		assertEquals(MutationRegistry.CINDER, decodedA.mutation());
		assertEquals(evoJson(fireDart), BlueprintCodec.encode(decodedA.blueprint()));
		assertEquals(BlueprintCodec.encode(evolved), BlueprintCodec.encode(decodedA.effectiveBlueprint()));
		assertEquals(trialsA, decodedA.trials());
		assertEquals(Set.of(trialsA.get(0), trialsA.get(1)), decodedA.completedTrials());
		assertEquals(FORGE_BIOME, decodedA.forgeBiome());
		assertEquals(333L, decodedA.createdAt());
		assertEquals(evolvedEntry.signature(), decodedA.signature());

		GrimoirePage decodedB = decoded.page(PAGE_B);
		assertNotNull(decodedB);
		assertEquals("Ember Ward", decodedB.displayName());
		assertEquals(0, decodedB.rank());
		assertNull(decodedB.mutation());
		assertEquals(trialsB, decodedB.trials());
		assertEquals(444L, decodedB.createdAt());
	}

	private static String evoJson(Blueprint blueprint) {
		return BlueprintCodec.encode(blueprint);
	}

	@Test
	void olderSaveMissingFieldsDefaultsSafely() {
		Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		CompoundTag legacy = new CompoundTag();
		legacy.putInt("schema_version", 0);
		legacy.putBoolean("cantrip_enrolled", true);
		CompoundTag page = new CompoundTag();
		page.putString("id", PAGE_A.toString());
		page.putString("name", "Old Page");
		page.putString("blueprint", BlueprintCodec.encode(fireDart));
		legacy.put("pages", new net.minecraft.nbt.ListTag());
		net.minecraft.nbt.ListTag pages = new net.minecraft.nbt.ListTag();
		pages.add(page);
		legacy.put("pages", pages);

		PlayerProgress decoded = decode(legacy);
		assertFalse(decoded.isBlocked());
		assertEquals(PlayerProgress.CURRENT_SCHEMA_VERSION, decoded.schemaVersion());
		assertEquals(0, decoded.aether());
		assertEquals(PlayerProgress.NO_CAST_TICK, decoded.lastCastActivityTick());
		assertTrue(decoded.knownWords().isEmpty());
		assertTrue(decoded.codex().isEmpty());
		assertTrue(decoded.cantripEnrolled());
		assertTrue(decoded.firstAttunementComplete());
		GrimoirePage decodedPage = decoded.page(PAGE_A);
		assertNotNull(decodedPage);
		assertEquals("Old Page", decodedPage.displayName());
		assertEquals(0, decodedPage.rank());
		assertEquals(3, decodedPage.trials().size());
		assertEquals(BlueprintCodec.encode(fireDart), BlueprintCodec.encode(decodedPage.effectiveBlueprint()));
	}

	@Test
	void schemaOneSaveMigratesToSchemaTwoWithEmptyCastStats() {
		Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		CompoundTag schemaOne = new CompoundTag();
		schemaOne.putInt("schema_version", 1);
		schemaOne.putInt("aether", 37);
		schemaOne.putBoolean("first_attunement_complete", true);
		CompoundTag page = new CompoundTag();
		page.putString("id", PAGE_A.toString());
		page.putString("name", "Legacy Dart");
		page.putString("blueprint", BlueprintCodec.encode(fireDart));
		page.putString("effective_blueprint", BlueprintCodec.encode(fireDart));
		page.putLong("created_at", 42L);
		net.minecraft.nbt.ListTag pages = new net.minecraft.nbt.ListTag();
		pages.add(page);
		schemaOne.put("pages", pages);

		PlayerProgress decoded = decode(schemaOne);
		assertFalse(decoded.isBlocked());
		assertEquals(2, decoded.schemaVersion());
		assertEquals(2, PlayerProgress.CURRENT_SCHEMA_VERSION);
		assertTrue(decoded.castStats().isEmpty());
		assertEquals(PageCastStats.NONE, decoded.castStats(PAGE_A));
		assertNotNull(decoded.page(PAGE_A));

		CompoundTag reencoded = encode(decoded);
		assertEquals(2, reencoded.getIntOr("schema_version", -1));
		PlayerProgress redecoded = decode(reencoded);
		assertEquals(2, redecoded.schemaVersion());
		assertTrue(redecoded.castStats().isEmpty());
		assertEquals(37, redecoded.aether());
		assertNotNull(redecoded.page(PAGE_A));
	}

	@Test
	void schemaOneSavePreservesExplicitFalseFirstAttunement() {
		Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		CompoundTag schemaOne = new CompoundTag();
		schemaOne.putInt("schema_version", 1);
		schemaOne.putBoolean("cantrip_enrolled", true);
		schemaOne.putBoolean("first_attunement_complete", false);
		net.minecraft.nbt.ListTag pages = new net.minecraft.nbt.ListTag();
		CompoundTag page = new CompoundTag();
		page.putString("id", PAGE_A.toString());
		page.putString("name", "Legacy Dart");
		page.putString("blueprint", BlueprintCodec.encode(fireDart));
		pages.add(page);
		schemaOne.put("pages", pages);

		PlayerProgress decoded = decode(schemaOne);
		assertFalse(decoded.isBlocked());
		assertTrue(decoded.cantripEnrolled());
		assertFalse(decoded.firstAttunementComplete());
		assertEquals(2, decoded.schemaVersion());
		assertTrue(decoded.castStats().isEmpty());
		assertNotNull(decoded.page(PAGE_A));
	}

	@Test
	void castStatsIgnoreOrphanKeysAndNegativeValues() {
		Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		CompoundTag root = new CompoundTag();
		root.putInt("schema_version", 2);
		net.minecraft.nbt.ListTag pages = new net.minecraft.nbt.ListTag();
		CompoundTag page = new CompoundTag();
		page.putString("id", PAGE_A.toString());
		page.putString("name", "Tracked");
		page.putString("blueprint", BlueprintCodec.encode(fireDart));
		pages.add(page);
		root.put("pages", pages);
		CompoundTag stats = new CompoundTag();
		CompoundTag known = new CompoundTag();
		known.putLong("completed_casts", -3L);
		known.putLong("total_channel_ticks", 12L);
		stats.put(PAGE_A.toString(), known);
		CompoundTag orphan = new CompoundTag();
		orphan.putLong("completed_casts", 4L);
		stats.put(PAGE_B.toString(), orphan);
		root.put("cast_stats", stats);

		PlayerProgress decoded = decode(root);
		assertEquals(new PageCastStats(0L, 12L), decoded.castStats(PAGE_A));
		assertEquals(PageCastStats.NONE, decoded.castStats(PAGE_B));
		assertFalse(decoded.castStats().containsKey(PAGE_B));
	}

	@Test
	void unknownSchemaVersionFailsClosedAndPreservesRawData() {
		CompoundTag future = new CompoundTag();
		future.putInt("schema_version", 99);
		future.putInt("aether", 42);
		future.putString("future_only_field", "keep-me");
		future.put("future_nested", new CompoundTag());

		PlayerProgress decoded = decode(future);
		assertTrue(decoded.isBlocked());
		assertEquals(99, decoded.blockedSchemaVersion());
		assertNotNull(decoded.rawSnapshot());
		DataResult<Tag> reencoded = ProgressCodec.CODEC.encodeStart(NbtOps.INSTANCE, decoded);
		Tag tag = reencoded.getOrThrow();
		assertEquals(future, tag);
	}

	@Test
	void trialCompletionCountsOnceAndOnlyAssignedTrials() {
		Blueprint blueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		List<Identifier> trials = TrialService.selectTrials(PAGE_A, blueprint);
		GrimoirePage page = GrimoirePage.create(PAGE_A, blueprint, "Test", trials, FORGE_BIOME, 1L);
		assertTrue(page.markTrialCompleted(trials.get(0)));
		assertFalse(page.markTrialCompleted(trials.get(0)));
		assertEquals(1, page.completedTrialCount());
		Identifier unassigned = TrialDefinition.values()[0].id();
		for (Identifier assigned : trials) {
			if (assigned.equals(unassigned)) {
				unassigned = TrialDefinition.values()[1].id();
			}
		}
		// Pick an unassigned definition deterministically if needed.
		for (TrialDefinition definition : TrialDefinition.values()) {
			if (!trials.contains(definition.id())) {
				unassigned = definition.id();
				break;
			}
		}
		if (trials.contains(unassigned)) {
			unassigned = Identifier.fromNamespaceAndPath("voicesorcery", "not_a_trial");
		}
		assertFalse(page.markTrialCompleted(unassigned));
		assertTrue(page.markTrialCompleted(trials.get(1)));
		assertTrue(page.hasCompletedTrialRequirement());
	}

	@Test
	void mutationChangesEffectiveBlueprintAndSignatureNotBase() {
		Blueprint blueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		List<Identifier> trials = TrialService.selectTrials(PAGE_A, blueprint);
		GrimoirePage page = GrimoirePage.create(PAGE_A, blueprint, "Fire Dart", trials, FORGE_BIOME, 1L);
		String baseSignature = page.signature();
		assertEquals(page.baseSignature(), baseSignature);
		Blueprint evolved = blueprint.withMutation(MutationRegistry.CINDER).canonical();
		page.applyMutation(MutationRegistry.CINDER, evolved, 1);
		assertEquals(BlueprintCodec.encode(blueprint), BlueprintCodec.encode(page.blueprint()));
		assertEquals(BlueprintCodec.encode(evolved), BlueprintCodec.encode(page.effectiveBlueprint()));
		assertEquals(page.baseSignature(), page.baseSignature());
		assertTrue(!baseSignature.equals(page.signature()));
		assertEquals(1, page.rank());
	}

	@Test
	void schemaTwoDebugPageRoundTripsWithoutProgressSchemaBump() {
		PlayerProgress progress = new PlayerProgress();
		progress.setFirstAttunementComplete(true);
		progress.setAether(50);
		dev.voicesorcery.program.SpellDocument program = dev.voicesorcery.program.SpellProgramBuilder.program()
				.entryEmitter(dev.voicesorcery.program.SpellProgramBuilder.Kind.BEAM)
				.shape(dev.voicesorcery.program.model.ShapeKind.LINE)
				.effect(WordRegistry.EMBER)
				.build();
		GrimoirePage page = GrimoirePage.createDocument(PAGE_A, program, "Debug Graph",
				List.of(), FORGE_BIOME, 555L);
		progress.addPage(page);
		progress.addAttuned(PAGE_A);
		CompoundTag encoded = encode(progress);
		assertEquals(PlayerProgress.CURRENT_SCHEMA_VERSION, encoded.getIntOr("schema_version", -1));
		PlayerProgress decoded = decode(encoded);
		assertFalse(decoded.isBlocked());
		assertEquals(PlayerProgress.CURRENT_SCHEMA_VERSION, decoded.schemaVersion());
		GrimoirePage loaded = decoded.page(PAGE_A);
		assertNotNull(loaded);
		assertFalse(loaded.isLegacyBlueprint());
		assertNull(loaded.blueprint());
		assertNull(loaded.effectiveBlueprint());
		assertTrue(loaded.source() instanceof dev.voicesorcery.program.SpellProgram);
		assertEquals(SpellSignatureOf(program), loaded.baseSignature());
		assertEquals(SpellSignatureOf(program), loaded.signature());
		assertEquals(dev.voicesorcery.program.SpellProgramCodec.encodeCanonical(
				(dev.voicesorcery.program.SpellProgram) program),
				((dev.voicesorcery.program.SpellProgram) loaded.source()).canonicalJson());
	}

	private static String SpellSignatureOf(dev.voicesorcery.program.SpellDocument document) {
		return dev.voicesorcery.blueprint.SpellSignature.of(document);
	}

	@Test
	void schemaOneSaveJsonRemainsExactForLegacyPages() {
		Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		GrimoirePage page = GrimoirePage.create(PAGE_A, fireDart, "Fire Dart", List.of(), FORGE_BIOME, 10L);
		PlayerProgress progress = new PlayerProgress();
		progress.addPage(page);
		CompoundTag encoded = encode(progress);
		CompoundTag pageTag = encoded.getListOrEmpty("pages").getCompoundOrEmpty(0);
		assertEquals("{\"schema\":1,\"form\":\"voicesorcery:flick\",\"effect\":\"voicesorcery:ember\","
						+ "\"modifiers\":[],\"range\":1,\"size\":0}",
				pageTag.getStringOr("blueprint", ""));
	}

	@Test
	void unknownDocumentSchemaPagesAreSkippedNotFatal() {
		Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		CompoundTag root = new CompoundTag();
		root.putInt("schema_version", 1);
		net.minecraft.nbt.ListTag pages = new net.minecraft.nbt.ListTag();
		CompoundTag bad = new CompoundTag();
		bad.putString("id", PAGE_A.toString());
		bad.putString("name", "Future Graph");
		bad.putString("blueprint", "{\"schema\":99,\"entry\":\"main\"}");
		bad.putString("effective_blueprint", "{\"schema\":99,\"entry\":\"main\"}");
		pages.add(bad);
		CompoundTag good = new CompoundTag();
		good.putString("id", PAGE_B.toString());
		good.putString("name", "Good Legacy");
		good.putString("blueprint", BlueprintCodec.encode(fireDart));
		good.putString("effective_blueprint", BlueprintCodec.encode(fireDart));
		pages.add(good);
		root.put("pages", pages);
		PlayerProgress decoded = decode(root);
		assertFalse(decoded.isBlocked());
		assertNull(decoded.page(PAGE_A));
		assertNotNull(decoded.page(PAGE_B));
	}

	private static CompoundTag encode(PlayerProgress progress) {
		DataResult<Tag> result = ProgressCodec.CODEC.encodeStart(NbtOps.INSTANCE, progress);
		Tag tag = result.getOrThrow();
		assertTrue(tag instanceof CompoundTag, "encoded progress should be a compound tag");
		return (CompoundTag) tag.copy();
	}

	private static PlayerProgress decode(CompoundTag tag) {
		DataResult<Pair<PlayerProgress, Tag>> result = ProgressCodec.CODEC.decode(NbtOps.INSTANCE, tag);
		return result.getOrThrow().getFirst();
	}
}
