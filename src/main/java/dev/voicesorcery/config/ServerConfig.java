package dev.voicesorcery.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.Word;
import dev.voicesorcery.word.WordRegistry;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.resources.Identifier;

/**
 * Server-authoritative configuration for VoiceSorcery. The file is generated
 * with defaults under {@code config/voicesorcery/server.json} and can be
 * reloaded at runtime with the operator command.
 */
public final class ServerConfig {
	public static final int CURRENT_SCHEMA_VERSION = 1;

	// These limits mirror the hard caps in docs/plan.md Phase 3. Config may
	// tighten them, but never raise them.
	public static final int HARD_MAX_PROJECTILES_PER_CASTER = 8;
	public static final int HARD_MAX_SPLIT_CHILDREN = 2;
	public static final int HARD_MAX_CANDIDATE_ENTITIES = 16;
	public static final int HARD_MAX_SHOCK_CHAIN_JUMPS = 4;
	public static final int HARD_MAX_BLEED_STACKS_PER_TARGET = 8;
	public static final int HARD_MAX_ACTIVE_STATUSES = 512;
	public static final int HARD_MAX_MODIFIERS_PER_BLUEPRINT = 2;
	public static final int HARD_MAX_CONE_TARGETS = 16;
	public static final int HARD_MAX_PIERCE_TARGETS = 5;
	public static final int HARD_MAX_DETONATE_TARGETS = 16;
	public static final int HARD_MAX_CHAIN_JUMPS = 4;
	public static final int HARD_MAX_PENDING_AFTERSHOCKS = 256;
	public static final double HARD_MAX_AREA_RADIUS_CAP = 16.0;
	public static final int HARD_MAX_PROGRAM_NODES = 64;
	public static final int HARD_MAX_PROGRAM_EDGES = 128;
	public static final int HARD_MAX_COMPILED_OPS = 256;
	public static final int HARD_MAX_CAST_INSTANCES_PER_CASTER = 16;
	public static final int HARD_MAX_CAST_INSTANCES_TOTAL = 256;
	public static final int HARD_MAX_PERSISTENT_EMITTERS_PER_CASTER = 16;
	public static final int HARD_MAX_PERSISTENT_EMITTERS_TOTAL = 128;
	public static final int HARD_MAX_ACTIVE_TRIGGERS_PER_CAST = 32;
	public static final int HARD_MAX_ACTIVE_TRIGGERS_TOTAL = 256;
	public static final int HARD_MAX_SCHEDULED_PROGRAM_TASKS = 4096;
	public static final int HARD_MAX_PROGRAM_TASKS_PER_TICK = 1024;
	public static final int HARD_MAX_TRIGGER_FIRES_PER_NODE = 256;
	public static final int HARD_MAX_TRIGGER_DEPTH = 8;
	public static final int HARD_MAX_PROGRAM_DURATION_TICKS = 1200;
	public static final int HARD_MAX_PROGRAM_DELAY_TICKS = 200;
	public static final int HARD_MAX_PROGRAM_CHARGE_TICKS = 200;
	public static final int HARD_MAX_PROGRAM_INTERVAL_TICKS = 200;
	public static final int HARD_MAX_PROGRAM_REPEAT_COUNT = 64;
	public static final double HARD_MAX_PROGRAM_TOLL_HP = 50.0;
	public static final double HARD_MAX_PROGRAM_MIN_HEALTH = 20.0;
	public static final int HARD_MAX_VORTEX_TARGETS = 16;
	public static final double HARD_MAX_SEEK_RANGE = 48.0;
	public static final int HARD_MAX_GRAPH_DOCUMENT_CHARS = 32768;
	/** Absolute technical safety ceilings for resolved cast plans (never balance values). */
	public static final double HARD_MAX_TECHNICAL_EFFECT_RADIUS = 64.0;
	public static final int HARD_MAX_TECHNICAL_CANDIDATE_SCAN = 4096;
	public static final int HARD_MAX_TECHNICAL_SCHEDULED_TASKS = 4096;
	public static final int HARD_MAX_TECHNICAL_ACTIVE_PLANS = 512;
	public static final int HARD_MAX_TECHNICAL_TRIGGER_DEPTH = 8;
	public static final int HARD_MAX_TECHNICAL_PACKET_BYTES = 262144;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	public int schemaVersion = CURRENT_SCHEMA_VERSION;
	// Release default: operator debug commands stay off unless a server owner
	// explicitly enables them in config/voicesorcery/server.json (or /reloads).
	public boolean debugCommandsEnabled = false;
	public Pvp pvp = new Pvp();
	public Caps caps = new Caps();
	public Spells spells = new Spells();
	public Voice voice = new Voice();
	public SpellcraftLlm spellcraftLlm = new SpellcraftLlm();
	public Limits limits = new Limits();
	public BalanceData balance = BalanceData.defaults();

	public static final class Pvp {
		public boolean enabled = true;
		public double damageScale = 0.5;
		public double controlScale = 0.5;
		public boolean friendlyFire = false;
	}

	public static final class Caps {
		public int maxProjectilesPerCaster = HARD_MAX_PROJECTILES_PER_CASTER;
		public int maxSplitChildrenPerProjectile = HARD_MAX_SPLIT_CHILDREN;
		public int maxCandidateEntitiesPerHit = HARD_MAX_CANDIDATE_ENTITIES;
		public int maxBleedStacksPerTarget = 5;
		public int maxActiveStatuses = 256;
		public int maxModifiersPerBlueprint = HARD_MAX_MODIFIERS_PER_BLUEPRINT;
		public int maxConeTargets = 6;
		public int maxPierceTargets = 3;
		public int maxDetonateTargets = 8;
		public int maxPendingAftershocks = 128;
		public int maxProgramNodes = 32;
		public int maxProgramEdges = 64;
		public int maxCompiledOps = 128;
		public int maxCastInstancesPerCaster = 8;
		public int maxCastInstancesTotal = 128;
		public int maxPersistentEmittersPerCaster = 8;
		public int maxPersistentEmittersTotal = 64;
		public int maxActiveTriggersPerCast = 16;
		public int maxActiveTriggersTotal = 128;
		public int maxScheduledProgramTasks = 1024;
		public int maxProgramTasksPerTick = 256;
		public int maxTriggerFiresPerNode = 64;
		public int maxTriggerDepth = 4;
		public int maxVortexTargets = 8;
		public double maxSeekRange = 24.0;
		public int maxGraphDocumentChars = HARD_MAX_GRAPH_DOCUMENT_CHARS;
	}

	public static final class WandCapsData {
		public int weightCap = 6;
		public int maxAether = 100;
		public int attunedPages = 3;
		public int rankCap = 1;
	}

	public static final class WandPowerData {
		public double damageMultiplier = 1.0;
		public double controlMultiplier = 1.0;
	}

