package dev.voicesorcery.network;

import java.util.ArrayList;
import java.util.List;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.program.SpellShareCode;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server-authoritative Advanced Forge preview with validation, budget, cost, and Shout comparison. */
public record AdvancedForgePreviewS2C(
		int requestId,
		boolean previewAvailable,
		List<PreviewError> errors,
		String nameError,
		String canonicalDocumentJson,
		String shareCode,
		String signature,
		int weight,
		int castAetherCost,
		int channelTicks,
		int cooldownTicks,
		int chargeTicks,
		int durationTicks,
		double healthToll,
		int maxTargets,
		double areaBlocks,
		double expectedTotalDamage,
		String effectSummary,
		String controlNote,
		int complexityUsed,
		int complexityLimit,
		int powerUsed,
		int powerLimit,
		int basePowerLimit,
		int chargeAllowance,
		int tollAllowance,
		boolean budgetWithin,
		boolean knownSignature,
		int paperCost,
		int inscriptionAetherCost,
		int paperHave,
		int aetherHave,
		boolean affordable,
		boolean canInscribe,
		boolean sessionValid,
		boolean ownershipOk,
		boolean tierOk,
		boolean complexityOk,
		boolean powerOk,
		String requiredTier,
		String powerTier,
		double damageMultiplier,
		double controlMultiplier,
		int focusPoints,
		boolean shoutAvailable,
		String shoutReason,
		int shoutAetherCost,
		int shoutCooldownTicks,
		int shoutChannelTicks,
		double shoutAreaBlocks,
		double shoutExpectedDamage,
		List<String> trials,
		int voiceChannelTicks,
		int voiceCooldownTicks,
		String authoredDocumentJson,
		String heldTier,
		List<String> missingWords
) implements CustomPacketPayload {
	public record PreviewError(String code, String detail, String translationKey) {
		public PreviewError {
			code = code == null ? "invalid_program" : code;
			detail = detail == null ? "" : detail;
			translationKey = translationKey == null ? "" : translationKey;
		}
	}

	public static final int MAX_JSON = SpellShareCode.MAX_DOCUMENT_CHARS;
	public static final int MAX_CODE = SpellShareCode.MAX_CODE_CHARS;
	public static final int MAX_ERRORS = 32;
	public static final int MAX_TRIALS = 8;
	public static final int MAX_MISSING_WORDS = 32;
	public static final Type<AdvancedForgePreviewS2C> TYPE = new Type<>(VoiceSorcery.id("advanced_forge_preview"));
	public static final StreamCodec<RegistryFriendlyByteBuf, AdvancedForgePreviewS2C> STREAM_CODEC =
			CustomPacketPayload.codec(AdvancedForgePreviewS2C::write, AdvancedForgePreviewS2C::read);

	public AdvancedForgePreviewS2C {
		errors = errors == null ? List.of() : List.copyOf(errors);
		nameError = nameError == null ? "" : nameError;
		canonicalDocumentJson = canonicalDocumentJson == null ? "" : canonicalDocumentJson;
		shareCode = shareCode == null ? "" : shareCode;
		signature = signature == null ? "" : signature;
		weight = Math.max(0, weight);
		castAetherCost = Math.max(0, castAetherCost);
		channelTicks = Math.max(0, channelTicks);
		cooldownTicks = Math.max(0, cooldownTicks);
		chargeTicks = Math.max(0, chargeTicks);
		durationTicks = Math.max(0, durationTicks);
		healthToll = Double.isFinite(healthToll) && healthToll >= 0.0 ? healthToll : 0.0;
		maxTargets = Math.max(0, maxTargets);
		areaBlocks = Double.isFinite(areaBlocks) && areaBlocks >= 0.0 ? areaBlocks : 0.0;
		expectedTotalDamage = Double.isFinite(expectedTotalDamage) && expectedTotalDamage >= 0.0
				? expectedTotalDamage : 0.0;
		effectSummary = effectSummary == null ? "" : effectSummary;
		controlNote = controlNote == null ? "" : controlNote;
		complexityUsed = Math.max(0, complexityUsed);
		complexityLimit = Math.max(0, complexityLimit);
		powerUsed = Math.max(0, powerUsed);
		powerLimit = Math.max(0, powerLimit);
		basePowerLimit = Math.max(0, basePowerLimit);
		chargeAllowance = Math.max(0, chargeAllowance);
		tollAllowance = Math.max(0, tollAllowance);
		paperCost = Math.max(0, paperCost);
		inscriptionAetherCost = Math.max(0, inscriptionAetherCost);
		paperHave = Math.max(0, paperHave);
		aetherHave = Math.max(0, aetherHave);
		requiredTier = requiredTier == null ? "" : requiredTier;
		powerTier = powerTier == null ? "" : powerTier;
		damageMultiplier = Double.isFinite(damageMultiplier) && damageMultiplier >= 0.0 ? damageMultiplier : 0.0;
		controlMultiplier = Double.isFinite(controlMultiplier) && controlMultiplier >= 0.0 ? controlMultiplier : 0.0;
		focusPoints = Math.max(0, focusPoints);
		shoutReason = shoutReason == null ? "" : shoutReason;
		shoutAetherCost = Math.max(0, shoutAetherCost);
		shoutCooldownTicks = Math.max(0, shoutCooldownTicks);
		shoutChannelTicks = Math.max(0, shoutChannelTicks);
		shoutAreaBlocks = Double.isFinite(shoutAreaBlocks) && shoutAreaBlocks >= 0.0 ? shoutAreaBlocks : 0.0;
		shoutExpectedDamage = Double.isFinite(shoutExpectedDamage) && shoutExpectedDamage >= 0.0
				? shoutExpectedDamage : 0.0;
		trials = trials == null ? List.of() : List.copyOf(trials);
		voiceChannelTicks = Math.max(0, voiceChannelTicks);
		voiceCooldownTicks = Math.max(0, voiceCooldownTicks);
		authoredDocumentJson = authoredDocumentJson == null ? "" : authoredDocumentJson;
		heldTier = heldTier == null ? "" : heldTier.trim();
		if (heldTier.length() > 64) {
			heldTier = heldTier.substring(0, 64);
		}
		missingWords = normalizeMissingWords(missingWords);
	}

	/** Backwards-compatible constructor for fixtures predating heldTier/missingWords. */
	public AdvancedForgePreviewS2C(int requestId, boolean previewAvailable, List<PreviewError> errors,
			String nameError, String canonicalDocumentJson, String shareCode, String signature, int weight,
			int castAetherCost, int channelTicks, int cooldownTicks, int chargeTicks, int durationTicks,
			double healthToll, int maxTargets, double areaBlocks, double expectedTotalDamage,
			String effectSummary, String controlNote, int complexityUsed, int complexityLimit, int powerUsed,
			int powerLimit, int basePowerLimit, int chargeAllowance, int tollAllowance, boolean budgetWithin,
			boolean knownSignature, int paperCost, int inscriptionAetherCost, int paperHave, int aetherHave,
			boolean affordable, boolean canInscribe, boolean sessionValid, boolean ownershipOk, boolean tierOk,
			boolean complexityOk, boolean powerOk, String requiredTier, String powerTier,
			double damageMultiplier, double controlMultiplier, int focusPoints, boolean shoutAvailable,
			String shoutReason, int shoutAetherCost, int shoutCooldownTicks, int shoutChannelTicks,
			double shoutAreaBlocks, double shoutExpectedDamage, List<String> trials, int voiceChannelTicks,
			int voiceCooldownTicks, String authoredDocumentJson) {
		this(requestId, previewAvailable, errors, nameError, canonicalDocumentJson, shareCode, signature,
				weight, castAetherCost, channelTicks, cooldownTicks, chargeTicks, durationTicks, healthToll,
				maxTargets, areaBlocks, expectedTotalDamage, effectSummary, controlNote, complexityUsed,
				complexityLimit, powerUsed, powerLimit, basePowerLimit, chargeAllowance, tollAllowance,
				budgetWithin, knownSignature, paperCost, inscriptionAetherCost, paperHave, aetherHave,
				affordable, canInscribe, sessionValid, ownershipOk, tierOk, complexityOk, powerOk,
				requiredTier, powerTier, damageMultiplier, controlMultiplier, focusPoints, shoutAvailable,
				shoutReason, shoutAetherCost, shoutCooldownTicks, shoutChannelTicks, shoutAreaBlocks,
				shoutExpectedDamage, trials, voiceChannelTicks, voiceCooldownTicks, authoredDocumentJson,
				"", List.of());
	}

	public static AdvancedForgePreviewS2C invalid(int requestId, String code, String detail) {
		return new AdvancedForgePreviewS2C(requestId, false,
				List.of(new PreviewError(code == null ? "invalid_program" : code,
						detail == null ? "" : detail,
						"voicesorcery.program.error." + (code == null ? "invalid_program" : code))),
				"", "", "", "", 0, 0, 0, 0, 0, 0, 0.0, 0, 0.0, 0.0, "", "",
				0, 0, 0, 0, 0, 0, 0, false, false, 0, 0, 0, 0, false, false, false, false, false,
				false, false, "", "", 0.0, 0.0, 0, false, "", 0, 0, 0, 0.0, 0.0, List.of(), 0, 0, "",
				"", List.of());
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeVarInt(requestId);
		buffer.writeBoolean(previewAvailable);
		buffer.writeVarInt(errors.size());
		for (PreviewError error : errors) {
			buffer.writeUtf(error.code(), 64);
			buffer.writeUtf(error.detail(), 256);
			buffer.writeUtf(error.translationKey(), 128);
		}
		buffer.writeUtf(nameError, 64);
		buffer.writeUtf(canonicalDocumentJson, MAX_JSON);
		buffer.writeUtf(shareCode, MAX_CODE);
		buffer.writeUtf(signature, 128);
		buffer.writeVarInt(weight);
		buffer.writeVarInt(castAetherCost);
		buffer.writeVarInt(channelTicks);
		buffer.writeVarInt(cooldownTicks);
		buffer.writeVarInt(chargeTicks);
		buffer.writeVarInt(durationTicks);
		buffer.writeDouble(healthToll);
		buffer.writeVarInt(maxTargets);
		buffer.writeDouble(areaBlocks);
		buffer.writeDouble(expectedTotalDamage);
		buffer.writeUtf(effectSummary, 512);
		buffer.writeUtf(controlNote, 512);
		buffer.writeVarInt(complexityUsed);
		buffer.writeVarInt(complexityLimit);
		buffer.writeVarInt(powerUsed);
		buffer.writeVarInt(powerLimit);
		buffer.writeVarInt(basePowerLimit);
		buffer.writeVarInt(chargeAllowance);
		buffer.writeVarInt(tollAllowance);
		buffer.writeBoolean(budgetWithin);
		buffer.writeBoolean(knownSignature);
		buffer.writeVarInt(paperCost);
		buffer.writeVarInt(inscriptionAetherCost);
		buffer.writeVarInt(paperHave);
		buffer.writeVarInt(aetherHave);
		buffer.writeBoolean(affordable);
		buffer.writeBoolean(canInscribe);
		buffer.writeBoolean(sessionValid);
		buffer.writeBoolean(ownershipOk);
		buffer.writeBoolean(tierOk);
		buffer.writeBoolean(complexityOk);
		buffer.writeBoolean(powerOk);
		buffer.writeUtf(requiredTier, 64);
		buffer.writeUtf(powerTier, 64);
		buffer.writeDouble(damageMultiplier);
		buffer.writeDouble(controlMultiplier);
		buffer.writeVarInt(focusPoints);
		buffer.writeBoolean(shoutAvailable);
		buffer.writeUtf(shoutReason, 64);
		buffer.writeVarInt(shoutAetherCost);
		buffer.writeVarInt(shoutCooldownTicks);
		buffer.writeVarInt(shoutChannelTicks);
		buffer.writeDouble(shoutAreaBlocks);
		buffer.writeDouble(shoutExpectedDamage);
		buffer.writeVarInt(trials.size());
		for (String trial : trials) {
			buffer.writeUtf(trial, 128);
		}
		buffer.writeVarInt(voiceChannelTicks);
		buffer.writeVarInt(voiceCooldownTicks);
		buffer.writeUtf(authoredDocumentJson, MAX_JSON);
		buffer.writeUtf(heldTier, 64);
		buffer.writeVarInt(missingWords.size());
		for (String word : missingWords) {
			buffer.writeUtf(word, 128);
		}
	}

	private static AdvancedForgePreviewS2C read(RegistryFriendlyByteBuf buffer) {
		int requestId = buffer.readVarInt();
		boolean previewAvailable = buffer.readBoolean();
		int errorCount = buffer.readVarInt();
		List<PreviewError> errors = new ArrayList<>(Math.min(Math.max(errorCount, 0), MAX_ERRORS));
		for (int i = 0; i < errorCount; i++) {
			errors.add(new PreviewError(buffer.readUtf(64), buffer.readUtf(256), buffer.readUtf(128)));
		}
		String nameError = buffer.readUtf(64);
		String canonicalDocumentJson = buffer.readUtf(MAX_JSON);
		String shareCode = buffer.readUtf(MAX_CODE);
		String signature = buffer.readUtf(128);
		int weight = buffer.readVarInt();
		int castAetherCost = buffer.readVarInt();
		int channelTicks = buffer.readVarInt();
		int cooldownTicks = buffer.readVarInt();
		int chargeTicks = buffer.readVarInt();
		int durationTicks = buffer.readVarInt();
		double healthToll = buffer.readDouble();
		int maxTargets = buffer.readVarInt();
		double areaBlocks = buffer.readDouble();
		double expectedTotalDamage = buffer.readDouble();
		String effectSummary = buffer.readUtf(512);
		String controlNote = buffer.readUtf(512);
		int complexityUsed = buffer.readVarInt();
		int complexityLimit = buffer.readVarInt();
		int powerUsed = buffer.readVarInt();
		int powerLimit = buffer.readVarInt();
		int basePowerLimit = buffer.readVarInt();
		int chargeAllowance = buffer.readVarInt();
		int tollAllowance = buffer.readVarInt();
		boolean budgetWithin = buffer.readBoolean();
		boolean knownSignature = buffer.readBoolean();
		int paperCost = buffer.readVarInt();
		int inscriptionAetherCost = buffer.readVarInt();
		int paperHave = buffer.readVarInt();
		int aetherHave = buffer.readVarInt();
		boolean affordable = buffer.readBoolean();
		boolean canInscribe = buffer.readBoolean();
		boolean sessionValid = buffer.readBoolean();
		boolean ownershipOk = buffer.readBoolean();
		boolean tierOk = buffer.readBoolean();
		boolean complexityOk = buffer.readBoolean();
		boolean powerOk = buffer.readBoolean();
		String requiredTier = buffer.readUtf(64);
		String powerTier = buffer.readUtf(64);
		double damageMultiplier = buffer.readDouble();
		double controlMultiplier = buffer.readDouble();
		int focusPoints = buffer.readVarInt();
		boolean shoutAvailable = buffer.readBoolean();
		String shoutReason = buffer.readUtf(64);
		int shoutAetherCost = buffer.readVarInt();
		int shoutCooldownTicks = buffer.readVarInt();
		int shoutChannelTicks = buffer.readVarInt();
		double shoutAreaBlocks = buffer.readDouble();
		double shoutExpectedDamage = buffer.readDouble();
		int trialCount = buffer.readVarInt();
		List<String> trials = new ArrayList<>(Math.min(Math.max(trialCount, 0), MAX_TRIALS));
		for (int i = 0; i < trialCount; i++) {
			trials.add(buffer.readUtf(128));
		}
		int voiceChannelTicks = buffer.readVarInt();
		int voiceCooldownTicks = buffer.readVarInt();
		String authoredDocumentJson = buffer.readUtf(MAX_JSON);
		String heldTier = buffer.readUtf(64);
		int missingCount = buffer.readVarInt();
		if (missingCount < 0 || missingCount > MAX_MISSING_WORDS) {
			throw new IllegalArgumentException("Invalid missing word count: " + missingCount);
		}
		List<String> missingWords = new ArrayList<>(missingCount);
		for (int i = 0; i < missingCount; i++) {
			missingWords.add(buffer.readUtf(128));
		}
		return new AdvancedForgePreviewS2C(requestId, previewAvailable, errors, nameError,
				canonicalDocumentJson, shareCode, signature, weight, castAetherCost, channelTicks,
				cooldownTicks, chargeTicks, durationTicks, healthToll, maxTargets, areaBlocks,
				expectedTotalDamage, effectSummary, controlNote, complexityUsed, complexityLimit,
				powerUsed, powerLimit, basePowerLimit, chargeAllowance, tollAllowance, budgetWithin,
				knownSignature, paperCost, inscriptionAetherCost, paperHave, aetherHave, affordable,
				canInscribe, sessionValid, ownershipOk, tierOk, complexityOk, powerOk, requiredTier,
				powerTier, damageMultiplier, controlMultiplier, focusPoints, shoutAvailable, shoutReason,
				shoutAetherCost, shoutCooldownTicks, shoutChannelTicks, shoutAreaBlocks,
				shoutExpectedDamage, trials, voiceChannelTicks, voiceCooldownTicks, authoredDocumentJson,
				heldTier, missingWords);
	}

	private static List<String> normalizeMissingWords(List<String> values) {
		if (values == null || values.isEmpty()) {
			return List.of();
		}
		return values.stream()
				.filter(value -> value != null && !value.isBlank())
				.map(String::trim)
				.map(value -> value.length() > 128 ? value.substring(0, 128) : value)
				.distinct()
				.sorted()
				.limit(MAX_MISSING_WORDS)
				.toList();
	}

	@Override
	public Type<AdvancedForgePreviewS2C> type() {
		return TYPE;
	}
}
