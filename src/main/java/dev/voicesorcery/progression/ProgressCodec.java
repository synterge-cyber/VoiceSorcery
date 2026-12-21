package dev.voicesorcery.progression;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintCodec;
import dev.voicesorcery.blueprint.SpellDocumentCodec;
import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.program.SpellProgram;

import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Versioned Minecraft Codec for {@link PlayerProgress}. Missing fields default
 * safely for older saves; an unknown schema version fails closed by loading a
 * blocked placeholder that preserves the raw NBT on save and refuses actions.
 */
public final class ProgressCodec {
	private static final Codec<List<String>> STRING_LIST = Codec.STRING.listOf();
	private static final Codec<Map<String, Long>> COOLDOWN_MAP = Codec.unboundedMap(Codec.STRING, Codec.LONG);

	private record CodexData(
			String signature,
			String blueprint,
			long firstForgedAt,
			int inscriptionCount
	) {
		private static final Codec<CodexData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Codec.STRING.optionalFieldOf("signature", "").forGetter(CodexData::signature),
				Codec.STRING.optionalFieldOf("blueprint", "").forGetter(CodexData::blueprint),
				Codec.LONG.optionalFieldOf("first_forged_at", 0L).forGetter(CodexData::firstForgedAt),
				Codec.INT.optionalFieldOf("inscription_count", 0).forGetter(CodexData::inscriptionCount)
		).apply(instance, CodexData::new));

		private static CodexData from(CodexEntry entry) {
			return new CodexData(
					entry.signature(),
					SpellDocumentCodec.encode(entry.document()),
					entry.firstForgedAt(),
					entry.inscriptionCount()
			);
		}

		private @Nullable CodexEntry toEntry() {
			SpellDocument decoded = tryDecodeDocument(blueprint);
			if (decoded == null) {
				VoiceSorcery.LOGGER.warn("Skipping invalid Codex document in player progress: {}", blueprint);
				return null;
			}
			String resolvedSignature = signature == null || signature.isEmpty()
					? dev.voicesorcery.blueprint.SpellSignature.of(decoded)
					: signature;
			return new CodexEntry(resolvedSignature, decoded, Math.max(0L, firstForgedAt), Math.max(0, inscriptionCount));
		}
	}

	/** Schema-2 per-page cast statistics; absent fields default to zero for schema 0/1 saves. */
	private record CastStatsData(
			long completedCasts,
			long totalChannelTicks
	) {
		private static final Codec<CastStatsData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Codec.LONG.optionalFieldOf("completed_casts", 0L).forGetter(CastStatsData::completedCasts),
				Codec.LONG.optionalFieldOf("total_channel_ticks", 0L)
						.forGetter(CastStatsData::totalChannelTicks)
		).apply(instance, CastStatsData::new));

		private static CastStatsData from(PageCastStats stats) {
			return new CastStatsData(stats.completedCasts(), stats.totalChannelTicks());
		}

		private PageCastStats toStats() {
			return new PageCastStats(completedCasts, totalChannelTicks);
		}
	}

	private record PageData(
			String id,
			String name,
			String blueprint,
			String effectiveBlueprint,
			int rank,
			List<String> trials,
			List<String> completedTrials,
			String mutation,
			String forgeBiome,
			long createdAt,
			int rulesVersion
	) {
		private static final Codec<PageData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Codec.STRING.optionalFieldOf("id", "").forGetter(PageData::id),
				Codec.STRING.optionalFieldOf("name", "").forGetter(PageData::name),
				Codec.STRING.optionalFieldOf("blueprint", "").forGetter(PageData::blueprint),
				Codec.STRING.optionalFieldOf("effective_blueprint", "").forGetter(PageData::effectiveBlueprint),
				Codec.INT.optionalFieldOf("rank", 0).forGetter(PageData::rank),
				STRING_LIST.optionalFieldOf("trials", List.of()).forGetter(PageData::trials),
				STRING_LIST.optionalFieldOf("completed_trials", List.of()).forGetter(PageData::completedTrials),
				Codec.STRING.optionalFieldOf("mutation", "").forGetter(PageData::mutation),
				Codec.STRING.optionalFieldOf("forge_biome", "").forGetter(PageData::forgeBiome),
				Codec.LONG.optionalFieldOf("created_at", 0L).forGetter(PageData::createdAt),
				Codec.INT.optionalFieldOf("rules_version", 0).forGetter(PageData::rulesVersion)
		).apply(instance, PageData::new));

		private static PageData from(GrimoirePage page) {
			List<String> completed = new ArrayList<>();
			for (Identifier id : page.completedTrials()) {
				completed.add(id.toString());
			}
			return new PageData(
					page.id().toString(),
					page.displayName(),
					SpellDocumentCodec.encode(page.source()),
					SpellDocumentCodec.encode(page.effectiveSource()),
					page.rank(),
					page.trials().stream().map(Identifier::toString).toList(),
					completed,
					page.mutation() == null ? "" : page.mutation().toString(),
					page.forgeBiome() == null ? "" : page.forgeBiome().toString(),
					page.createdAt(),
					page.rulesVersion()
			);
		}

		private @Nullable GrimoirePage toPage() {
			UUID uuid;
			try {
				uuid = UUID.fromString(id);
			} catch (RuntimeException exception) {
				VoiceSorcery.LOGGER.warn("Skipping invalid page UUID in player progress: {}", id);
				return null;
			}
			SpellDocument base = tryDecodeDocument(blueprint);
			if (base == null) {
				VoiceSorcery.LOGGER.warn("Skipping invalid page blueprint in player progress: {}", blueprint);
				return null;
			}
			Identifier mutationId = tryParseId(mutation);
			SpellDocument effective = tryDecodeDocument(effectiveBlueprint);
			if (base instanceof Blueprint canonicalBase) {
				if (effective != null && !(effective instanceof Blueprint)) {
					effective = null;
				}
				Blueprint effectiveBlueprintDoc = effective instanceof Blueprint b ? b : null;
				if (effectiveBlueprintDoc == null || effectiveBlueprintDoc.form() == null) {
					effectiveBlueprintDoc = mutationId == null ? canonicalBase : canonicalBase.withMutation(mutationId);
				}
				effectiveBlueprintDoc = effectiveBlueprintDoc.canonical();
				if (mutationId == null) {
					mutationId = effectiveBlueprintDoc.mutation();
				}
				List<Identifier> assigned = new ArrayList<>();
				for (String raw : trials) {
					Identifier trial = tryParseId(raw);
					if (trial != null && TrialDefinition.byId(trial) != null && !assigned.contains(trial)) {
						assigned.add(trial);
					}
				}
				if (assigned.isEmpty()) {
					assigned = TrialService.selectTrials(uuid, canonicalBase);
				}
				Set<Identifier> completed = new LinkedHashSet<>();
				for (String raw : completedTrials) {
					Identifier trial = tryParseId(raw);
					if (trial != null && assigned.contains(trial)) {
						completed.add(trial);
					}
				}
				return new GrimoirePage(
						uuid,
						canonicalBase,
						effectiveBlueprintDoc,
						name == null ? "" : name,
						Math.max(0, rank),
						assigned,
						completed,
						mutationId,
						tryParseId(forgeBiome),
						Math.max(0L, createdAt),
						0
				);
			}
			if (base instanceof SpellProgram baseProgram) {
				if (effective != null && !(effective instanceof SpellProgram)) {
					effective = null;
				}
				SpellDocument effectiveDocument = effective == null ? baseProgram : effective;
				List<Identifier> assigned = new ArrayList<>();
				for (String raw : trials) {
					Identifier trial = tryParseId(raw);
					if (trial != null && TrialDefinition.byId(trial) != null && !assigned.contains(trial)) {
						assigned.add(trial);
					}
				}
				Set<Identifier> completed = new LinkedHashSet<>();
				for (String raw : completedTrials) {
					Identifier trial = tryParseId(raw);
					if (trial != null && assigned.contains(trial)) {
						completed.add(trial);
					}
				}
				try {
					return new GrimoirePage(
							uuid,
							baseProgram,
							effectiveDocument,
							name == null ? "" : name,
							Math.max(0, rank),
							assigned,
							completed,
							mutationId,
							tryParseId(forgeBiome),
							Math.max(0L, createdAt),
							Math.max(0, rulesVersion)
					);
				} catch (RuntimeException exception) {
					VoiceSorcery.LOGGER.warn("Skipping malformed schema-2 page in player progress: {}",
							exception.getMessage());
					return null;
				}
			}
			return null;
		}
	}

	private record ProgressData(
			int schemaVersion,
			List<String> knownWords,
			Map<String, CodexData> codex,
			List<PageData> pages,
			Map<String, String> spokenAliases,
			List<String> attunedOrder,
			boolean cantripEnrolled,
			int aether,
			Map<String, Long> cooldowns,
			long lastCastActivityTick,
			double regenAccumulator,
			boolean firstAttunementComplete,
			Map<String, CastStatsData> castStats
	) {
		private static final Codec<Map<String, CodexData>> CODEX_MAP = Codec.unboundedMap(Codec.STRING, CodexData.CODEC);
		private static final Codec<List<PageData>> PAGE_LIST = Codec.list(PageData.CODEC);
		private static final Codec<Map<String, CastStatsData>> CAST_STATS_MAP =
				Codec.unboundedMap(Codec.STRING, CastStatsData.CODEC);
		private static final Codec<ProgressData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Codec.INT.optionalFieldOf("schema_version", 0).forGetter(ProgressData::schemaVersion),
				STRING_LIST.optionalFieldOf("known_words", List.of()).forGetter(ProgressData::knownWords),
				CODEX_MAP.optionalFieldOf("codex", Map.of()).forGetter(ProgressData::codex),
				PAGE_LIST.optionalFieldOf("pages", List.of()).forGetter(ProgressData::pages),
				Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("spoken_aliases", Map.of())
						.forGetter(ProgressData::spokenAliases),
				STRING_LIST.optionalFieldOf("attuned_order", List.of()).forGetter(ProgressData::attunedOrder),
				Codec.BOOL.optionalFieldOf("cantrip_enrolled", false).forGetter(ProgressData::cantripEnrolled),
				Codec.INT.optionalFieldOf("aether", 0).forGetter(ProgressData::aether),
				COOLDOWN_MAP.optionalFieldOf("cooldowns", Map.of()).forGetter(ProgressData::cooldowns),
				Codec.LONG.optionalFieldOf("last_cast_tick", PlayerProgress.NO_CAST_TICK)
						.forGetter(ProgressData::lastCastActivityTick),
				Codec.DOUBLE.optionalFieldOf("regen_accumulator", 0.0).forGetter(ProgressData::regenAccumulator),
				Codec.BOOL.optionalFieldOf("first_attunement_complete", false)
						.forGetter(ProgressData::firstAttunementComplete),
				CAST_STATS_MAP.optionalFieldOf("cast_stats", Map.of()).forGetter(ProgressData::castStats)
		).apply(instance, ProgressData::new));

		private static ProgressData from(PlayerProgress progress) {
			List<String> known = new ArrayList<>();
			for (Identifier id : progress.knownWords()) {
				known.add(id.toString());
			}
			Map<String, CodexData> codexData = new LinkedHashMap<>();
			progress.codex().forEach((signature, entry) -> codexData.put(signature, CodexData.from(entry)));
			List<PageData> pageData = new ArrayList<>();
			for (GrimoirePage page : progress.pages().values()) {
				pageData.add(PageData.from(page));
			}
			Map<String, String> aliases = new LinkedHashMap<>();
			progress.spokenAliases().forEach((id, alias) -> aliases.put(id.toString(), alias));
			List<String> attuned = new ArrayList<>();
			for (UUID id : progress.attunedOrder()) {
				attuned.add(id.toString());
			}
			Map<String, Long> cooldowns = new LinkedHashMap<>();
			progress.cooldownEndTicks().forEach((id, endTick) -> cooldowns.put(id.toString(), endTick));
			Map<String, CastStatsData> stats = new LinkedHashMap<>();
			progress.castStats().forEach((id, pageStats) -> {
				if (id != null && pageStats != null && !pageStats.isEmpty()) {
					stats.put(id.toString(), CastStatsData.from(pageStats));
				}
			});
			return new ProgressData(
					PlayerProgress.CURRENT_SCHEMA_VERSION,
					known,
					codexData,
					pageData,
					aliases,
					attuned,
					progress.cantripEnrolled(),
					progress.aether(),
					cooldowns,
					progress.lastCastActivityTick(),
					progress.regenAccumulator(),
					progress.firstAttunementComplete(),
					stats
			);
		}

		private PlayerProgress toProgress(int loadedSchema) {
			PlayerProgress progress = new PlayerProgress();
			Set<Identifier> known = new LinkedHashSet<>();
			for (String raw : knownWords) {
				Identifier id = tryParseId(raw);
				if (id != null) {
					known.add(id);
				}
			}
			Map<String, CodexEntry> entries = new LinkedHashMap<>();
			for (CodexData data : codex.values()) {
				CodexEntry entry = data.toEntry();
				if (entry != null) {
					entries.put(entry.signature(), entry);
				}
			}
			Map<UUID, GrimoirePage> pagesMap = new LinkedHashMap<>();
			for (PageData data : pages) {
				GrimoirePage page = data.toPage();
				if (page != null) {
					pagesMap.put(page.id(), page);
				}
			}
			Map<UUID, String> aliasMap = new LinkedHashMap<>();
			if (spokenAliases != null) {
				for (Map.Entry<String, String> entry : spokenAliases.entrySet()) {
					try {
						if (entry.getKey() != null && entry.getValue() != null && !entry.getValue().isBlank()) {
							aliasMap.put(UUID.fromString(entry.getKey()), entry.getValue());
						}
					} catch (RuntimeException ignored) {
					}
				}
			}
			List<UUID> order = new ArrayList<>();
			for (String raw : attunedOrder) {
				try {
					UUID id = UUID.fromString(raw);
					if (pagesMap.containsKey(id) && !order.contains(id)) {
						order.add(id);
					}
				} catch (RuntimeException ignored) {
				}
			}
			Map<UUID, Long> cooldownMap = new LinkedHashMap<>();
			for (Map.Entry<String, Long> entry : cooldowns.entrySet()) {
				try {
					UUID id = UUID.fromString(entry.getKey());
					if (entry.getValue() != null) {
						cooldownMap.put(id, entry.getValue());
					}
				} catch (RuntimeException ignored) {
				}
			}
			Map<UUID, PageCastStats> statsMap = new LinkedHashMap<>();
			if (castStats != null) {
				for (Map.Entry<String, CastStatsData> entry : castStats.entrySet()) {
					if (entry.getKey() == null || entry.getValue() == null) {
						continue;
					}
					try {
						UUID id = UUID.fromString(entry.getKey());
						PageCastStats stats = entry.getValue().toStats();
						if (pagesMap.containsKey(id) && !stats.isEmpty()) {
							statsMap.put(id, stats);
						}
					} catch (RuntimeException ignored) {
					}
				}
			}
			boolean migratedFirstAttunement = firstAttunementComplete;
			if (loadedSchema < PlayerProgress.CURRENT_SCHEMA_VERSION && cantripEnrolled) {
				migratedFirstAttunement = true;
			}
			progress.copyFromData(
					known,
					entries,
					pagesMap,
					statsMap,
					aliasMap,
					order,
					cantripEnrolled,
					aether,
					cooldownMap,
					lastCastActivityTick,
					regenAccumulator,
					migratedFirstAttunement
			);
			progress.migrateToCurrentSchema();
			return progress;
		}
	}

	public static final Codec<PlayerProgress> CODEC = Codec.of(ProgressCodec::encode, ProgressCodec::decode);

	private ProgressCodec() {
	}

	private static <T> DataResult<T> encode(PlayerProgress input, DynamicOps<T> ops, T prefix) {
		if (input.isBlocked()) {
			Tag raw = input.rawSnapshot();
			if (raw != null) {
				try {
					@SuppressWarnings("unchecked")
					T converted = (T) NbtOps.INSTANCE.convertTo(ops, raw);
					return DataResult.success(converted);
				} catch (RuntimeException exception) {
					VoiceSorcery.LOGGER.warn("Could not re-encode blocked VoiceSorcery progress: {}", exception.getMessage());
				}
			}
			return DataResult.error(() -> "Blocked VoiceSorcery progress has no raw snapshot");
		}
		return ProgressData.CODEC.encode(ProgressData.from(input), ops, prefix);
	}

	private static <T> DataResult<Pair<PlayerProgress, T>> decode(DynamicOps<T> ops, T input) {
		int schema = readSchemaVersion(ops, input);
		if (schema < 0 || schema > PlayerProgress.CURRENT_SCHEMA_VERSION) {
			VoiceSorcery.LOGGER.warn(
					"Unknown VoiceSorcery progress schemaVersion {} (supported <= {}); failing closed for this player",
					schema,
					PlayerProgress.CURRENT_SCHEMA_VERSION
			);
			Tag raw = null;
			try {
				raw = (Tag) ops.convertTo(NbtOps.INSTANCE, input);
			} catch (RuntimeException exception) {
				VoiceSorcery.LOGGER.warn("Could not capture raw blocked progress: {}", exception.getMessage());
			}
			PlayerProgress blocked = PlayerProgress.blocked(schema, raw);
			return DataResult.success(Pair.of(blocked, ops.empty()));
		}
		DataResult<Pair<ProgressData, T>> decoded = ProgressData.CODEC.decode(ops, input);
		if (decoded.result().isEmpty()) {
			return DataResult.error(() -> "Invalid VoiceSorcery progress data: "
					+ decoded.error().map(error -> error.message()).orElse("unknown error"));
		}
		Pair<ProgressData, T> pair = decoded.result().get();
		return DataResult.success(Pair.of(pair.getFirst().toProgress(schema), pair.getSecond()));
	}

	private static <T> int readSchemaVersion(DynamicOps<T> ops, T input) {
		return ops.get(input, "schema_version")
				.result()
				.flatMap(value -> ops.getNumberValue(value).result())
				.map(Number::intValue)
				.orElse(0);
	}

	private static @Nullable SpellDocument tryDecodeDocument(String json) {
		if (json == null || json.isBlank()) {
			return null;
		}
		try {
			return SpellDocumentCodec.decode(json);
		} catch (RuntimeException exception) {
			return null;
		}
	}

	private static @Nullable Identifier tryParseId(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		try {
			return Identifier.parse(raw);
		} catch (RuntimeException exception) {
			return null;
		}
	}
}