	public static final class BalanceData {
		public Map<String, Integer> wordWeights = new LinkedHashMap<>();
		public Map<String, Integer> mutationWeights = new LinkedHashMap<>();
		public Map<String, Integer> formCooldownBaseTicks = new LinkedHashMap<>();
		public Map<String, Integer> effectAreaFactors = new LinkedHashMap<>();
		public Map<String, WandCapsData> wandCaps = new LinkedHashMap<>();
		public Map<String, WandPowerData> wandPower = new LinkedHashMap<>();
		public double focusDamageBonusPerPoint = 0.0;
		public double focusControlBonusPerPoint = 0.10;
		public int rangeSurchargePerLevel = 1;
		public int sizeSurchargePerLevel = 1;
		public int aetherPerWeight = 5;
		public int channelBaseTicks = 10;
		public int channelTicksPerWeight = 3;
		public int cooldownTicksPerWeight = 5;
		public int cantripAetherCost = 0;
		public int minRangeLevel = 0;
		public int maxRangeLevel = 2;
		public int minSizeLevel = 0;
		public int maxSizeLevel = 2;
		public int apprenticeBaseComplexity = 10;
		public int adeptBaseComplexity = 20;
		public int mastersBaseComplexity = 36;
		public int apprenticeBasePower = 8;
		public int adeptBasePower = 16;
		public int mastersBasePower = 28;
		public int researchComplexityBonusMax = 8;
		public int completedPagePowerBonusMax = 4;
		public int completedPagePowerBonus = 2;
		public int chargePowerTicksPerAllowance = 4;
		public int tollPowerAllowancePerHp = 3;

		public static BalanceData defaults() {
			BalanceData data = new BalanceData();
			BalanceDefaults defaults = BalanceDefaults.defaults();
			defaults.wordWeights().forEach((id, value) -> data.wordWeights.put(id.toString(), value));
			defaults.mutationWeights().forEach((id, value) -> data.mutationWeights.put(id.toString(), value));
			defaults.formCooldownBaseTicks().forEach((id, value) -> data.formCooldownBaseTicks.put(id.toString(), value));
			defaults.effectAreaFactors().forEach((id, value) -> data.effectAreaFactors.put(id.toString(), value));
			for (WandTier tier : WandTier.values()) {
				WandTier.Caps caps = defaults.caps(tier);
				WandCapsData capsData = new WandCapsData();
				capsData.weightCap = caps.weightCap();
				capsData.maxAether = caps.maxAether();
				capsData.attunedPages = caps.attunedPages();
				capsData.rankCap = caps.rankCap();
				data.wandCaps.put(tier.id(), capsData);
			}
			defaults.wandPower().forEach((tier, power) -> {
				WandPowerData powerData = new WandPowerData();
				powerData.damageMultiplier = power.damage();
				powerData.controlMultiplier = power.control();
				data.wandPower.put(tier.id(), powerData);
			});
			data.focusDamageBonusPerPoint = defaults.focusDamageBonusPerPoint();
			data.focusControlBonusPerPoint = defaults.focusControlBonusPerPoint();
			data.rangeSurchargePerLevel = defaults.rangeSurchargePerLevel();
			data.sizeSurchargePerLevel = defaults.sizeSurchargePerLevel();
			data.aetherPerWeight = defaults.aetherPerWeight();
			data.channelBaseTicks = defaults.channelBaseTicks();
			data.channelTicksPerWeight = defaults.channelTicksPerWeight();
			data.cooldownTicksPerWeight = defaults.cooldownTicksPerWeight();
			data.cantripAetherCost = defaults.cantripAetherCost();
			data.minRangeLevel = defaults.minRangeLevel();
			data.maxRangeLevel = defaults.maxRangeLevel();
			data.minSizeLevel = defaults.minSizeLevel();
			data.maxSizeLevel = defaults.maxSizeLevel();
			return data;
		}
	}

	public static final class Voice {
		public boolean bonusEnabled = true;
		public double channelMultiplier = 0.6;
		public double cooldownMultiplier = 0.75;
		// Voice-only: subtract recognition latency from the channel time (1.0 = one
		// tick removed per tick the server spent recognizing), down to a small floor.
		public boolean latencyCompensationEnabled = true;
		public double latencyCompensationRatio = 1.0;
		public int minVoiceChannelTicks = 2;
		public Recognition recognition = new Recognition();
	}

	/** Host-side whisper.cpp-compatible speech service. Clients send audio to the Minecraft server, which calls this local endpoint. */
	public static final class Recognition {
		public boolean enabled = true;
		public String endpoint = "http://127.0.0.1:9934";
		public int requestTimeoutMs = 6000;
		public int maxConcurrentRequests = 10;
		public int maxQueuedRequests = 10;
		public int maxAudioMs = 4000;
		public int healthIntervalMs = 3000;
	}

	/**
	 * Host-local, experimental spell authoring endpoint. Clients never see or
	 * configure this block: the Minecraft server calls the loopback
	 * OpenAI-compatible model service on behalf of players.
	 */
	public static final class SpellcraftLlm {
		public boolean enabled = true;
		public String endpoint = "http://127.0.0.1:9935/v1";
		public String model = "";
		public int requestTimeoutMs = 30000;
		public int maxConcurrentRequests = 1;
		public int maxQueuedRequests = 2;
		public int maxPromptChars = 800;
		public int maxCandidates = 2;
		public int maxRevisionPasses = 2;
		public int maxOutputTokens = 1200;
		public int healthIntervalMs = 5000;
	}


	/**
	 * Technical safety ceilings for resolved cast plans. These are deliberately
	 * distinct from deprecated balance caps (such as spells.maxAreaRadius) and
	 * default high enough for normal play well beyond 20-block effects. Lowering
	 * one records a visible requested/effective note; it never silently rewrites
	 * authored values. Absent keys receive these defaults; old balance keys are
	 * never copied into this block.
	 */
	public static final class Limits {
		public double maxEffectRadius = HARD_MAX_TECHNICAL_EFFECT_RADIUS;
		public int maxCandidateEntitiesPerScan = 1024;
		public int maxScheduledTasks = HARD_MAX_TECHNICAL_SCHEDULED_TASKS;
		public int maxActivePlans = 256;
		public int maxTriggerDepth = HARD_MAX_TECHNICAL_TRIGGER_DEPTH;
		public int maxPacketBytes = 131072;
	}

	public static final class Spells {
		public double flickSpeed = 1.5;
		public int flickLifetimeTicks = 80;
		public int[] sizeRadii = { 0, 2, 3 };
		public int[] blinkDistances = { 15, 19, 23 };
		public int wardDurationTicks = 100;
		public int wardAbsorptionHp = 4;
		public double emberDamage = 5.0;
		public int emberFireTicks = 80;
		public int emberMaxFireTicks = 240;
		public int cinderBonusFireTicks = 40;
		public int flareBonusRadius = 1;
		public double galeHorizontal = 2.0;
		public double galeUpward = 0.35;
		public double gustMultiplier = 1.35;
		public double updraftBonusLift = 0.45;
		public double rimeDamage = 4.0;
		public int rimeSlowTicks = 80;
		public int rimeSlowAmplifier = 0;
		public int rimeFreezeTicks = 60;
		public int deepChillBonusSlowTicks = 40;
		public int deepChillBonusFreezeTicks = 30;
		public double frostbiteBonusDamage = 3.0;
		public double shockDamage = 10.0;
		public double overloadDamageMultiplier = 1.6;
		public double shockChainRange = 6.0;
		public int shockChainMaxJumps = 2;
		public double shockChainFalloff = 0.65;
		public double rendDamage = 5.0;
		public double rendBleedDamagePerStack = 0.75;
		public int rendBleedIntervalTicks = 20;
		public int rendBleedDurationTicks = 100;
		public int rendBleedMaxDurationTicks = 200;
		public double deepCutBleedMultiplier = 1.5;
		public int deepCutBonusDurationTicks = 20;
		public double sunderArmorReduction = 0.25;
		public int sunderDurationTicks = 120;
		public double cantripKnockback = 0.2;
		public double splitChildPotency = 0.6;
		public int splitChildLifetimeTicks = 40;
		public double splitSpreadDegrees = 25.0;
		public int[] beamRanges = { 12, 16, 20 };
		public double beamHitRadius = 0.35;
		public int[] coneRanges = { 4, 6, 8 };
		public double[] coneHalfAnglesDegrees = { 30.0, 40.0, 50.0 };
		public double flareConeHalfAngleBonusDegrees = 10.0;
		public double quakeDamage = 6.0;
		public double quakeBaseRadius = 2.0;
		public double quakeKnockbackHorizontal = 1.25;
		public double quakeKnockbackUpward = 0.15;
		public int quakeStaggerTicks = 30;
		public int quakeStaggerAmplifier = 0;
		public int quakeAftershockDelayTicks = 20;
		public double quakeAftershockPotency = 0.6;
		public double quakeAftershockPullStrength = 1.0;
		public int quakeAftershockPullTicks = 4;
		public int quakeConcussionBonusStaggerTicks = 20;
		public int quakeConcussionWeaknessTicks = 60;
		public double maxAreaRadius = 8.0;
		public double chainRange = 6.0;
		public int chainMaxJumps = 2;
		public double chainFalloff = 0.65;
		public double pierceFalloff = 0.7;
		public double detonateBonusRadius = 1.0;
		public int damageDelayInternalCooldownTicks = 5;
		public int damageDelayCapTicks = 40;
		public int damageDelayBaseTicks = 5;
		public double damageDelayPerDamage = 2.5;
		public double aetherRegenPerSecond = 4.0;
		public int aetherRegenDelayTicks = 40;
		public int programMaxDurationTicks = 400;
		public int programMaxDelayTicks = 100;
		public int programMaxChargeTicks = 100;
		public int programMaxIntervalTicks = 100;
		public int programMaxRepeatCount = 16;
		public double programMaxTollHp = 10.0;
		public double programMinHealthAfterToll = 1.0;
		public int auraDefaultDurationTicks = 100;
		public int auraDefaultIntervalTicks = 20;
		public double auraBaseRadius = 3.0;
		public int zoneDefaultDurationTicks = 100;
		public int zoneDefaultIntervalTicks = 20;
		public double zonePlacementRange = 16.0;
		public double zoneBaseRadius = 3.0;
		public int sigilDefaultDurationTicks = 200;
		public int sigilArmDelayTicks = 20;
		public double sigilPlacementRange = 16.0;
		public double sigilBaseRadius = 2.5;
		public int skyfallBaseCount = 3;
		public int skyfallSizeCountBonus = 1;
		public double skyfallSpacing = 2.0;
		public double skyfallHeight = 10.0;
		public double skyfallBaseRadius = 2.0;
		public double vortexDefaultRadius = 3.5;
		public double vortexPullStrength = 1.0;
		public double vortexCollapseRadiusBonus = 1.0;
		public double vortexCollapseStrengthBonus = 0.5;
		public double vortexCrushMinDistance = 1.0;
		public double vortexCrushDamage = 4.0;
		public int vortexCrushStaggerTicks = 20;
		public double shoutRadiusMultiplier = 1.25;
		public double shoutRangeMultiplier = 1.25;
		public double shoutConeAngleMultiplier = 1.20;
		public double shoutKnockbackMultiplier = 1.20;
		public double shoutAetherMultiplier = 1.5;
		public double shoutCooldownMultiplier = 1.25;
		public double shoutChannelMultiplier = 1.0;
	}

	public static Path configPath() {
		return FabricLoader.getInstance().getConfigDir().resolve("voicesorcery").resolve("server.json");
	}

	/** Loads and validates the config, creating the default file if missing. */
	public static ServerConfig loadOrCreate() {
		Path path = configPath();
		if (!Files.exists(path)) {
			ServerConfig defaults = new ServerConfig();
			try {
				defaults.save(path);
			} catch (IOException exception) {
				VoiceSorcery.LOGGER.warn("Could not write default server config to {}: {}", path, exception.getMessage());
			}
			return defaults;
		}

		try (Reader reader = Files.newBufferedReader(path)) {
			JsonElement fileElement = JsonParser.parseReader(reader);
			if (!fileElement.isJsonObject()) {
				throw new IllegalArgumentException("Server config root must be a JSON object");
			}
			return fromMergedJson(fileElement.getAsJsonObject());
		} catch (IOException | JsonSyntaxException | IllegalArgumentException exception) {
			VoiceSorcery.LOGGER.warn("Invalid server config at {} ({}); using defaults", path, exception.getMessage());
			return new ServerConfig();
		}
	}

	/**
	 * Deep-merges a loaded JSON object over current defaults so older config
	 * files gain additive fields, then deserializes and clamps the result.
	 */
	public static ServerConfig fromMergedJson(JsonObject loaded) {
		Objects.requireNonNull(loaded, "loaded");
		logDeprecatedBalanceKeys(loaded);
		JsonObject merged = GSON.toJsonTree(new ServerConfig()).getAsJsonObject();
		deepMerge(merged, loaded);
		ServerConfig config = GSON.fromJson(merged, ServerConfig.class);
		if (config == null) {
			throw new IllegalArgumentException("Server config deserialized to null");
		}
		config.validateAndClamp();
		return config;
	}


	private static void logDeprecatedBalanceKeys(JsonObject loaded) {
		java.util.List<String> legacy = new java.util.ArrayList<>();
		JsonElement spellsElement = loaded.get("spells");
		if (spellsElement != null && spellsElement.isJsonObject()
				&& spellsElement.getAsJsonObject().has("maxAreaRadius")) {
			legacy.add("spells.maxAreaRadius");
		}
		JsonElement capsElement = loaded.get("caps");
		if (capsElement != null && capsElement.isJsonObject()) {
			for (String key : java.util.List.of("maxDetonateTargets", "maxVortexTargets",
					"maxConeTargets", "maxPierceTargets")) {
				if (capsElement.getAsJsonObject().has(key)) {
					legacy.add("caps." + key);
				}
			}
		}
		if (!legacy.isEmpty()) {
			VoiceSorcery.LOGGER.warn("Server config contains deprecated balance ceiling keys {}; "
					+ "they are ignored by resolved cast plans and are not migrated into limits.* technical ceilings",
					legacy);
		}
	}

	private static void deepMerge(JsonObject base, JsonObject overlay) {
		for (Map.Entry<String, JsonElement> entry : overlay.entrySet()) {
			JsonElement existing = base.get(entry.getKey());
			if (existing != null && existing.isJsonObject() && entry.getValue().isJsonObject()) {
				deepMerge(existing.getAsJsonObject(), entry.getValue().getAsJsonObject());
			} else {
				base.add(entry.getKey(), entry.getValue());
			}
		}
	}

	public void save(Path path) throws IOException {
		Files.createDirectories(path.getParent());
		try (Writer writer = Files.newBufferedWriter(path)) {
			GSON.toJson(this, writer);
		}
	}

	/** Returns the live balance defaults with any config overrides applied. */
	public BalanceDefaults toBalanceDefaults() {
		BalanceDefaults defaults = BalanceDefaults.defaults();
		BalanceDefaults.Builder builder = defaults.toBuilder();
		BalanceData data = balance == null ? BalanceData.defaults() : balance;

		Map<String, Integer> words = data.wordWeights == null ? Map.of() : data.wordWeights;
		for (Word word : WordRegistry.all()) {
			builder.wordWeight(word.id(), intOverride(words, word.id(), defaults.wordWeight(word.id())));
		}
		Map<String, Integer> mutations = data.mutationWeights == null ? Map.of() : data.mutationWeights;
		for (MutationRegistry.Definition definition : MutationRegistry.all()) {
			builder.mutationWeight(definition.id(), intOverride(mutations, definition.id(), defaults.mutationWeight(definition.id())));
		}
		Map<String, Integer> cooldowns = data.formCooldownBaseTicks == null ? Map.of() : data.formCooldownBaseTicks;
		for (Identifier formId : WordRegistry.forms().stream().map(word -> word.id()).toList()) {
			builder.formCooldownBaseTicks(formId, intOverride(cooldowns, formId, defaults.formCooldownBaseTicks(formId)));
		}
		Map<String, Integer> areaFactors = data.effectAreaFactors == null ? Map.of() : data.effectAreaFactors;
		for (Identifier effectId : WordRegistry.effects().stream().map(word -> word.id()).toList()) {
			builder.effectAreaFactor(effectId, intOverride(areaFactors, effectId, defaults.effectAreaFactor(effectId)));
		}
		Map<String, WandCapsData> capsMap = data.wandCaps == null ? Map.of() : data.wandCaps;
		for (WandTier tier : WandTier.values()) {
			WandCapsData capsData = capsMap.get(tier.id());
			if (capsData != null) {
				builder.wandCaps(tier, new WandTier.Caps(capsData.weightCap, capsData.maxAether, capsData.attunedPages, capsData.rankCap));
			}
		}
		Map<String, WandPowerData> powerMap = data.wandPower == null ? Map.of() : data.wandPower;
		for (WandTier tier : WandTier.values()) {
			WandTier.Power fallback = defaults.power(tier);
			WandPowerData powerData = powerMap.get(tier.id());
			if (powerData != null
					&& isFiniteInRange(powerData.damageMultiplier, 0.1, 10.0)
					&& isFiniteInRange(powerData.controlMultiplier, 0.1, 10.0)) {
				builder.wandPower(tier, new WandTier.Power(powerData.damageMultiplier, powerData.controlMultiplier));
			} else {
				builder.wandPower(tier, fallback);
			}
		}

		builder.focusDamageBonusPerPoint(isFiniteInRange(data.focusDamageBonusPerPoint, 0.0, 2.0)
						? data.focusDamageBonusPerPoint
						: defaults.focusDamageBonusPerPoint())
				.focusControlBonusPerPoint(isFiniteInRange(data.focusControlBonusPerPoint, 0.0, 2.0)
						? data.focusControlBonusPerPoint
						: defaults.focusControlBonusPerPoint())
				.rangeSurchargePerLevel(data.rangeSurchargePerLevel)
				.sizeSurchargePerLevel(data.sizeSurchargePerLevel)
				.aetherPerWeight(data.aetherPerWeight)
				.channelBaseTicks(data.channelBaseTicks)
				.channelTicksPerWeight(data.channelTicksPerWeight)
				.cooldownTicksPerWeight(data.cooldownTicksPerWeight)
				.cantripAetherCost(data.cantripAetherCost)
				.rangeLevels(data.minRangeLevel, data.maxRangeLevel)
				.sizeLevels(data.minSizeLevel, data.maxSizeLevel);
		return builder.build();
	}

	private static boolean isFiniteInRange(double value, double min, double max) {
		return Double.isFinite(value) && value >= min && value <= max;
	}

	private static int intOverride(Map<String, Integer> map, Identifier id, int fallback) {
		Integer value = map.get(id.toString());
		return value == null ? fallback : value;
	}

	private void validateAndClamp() {
		if (schemaVersion != CURRENT_SCHEMA_VERSION) {
			VoiceSorcery.LOGGER.warn("Server config schemaVersion {} is not {}; reading fields defensively",
					schemaVersion, CURRENT_SCHEMA_VERSION);
		}
		if (pvp == null) {
			pvp = new Pvp();
		}
		pvp.damageScale = clampUnit(pvp.damageScale, "pvp.damageScale");
		pvp.controlScale = clampUnit(pvp.controlScale, "pvp.controlScale");
		if (caps == null) {
			caps = new Caps();
		}
		caps.maxProjectilesPerCaster = clamp(caps.maxProjectilesPerCaster, 1, HARD_MAX_PROJECTILES_PER_CASTER,
				"caps.maxProjectilesPerCaster");
		caps.maxSplitChildrenPerProjectile = clamp(caps.maxSplitChildrenPerProjectile, 0, HARD_MAX_SPLIT_CHILDREN,
				"caps.maxSplitChildrenPerProjectile");
		caps.maxCandidateEntitiesPerHit = clamp(caps.maxCandidateEntitiesPerHit, 1, HARD_MAX_CANDIDATE_ENTITIES,
				"caps.maxCandidateEntitiesPerHit");
		caps.maxBleedStacksPerTarget = clamp(caps.maxBleedStacksPerTarget, 1, HARD_MAX_BLEED_STACKS_PER_TARGET,
				"caps.maxBleedStacksPerTarget");
		caps.maxActiveStatuses = clamp(caps.maxActiveStatuses, 1, HARD_MAX_ACTIVE_STATUSES,
				"caps.maxActiveStatuses");
		caps.maxModifiersPerBlueprint = clamp(caps.maxModifiersPerBlueprint, 0, HARD_MAX_MODIFIERS_PER_BLUEPRINT,
				"caps.maxModifiersPerBlueprint");
		caps.maxConeTargets = clamp(caps.maxConeTargets, 1, HARD_MAX_CONE_TARGETS, "caps.maxConeTargets");
		caps.maxPierceTargets = clamp(caps.maxPierceTargets, 1, HARD_MAX_PIERCE_TARGETS, "caps.maxPierceTargets");
		caps.maxDetonateTargets = clamp(caps.maxDetonateTargets, 1, HARD_MAX_DETONATE_TARGETS,
				"caps.maxDetonateTargets");
		caps.maxPendingAftershocks = clamp(caps.maxPendingAftershocks, 0, HARD_MAX_PENDING_AFTERSHOCKS,
				"caps.maxPendingAftershocks");
		caps.maxProgramNodes = clamp(caps.maxProgramNodes, 1, HARD_MAX_PROGRAM_NODES, "caps.maxProgramNodes");
		caps.maxProgramEdges = clamp(caps.maxProgramEdges, 0, HARD_MAX_PROGRAM_EDGES, "caps.maxProgramEdges");
		caps.maxCompiledOps = clamp(caps.maxCompiledOps, 1, HARD_MAX_COMPILED_OPS, "caps.maxCompiledOps");
		caps.maxCastInstancesPerCaster = clamp(caps.maxCastInstancesPerCaster, 1, HARD_MAX_CAST_INSTANCES_PER_CASTER,
				"caps.maxCastInstancesPerCaster");
		caps.maxCastInstancesTotal = clamp(caps.maxCastInstancesTotal, 1, HARD_MAX_CAST_INSTANCES_TOTAL,
				"caps.maxCastInstancesTotal");
		caps.maxPersistentEmittersPerCaster = clamp(caps.maxPersistentEmittersPerCaster, 0,
				HARD_MAX_PERSISTENT_EMITTERS_PER_CASTER, "caps.maxPersistentEmittersPerCaster");
		caps.maxPersistentEmittersTotal = clamp(caps.maxPersistentEmittersTotal, 0,
				HARD_MAX_PERSISTENT_EMITTERS_TOTAL, "caps.maxPersistentEmittersTotal");
		caps.maxActiveTriggersPerCast = clamp(caps.maxActiveTriggersPerCast, 0, HARD_MAX_ACTIVE_TRIGGERS_PER_CAST,
				"caps.maxActiveTriggersPerCast");
		caps.maxActiveTriggersTotal = clamp(caps.maxActiveTriggersTotal, 0, HARD_MAX_ACTIVE_TRIGGERS_TOTAL,
				"caps.maxActiveTriggersTotal");
		caps.maxScheduledProgramTasks = clamp(caps.maxScheduledProgramTasks, 1, HARD_MAX_SCHEDULED_PROGRAM_TASKS,
				"caps.maxScheduledProgramTasks");
		caps.maxProgramTasksPerTick = clamp(caps.maxProgramTasksPerTick, 1, HARD_MAX_PROGRAM_TASKS_PER_TICK,
				"caps.maxProgramTasksPerTick");
		caps.maxTriggerFiresPerNode = clamp(caps.maxTriggerFiresPerNode, 1, HARD_MAX_TRIGGER_FIRES_PER_NODE,
				"caps.maxTriggerFiresPerNode");
		caps.maxTriggerDepth = clamp(caps.maxTriggerDepth, 1, HARD_MAX_TRIGGER_DEPTH, "caps.maxTriggerDepth");
		caps.maxVortexTargets = clamp(caps.maxVortexTargets, 1, HARD_MAX_VORTEX_TARGETS,
				"caps.maxVortexTargets");
		caps.maxSeekRange = clamp(caps.maxSeekRange, 1.0, HARD_MAX_SEEK_RANGE, "caps.maxSeekRange");
		caps.maxGraphDocumentChars = clamp(caps.maxGraphDocumentChars, 512, HARD_MAX_GRAPH_DOCUMENT_CHARS,
				"caps.maxGraphDocumentChars");
		if (limits == null) {
			limits = new Limits();
		}
		limits.maxEffectRadius = clamp(limits.maxEffectRadius, 0.0, HARD_MAX_TECHNICAL_EFFECT_RADIUS,
				"limits.maxEffectRadius");
		limits.maxCandidateEntitiesPerScan = clamp(limits.maxCandidateEntitiesPerScan, 1,
				HARD_MAX_TECHNICAL_CANDIDATE_SCAN, "limits.maxCandidateEntitiesPerScan");
		limits.maxScheduledTasks = clamp(limits.maxScheduledTasks, 1, HARD_MAX_TECHNICAL_SCHEDULED_TASKS,
				"limits.maxScheduledTasks");
		limits.maxActivePlans = clamp(limits.maxActivePlans, 1, HARD_MAX_TECHNICAL_ACTIVE_PLANS,
				"limits.maxActivePlans");
		limits.maxTriggerDepth = clamp(limits.maxTriggerDepth, 1, HARD_MAX_TECHNICAL_TRIGGER_DEPTH,
				"limits.maxTriggerDepth");
		limits.maxPacketBytes = clamp(limits.maxPacketBytes, 1024, HARD_MAX_TECHNICAL_PACKET_BYTES,
				"limits.maxPacketBytes");
		if (voice == null) {
			voice = new Voice();
		}
		voice.channelMultiplier = clamp(voice.channelMultiplier, 0.25, 1.0, "voice.channelMultiplier");
		voice.cooldownMultiplier = clamp(voice.cooldownMultiplier, 0.25, 1.0, "voice.cooldownMultiplier");
		voice.latencyCompensationRatio = clamp(voice.latencyCompensationRatio, 0.0, 2.0,
				"voice.latencyCompensationRatio");
		voice.minVoiceChannelTicks = clamp(voice.minVoiceChannelTicks, 1, 100, "voice.minVoiceChannelTicks");
		if (voice.recognition == null) {
			voice.recognition = new Recognition();
		}
		if (voice.recognition.endpoint == null || voice.recognition.endpoint.isBlank()) {
			voice.recognition.endpoint = new Recognition().endpoint;
		}
		voice.recognition.endpoint = voice.recognition.endpoint.trim();
		voice.recognition.requestTimeoutMs = clamp(voice.recognition.requestTimeoutMs, 250, 15000,
				"voice.recognition.requestTimeoutMs");
		voice.recognition.maxConcurrentRequests = clamp(voice.recognition.maxConcurrentRequests, 1, 32,
				"voice.recognition.maxConcurrentRequests");
		voice.recognition.maxQueuedRequests = clamp(voice.recognition.maxQueuedRequests, 0, 64,
				"voice.recognition.maxQueuedRequests");
		voice.recognition.maxAudioMs = clamp(voice.recognition.maxAudioMs, 500, 5000,
				"voice.recognition.maxAudioMs");
		voice.recognition.healthIntervalMs = clamp(voice.recognition.healthIntervalMs, 1000, 30000,
				"voice.recognition.healthIntervalMs");
		if (spellcraftLlm == null) {
			spellcraftLlm = new SpellcraftLlm();
		}
		ServerConfig.SpellcraftLlm llmDefaults = new SpellcraftLlm();
		if (spellcraftLlm.endpoint == null || spellcraftLlm.endpoint.isBlank()
				|| !isHttpEndpoint(spellcraftLlm.endpoint.trim())) {
			if (spellcraftLlm.endpoint != null && !spellcraftLlm.endpoint.isBlank()) {
				VoiceSorcery.LOGGER.warn("Server config spellcraftLlm.endpoint is not an http/https URL; using default {}",
						llmDefaults.endpoint);
			}
			spellcraftLlm.endpoint = llmDefaults.endpoint;
		} else {
			spellcraftLlm.endpoint = spellcraftLlm.endpoint.trim();
		}
		if (spellcraftLlm.model == null) {
			spellcraftLlm.model = "";
		} else {
			spellcraftLlm.model = spellcraftLlm.model.trim();
			if (spellcraftLlm.model.length() > 128) {
				spellcraftLlm.model = spellcraftLlm.model.substring(0, 128);
			}
		}
		spellcraftLlm.requestTimeoutMs = clamp(spellcraftLlm.requestTimeoutMs, 2000, 120000,
				"spellcraftLlm.requestTimeoutMs");
		spellcraftLlm.maxConcurrentRequests = clamp(spellcraftLlm.maxConcurrentRequests, 1, 8,
				"spellcraftLlm.maxConcurrentRequests");
		spellcraftLlm.maxQueuedRequests = clamp(spellcraftLlm.maxQueuedRequests, 0, 16,
				"spellcraftLlm.maxQueuedRequests");
		spellcraftLlm.maxPromptChars = clamp(spellcraftLlm.maxPromptChars, 100, 2000,
				"spellcraftLlm.maxPromptChars");
		spellcraftLlm.maxCandidates = clamp(spellcraftLlm.maxCandidates, 1, 3,
				"spellcraftLlm.maxCandidates");
		spellcraftLlm.maxRevisionPasses = clamp(spellcraftLlm.maxRevisionPasses, 0, 2,
				"spellcraftLlm.maxRevisionPasses");
		spellcraftLlm.maxOutputTokens = clamp(spellcraftLlm.maxOutputTokens, 128, 4096,
				"spellcraftLlm.maxOutputTokens");
		spellcraftLlm.healthIntervalMs = clamp(spellcraftLlm.healthIntervalMs, 1000, 60000,
				"spellcraftLlm.healthIntervalMs");
		if (spells == null) {
			spells = new Spells();
		}
		ServerConfig.Spells spellDefaults = new Spells();
		spells.sizeRadii = validateIntArray(spells.sizeRadii, spellDefaults.sizeRadii,
				"spells.sizeRadii", 0, 8);
		spells.blinkDistances = validateIntArray(spells.blinkDistances, spellDefaults.blinkDistances,
				"spells.blinkDistances", 1, 32);
		spells.beamRanges = validateIntArray(spells.beamRanges, spellDefaults.beamRanges,
				"spells.beamRanges", 1, 32);
		spells.coneRanges = validateIntArray(spells.coneRanges, spellDefaults.coneRanges,
				"spells.coneRanges", 1, 32);
		spells.coneHalfAnglesDegrees = validateDoubleArray(spells.coneHalfAnglesDegrees,
				spellDefaults.coneHalfAnglesDegrees, "spells.coneHalfAnglesDegrees", 5.0, 80.0);
		spells.flickSpeed = clamp(spells.flickSpeed, 0.05, 5.0, "spells.flickSpeed");
		spells.flickLifetimeTicks = clamp(spells.flickLifetimeTicks, 1, 400, "spells.flickLifetimeTicks");
		spells.wardDurationTicks = clamp(spells.wardDurationTicks, 1, 1200, "spells.wardDurationTicks");
		spells.wardAbsorptionHp = clamp(spells.wardAbsorptionHp, 0, 100, "spells.wardAbsorptionHp");
		spells.emberDamage = clamp(spells.emberDamage, 0.0, 100.0, "spells.emberDamage");
		spells.emberFireTicks = clamp(spells.emberFireTicks, 0, 600, "spells.emberFireTicks");
		spells.emberMaxFireTicks = clamp(spells.emberMaxFireTicks, 20, 600, "spells.emberMaxFireTicks");
		spells.cinderBonusFireTicks = clamp(spells.cinderBonusFireTicks, 0, 600, "spells.cinderBonusFireTicks");
		spells.flareBonusRadius = clamp(spells.flareBonusRadius, 0, 8, "spells.flareBonusRadius");
		spells.galeHorizontal = clamp(spells.galeHorizontal, 0.0, 10.0, "spells.galeHorizontal");
		spells.galeUpward = clamp(spells.galeUpward, 0.0, 10.0, "spells.galeUpward");
		spells.gustMultiplier = clamp(spells.gustMultiplier, 0.0, 10.0, "spells.gustMultiplier");
		spells.updraftBonusLift = clamp(spells.updraftBonusLift, 0.0, 10.0, "spells.updraftBonusLift");
		spells.rimeDamage = clamp(spells.rimeDamage, 0.0, 100.0, "spells.rimeDamage");
		spells.rimeSlowTicks = clamp(spells.rimeSlowTicks, 0, 1200, "spells.rimeSlowTicks");
		spells.rimeSlowAmplifier = clamp(spells.rimeSlowAmplifier, 0, 10, "spells.rimeSlowAmplifier");
		spells.rimeFreezeTicks = clamp(spells.rimeFreezeTicks, 0, 1200, "spells.rimeFreezeTicks");
		spells.deepChillBonusSlowTicks = clamp(spells.deepChillBonusSlowTicks, 0, 1200,
				"spells.deepChillBonusSlowTicks");
		spells.deepChillBonusFreezeTicks = clamp(spells.deepChillBonusFreezeTicks, 0, 1200,
				"spells.deepChillBonusFreezeTicks");
		spells.frostbiteBonusDamage = clamp(spells.frostbiteBonusDamage, 0.0, 100.0, "spells.frostbiteBonusDamage");
		spells.shockDamage = clamp(spells.shockDamage, 0.0, 100.0, "spells.shockDamage");
		spells.overloadDamageMultiplier = clamp(spells.overloadDamageMultiplier, 0.0, 10.0,
				"spells.overloadDamageMultiplier");
		spells.shockChainRange = clamp(spells.shockChainRange, 0.0, 64.0, "spells.shockChainRange");
		spells.shockChainMaxJumps = clamp(spells.shockChainMaxJumps, 0, HARD_MAX_SHOCK_CHAIN_JUMPS,
				"spells.shockChainMaxJumps");
		spells.shockChainFalloff = clamp(spells.shockChainFalloff, 0.1, 1.0, "spells.shockChainFalloff");
		spells.rendDamage = clamp(spells.rendDamage, 0.0, 100.0, "spells.rendDamage");
		spells.rendBleedDamagePerStack = clamp(spells.rendBleedDamagePerStack, 0.0, 100.0,
				"spells.rendBleedDamagePerStack");
		spells.rendBleedIntervalTicks = clamp(spells.rendBleedIntervalTicks, 10, 100,
				"spells.rendBleedIntervalTicks");
		spells.rendBleedDurationTicks = clamp(spells.rendBleedDurationTicks, 20, 600,
				"spells.rendBleedDurationTicks");
		spells.rendBleedMaxDurationTicks = clamp(spells.rendBleedMaxDurationTicks, 20, 1200,
				"spells.rendBleedMaxDurationTicks");
		if (spells.rendBleedMaxDurationTicks < spells.rendBleedDurationTicks) {
			VoiceSorcery.LOGGER.warn("Server config spells.rendBleedMaxDurationTicks={} is below rendBleedDurationTicks={}; raising",
					spells.rendBleedMaxDurationTicks, spells.rendBleedDurationTicks);
			spells.rendBleedMaxDurationTicks = spells.rendBleedDurationTicks;
		}
		spells.deepCutBleedMultiplier = clamp(spells.deepCutBleedMultiplier, 1.0, 3.0,
				"spells.deepCutBleedMultiplier");
		spells.deepCutBonusDurationTicks = clamp(spells.deepCutBonusDurationTicks, 0, 600,
				"spells.deepCutBonusDurationTicks");
		spells.sunderArmorReduction = clamp(spells.sunderArmorReduction, 0.0, 0.8,
				"spells.sunderArmorReduction");
		spells.sunderDurationTicks = clamp(spells.sunderDurationTicks, 20, 1200,
				"spells.sunderDurationTicks");
		spells.splitChildPotency = clamp(spells.splitChildPotency, 0.0, 1.0, "spells.splitChildPotency");
		spells.splitChildLifetimeTicks = clamp(spells.splitChildLifetimeTicks, 1, 200,
				"spells.splitChildLifetimeTicks");
		spells.beamHitRadius = clamp(spells.beamHitRadius, 0.0, 2.0, "spells.beamHitRadius");
		spells.flareConeHalfAngleBonusDegrees = clamp(spells.flareConeHalfAngleBonusDegrees, 0.0, 45.0,
				"spells.flareConeHalfAngleBonusDegrees");
		spells.quakeDamage = clamp(spells.quakeDamage, 0.0, 100.0, "spells.quakeDamage");
		spells.quakeBaseRadius = clamp(spells.quakeBaseRadius, 0.0, 8.0, "spells.quakeBaseRadius");
		spells.quakeKnockbackHorizontal = clamp(spells.quakeKnockbackHorizontal, 0.0, 10.0,
				"spells.quakeKnockbackHorizontal");
		spells.quakeKnockbackUpward = clamp(spells.quakeKnockbackUpward, 0.0, 10.0,
				"spells.quakeKnockbackUpward");
		spells.quakeStaggerTicks = clamp(spells.quakeStaggerTicks, 0, 100, "spells.quakeStaggerTicks");
		spells.quakeStaggerAmplifier = clamp(spells.quakeStaggerAmplifier, 0, 4,
				"spells.quakeStaggerAmplifier");
		spells.quakeAftershockDelayTicks = clamp(spells.quakeAftershockDelayTicks, 1, 100,
				"spells.quakeAftershockDelayTicks");
		spells.quakeAftershockPotency = clamp(spells.quakeAftershockPotency, 0.0, 2.0,
				"spells.quakeAftershockPotency");
		spells.quakeAftershockPullStrength = clamp(spells.quakeAftershockPullStrength, 0.0, 3.0,
				"spells.quakeAftershockPullStrength");
		spells.quakeAftershockPullTicks = clamp(spells.quakeAftershockPullTicks, 1, 20,
				"spells.quakeAftershockPullTicks");
		spells.quakeConcussionBonusStaggerTicks = clamp(spells.quakeConcussionBonusStaggerTicks, 0, 60,
				"spells.quakeConcussionBonusStaggerTicks");
		spells.quakeConcussionWeaknessTicks = clamp(spells.quakeConcussionWeaknessTicks, 0, 200,
				"spells.quakeConcussionWeaknessTicks");
		spells.maxAreaRadius = clamp(spells.maxAreaRadius, 1.0, HARD_MAX_AREA_RADIUS_CAP,
				"spells.maxAreaRadius");
		spells.chainRange = clamp(spells.chainRange, 0.0, 64.0, "spells.chainRange");
		spells.chainMaxJumps = clamp(spells.chainMaxJumps, 0, HARD_MAX_CHAIN_JUMPS, "spells.chainMaxJumps");
		spells.chainFalloff = clamp(spells.chainFalloff, 0.1, 1.0, "spells.chainFalloff");
		spells.pierceFalloff = clamp(spells.pierceFalloff, 0.1, 1.0, "spells.pierceFalloff");
		spells.detonateBonusRadius = clamp(spells.detonateBonusRadius, 0.0, 4.0,
				"spells.detonateBonusRadius");
		spells.damageDelayInternalCooldownTicks = clamp(spells.damageDelayInternalCooldownTicks, 0, 100,
				"spells.damageDelayInternalCooldownTicks");
		spells.damageDelayCapTicks = clamp(spells.damageDelayCapTicks, 0, 200, "spells.damageDelayCapTicks");
		spells.damageDelayBaseTicks = clamp(spells.damageDelayBaseTicks, 0, 200, "spells.damageDelayBaseTicks");
		spells.damageDelayPerDamage = clamp(spells.damageDelayPerDamage, 0.0, 100.0, "spells.damageDelayPerDamage");
		spells.aetherRegenPerSecond = clamp(spells.aetherRegenPerSecond, 0.0, 1000.0, "spells.aetherRegenPerSecond");
		spells.aetherRegenDelayTicks = clamp(spells.aetherRegenDelayTicks, 0, 1200, "spells.aetherRegenDelayTicks");
		spells.programMaxDurationTicks = clamp(spells.programMaxDurationTicks, 1, HARD_MAX_PROGRAM_DURATION_TICKS,
				"spells.programMaxDurationTicks");
		spells.programMaxDelayTicks = clamp(spells.programMaxDelayTicks, 1, HARD_MAX_PROGRAM_DELAY_TICKS,
				"spells.programMaxDelayTicks");
		spells.programMaxChargeTicks = clamp(spells.programMaxChargeTicks, 1, HARD_MAX_PROGRAM_CHARGE_TICKS,
				"spells.programMaxChargeTicks");
		spells.programMaxIntervalTicks = clamp(spells.programMaxIntervalTicks, 1, HARD_MAX_PROGRAM_INTERVAL_TICKS,
				"spells.programMaxIntervalTicks");
		spells.programMaxRepeatCount = clamp(spells.programMaxRepeatCount, 1, HARD_MAX_PROGRAM_REPEAT_COUNT,
				"spells.programMaxRepeatCount");
		spells.programMaxTollHp = clamp(spells.programMaxTollHp, 0.0, HARD_MAX_PROGRAM_TOLL_HP,
				"spells.programMaxTollHp");
		spells.programMinHealthAfterToll = clamp(spells.programMinHealthAfterToll, 1.0,
				HARD_MAX_PROGRAM_MIN_HEALTH, "spells.programMinHealthAfterToll");
		spells.auraDefaultDurationTicks = clamp(spells.auraDefaultDurationTicks, 1,
				HARD_MAX_PROGRAM_DURATION_TICKS, "spells.auraDefaultDurationTicks");
		spells.auraDefaultIntervalTicks = clamp(spells.auraDefaultIntervalTicks, 1,
				HARD_MAX_PROGRAM_INTERVAL_TICKS, "spells.auraDefaultIntervalTicks");
		spells.auraBaseRadius = clamp(spells.auraBaseRadius, 0.5, 16.0, "spells.auraBaseRadius");
		spells.zoneDefaultDurationTicks = clamp(spells.zoneDefaultDurationTicks, 1,
				HARD_MAX_PROGRAM_DURATION_TICKS, "spells.zoneDefaultDurationTicks");
		spells.zoneDefaultIntervalTicks = clamp(spells.zoneDefaultIntervalTicks, 1,
				HARD_MAX_PROGRAM_INTERVAL_TICKS, "spells.zoneDefaultIntervalTicks");
		spells.zonePlacementRange = clamp(spells.zonePlacementRange, 1.0, 64.0, "spells.zonePlacementRange");
		spells.zoneBaseRadius = clamp(spells.zoneBaseRadius, 0.5, 16.0, "spells.zoneBaseRadius");
		spells.sigilDefaultDurationTicks = clamp(spells.sigilDefaultDurationTicks, 1,
				HARD_MAX_PROGRAM_DURATION_TICKS, "spells.sigilDefaultDurationTicks");
		spells.sigilArmDelayTicks = clamp(spells.sigilArmDelayTicks, 0, HARD_MAX_PROGRAM_DELAY_TICKS,
				"spells.sigilArmDelayTicks");
		spells.sigilPlacementRange = clamp(spells.sigilPlacementRange, 1.0, 64.0, "spells.sigilPlacementRange");
		spells.sigilBaseRadius = clamp(spells.sigilBaseRadius, 0.5, 16.0, "spells.sigilBaseRadius");
		spells.skyfallBaseCount = clamp(spells.skyfallBaseCount, 1, 64, "spells.skyfallBaseCount");
		spells.skyfallSizeCountBonus = clamp(spells.skyfallSizeCountBonus, 0, 16,
				"spells.skyfallSizeCountBonus");
		spells.skyfallSpacing = clamp(spells.skyfallSpacing, 1.0, 40.0, "spells.skyfallSpacing");
		spells.skyfallHeight = clamp(spells.skyfallHeight, 1.0, 64.0, "spells.skyfallHeight");
		spells.skyfallBaseRadius = clamp(spells.skyfallBaseRadius, 0.5, 16.0, "spells.skyfallBaseRadius");
		spells.vortexDefaultRadius = clamp(spells.vortexDefaultRadius, 0.5, 16.0, "spells.vortexDefaultRadius");
		spells.vortexPullStrength = clamp(spells.vortexPullStrength, 0.0, 3.0, "spells.vortexPullStrength");
		spells.vortexCollapseRadiusBonus = clamp(spells.vortexCollapseRadiusBonus, 0.0, 8.0,
				"spells.vortexCollapseRadiusBonus");
		spells.vortexCollapseStrengthBonus = clamp(spells.vortexCollapseStrengthBonus, 0.0, 3.0,
				"spells.vortexCollapseStrengthBonus");
		spells.vortexCrushMinDistance = clamp(spells.vortexCrushMinDistance, 0.0, 8.0,
				"spells.vortexCrushMinDistance");
		spells.vortexCrushDamage = clamp(spells.vortexCrushDamage, 0.0, 100.0, "spells.vortexCrushDamage");
		spells.vortexCrushStaggerTicks = clamp(spells.vortexCrushStaggerTicks, 0, 100,
				"spells.vortexCrushStaggerTicks");
		spells.shoutRadiusMultiplier = clamp(spells.shoutRadiusMultiplier, 0.5, 2.0,
				"spells.shoutRadiusMultiplier");
		spells.shoutRangeMultiplier = clamp(spells.shoutRangeMultiplier, 0.5, 2.0,
				"spells.shoutRangeMultiplier");
		spells.shoutConeAngleMultiplier = clamp(spells.shoutConeAngleMultiplier, 0.5, 2.0,
				"spells.shoutConeAngleMultiplier");
		spells.shoutKnockbackMultiplier = clamp(spells.shoutKnockbackMultiplier, 0.5, 2.0,
				"spells.shoutKnockbackMultiplier");
		spells.shoutAetherMultiplier = clamp(spells.shoutAetherMultiplier, 1.0, 3.0,
				"spells.shoutAetherMultiplier");
		spells.shoutCooldownMultiplier = clamp(spells.shoutCooldownMultiplier, 1.0, 3.0,
				"spells.shoutCooldownMultiplier");
		spells.shoutChannelMultiplier = clamp(spells.shoutChannelMultiplier, 0.5, 2.0,
				"spells.shoutChannelMultiplier");
		if (balance == null) {
			balance = BalanceData.defaults();
		}
		if (balance.wandCaps == null) {
			balance.wandCaps = new LinkedHashMap<>();
		}
		if (balance.wandPower == null) {
			balance.wandPower = new LinkedHashMap<>();
		}
		BalanceDefaults balanceDefaults = BalanceDefaults.defaults();
		for (WandTier tier : WandTier.values()) {
			WandPowerData powerData = balance.wandPower.get(tier.id());
			if (powerData == null) {
				WandTier.Power power = balanceDefaults.power(tier);
				powerData = new WandPowerData();
				powerData.damageMultiplier = power.damage();
				powerData.controlMultiplier = power.control();
				balance.wandPower.put(tier.id(), powerData);
			} else {
				powerData.damageMultiplier = clamp(powerData.damageMultiplier, 0.1, 10.0,
						"balance.wandPower." + tier.id() + ".damageMultiplier");
				powerData.controlMultiplier = clamp(powerData.controlMultiplier, 0.1, 10.0,
						"balance.wandPower." + tier.id() + ".controlMultiplier");
			}
		}
		balance.focusDamageBonusPerPoint = clamp(balance.focusDamageBonusPerPoint, 0.0, 2.0,
				"balance.focusDamageBonusPerPoint");
		balance.focusControlBonusPerPoint = clamp(balance.focusControlBonusPerPoint, 0.0, 2.0,
				"balance.focusControlBonusPerPoint");
		balance.apprenticeBaseComplexity = clamp(balance.apprenticeBaseComplexity, 0, 64,
				"balance.apprenticeBaseComplexity");
		balance.adeptBaseComplexity = clamp(balance.adeptBaseComplexity, 0, 128,
				"balance.adeptBaseComplexity");
		balance.mastersBaseComplexity = clamp(balance.mastersBaseComplexity, 0, 256,
				"balance.mastersBaseComplexity");
		balance.apprenticeBasePower = clamp(balance.apprenticeBasePower, 0, 64,
				"balance.apprenticeBasePower");
		balance.adeptBasePower = clamp(balance.adeptBasePower, 0, 128, "balance.adeptBasePower");
		balance.mastersBasePower = clamp(balance.mastersBasePower, 0, 256, "balance.mastersBasePower");
		balance.researchComplexityBonusMax = clamp(balance.researchComplexityBonusMax, 0, 32,
				"balance.researchComplexityBonusMax");
		balance.completedPagePowerBonusMax = clamp(balance.completedPagePowerBonusMax, 0, 16,
				"balance.completedPagePowerBonusMax");
		balance.completedPagePowerBonus = clamp(balance.completedPagePowerBonus, 0, 16,
				"balance.completedPagePowerBonus");
		balance.chargePowerTicksPerAllowance = clamp(balance.chargePowerTicksPerAllowance, 1, 100,
				"balance.chargePowerTicksPerAllowance");
		balance.tollPowerAllowancePerHp = clamp(balance.tollPowerAllowancePerHp, 0, 20,
				"balance.tollPowerAllowancePerHp");
	}

	private static int[] validateIntArray(int[] values, int[] fallback, String name, int min, int max) {
		if (values == null || values.length != fallback.length) {
			VoiceSorcery.LOGGER.warn("Server config {} is missing or has the wrong length; resetting to defaults", name);
			values = fallback.clone();
		}
		for (int i = 0; i < values.length; i++) {
			values[i] = clamp(values[i], min, max, name);
		}
		return values;
	}

	private static double[] validateDoubleArray(double[] values, double[] fallback, String name, double min, double max) {
		if (values == null || values.length != fallback.length) {
			VoiceSorcery.LOGGER.warn("Server config {} is missing or has the wrong length; resetting to defaults", name);
			values = fallback.clone();
		}
		for (int i = 0; i < values.length; i++) {
			values[i] = clamp(values[i], min, max, name);
		}
		return values;
	}

	private static boolean isHttpEndpoint(String raw) {
		try {
			URI uri = URI.create(raw);
			String scheme = uri.getScheme();
			String host = uri.getHost();
			return scheme != null && host != null && !host.isBlank()
					&& ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
		} catch (IllegalArgumentException exception) {
			return false;
		}
	}

	private static double clampUnit(double value, String name) {
		return clamp(value, 0.0, 1.0, name);
	}

	private static double clamp(double value, double min, double max, String name) {
		if (Double.isNaN(value) || value < min || value > max) {
			VoiceSorcery.LOGGER.warn("Server config {}={} out of range [{}, {}]; clamping", name, value, min, max);
			return Double.isNaN(value) ? min : Math.max(min, Math.min(max, value));
		}
		return value;
	}

	private static int clamp(int value, int min, int max, String name) {
		if (value < min || value > max) {
			VoiceSorcery.LOGGER.warn("Server config {}={} out of range [{}, {}]; clamping", name, value, min, max);
			return Math.max(min, Math.min(max, value));
		}
		return value;
	}

	/** Deep-enough copy for tests that need to toggle a single policy flag. */
	public ServerConfig copy() {
		ServerConfig copy = GSON.fromJson(GSON.toJsonTree(this), ServerConfig.class);
		Objects.requireNonNull(copy);
		return copy;
	}
}
