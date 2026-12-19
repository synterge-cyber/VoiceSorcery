package dev.voicesorcery.network;

import java.util.ArrayList;
import java.util.List;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server-computed Forge tab preview: canonical validation, name check, stats and affordability. */
public record ForgePreviewS2C(
		int requestId,
		boolean previewAvailable,
		List<PreviewError> errors,
		String nameError,
		String signature,
		boolean knownSignature,
		int weight,
		int castAetherCost,
		int channelTicks,
		int cooldownTicks,
		String effectSummary,
		int paperCost,
		int inscriptionAetherCost,
		int paperHave,
		int aetherHave,
		boolean affordable,
		boolean canInscribe,
		int voiceChannelTicks,
		int voiceCooldownTicks,
		String powerTier,
		double damageMultiplier,
		double controlMultiplier,
		int focusPoints,
		int maxTargets,
		double areaBlocks,
		double expectedTotalDamage,
		int chargeTicks,
		int durationTicks,
		int complexityUsed,
		int complexityLimit,
		int powerUsed,
		int powerLimit,
		boolean budgetWithin,
		boolean shoutAvailable,
		String shoutReason,
		int shoutAetherCost,
		int shoutCooldownTicks,
		int shoutChannelTicks,
		double shoutAreaBlocks,
		double shoutExpectedDamage
) implements CustomPacketPayload {
	public record PreviewError(String code, String detail) {
		public PreviewError {
			code = code == null ? "invalid_blueprint" : code;
			detail = detail == null ? "" : detail;
		}
	}

	public static final Type<ForgePreviewS2C> TYPE = new Type<>(VoiceSorcery.id("forge_preview"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ForgePreviewS2C> STREAM_CODEC = CustomPacketPayload.codec(
			ForgePreviewS2C::write,
			ForgePreviewS2C::read
	);

	public ForgePreviewS2C {
		errors = errors == null ? List.of() : List.copyOf(errors);
		nameError = nameError == null ? "" : nameError;
		signature = signature == null ? "" : signature;
		effectSummary = effectSummary == null ? "" : effectSummary;
		voiceChannelTicks = Math.max(0, voiceChannelTicks);
		voiceCooldownTicks = Math.max(0, voiceCooldownTicks);
		powerTier = powerTier == null ? "" : powerTier;
		damageMultiplier = Double.isFinite(damageMultiplier) && damageMultiplier >= 0.0 ? damageMultiplier : 0.0;
		controlMultiplier = Double.isFinite(controlMultiplier) && controlMultiplier >= 0.0 ? controlMultiplier : 0.0;
		focusPoints = Math.max(0, focusPoints);
		maxTargets = Math.max(0, maxTargets);
		areaBlocks = Double.isFinite(areaBlocks) && areaBlocks >= 0.0 ? areaBlocks : 0.0;
		expectedTotalDamage = Double.isFinite(expectedTotalDamage) && expectedTotalDamage >= 0.0
				? expectedTotalDamage
				: 0.0;
		chargeTicks = Math.max(0, chargeTicks);
		durationTicks = Math.max(0, durationTicks);
		complexityUsed = Math.max(0, complexityUsed);
		complexityLimit = Math.max(0, complexityLimit);
		powerUsed = Math.max(0, powerUsed);
		powerLimit = Math.max(0, powerLimit);
		shoutReason = shoutReason == null ? "" : shoutReason;
		shoutAetherCost = Math.max(0, shoutAetherCost);
		shoutCooldownTicks = Math.max(0, shoutCooldownTicks);
		shoutChannelTicks = Math.max(0, shoutChannelTicks);
		shoutAreaBlocks = Double.isFinite(shoutAreaBlocks) && shoutAreaBlocks >= 0.0 ? shoutAreaBlocks : 0.0;
		shoutExpectedDamage = Double.isFinite(shoutExpectedDamage) && shoutExpectedDamage >= 0.0
				? shoutExpectedDamage : 0.0;
	}

	public ForgePreviewS2C(
			int requestId, boolean previewAvailable, List<PreviewError> errors, String nameError,
			String signature, boolean knownSignature, int weight, int castAetherCost, int channelTicks,
			int cooldownTicks, String effectSummary, int paperCost, int inscriptionAetherCost,
			int paperHave, int aetherHave, boolean affordable, boolean canInscribe, int voiceChannelTicks,
			int voiceCooldownTicks, String powerTier, double damageMultiplier, double controlMultiplier,
			int focusPoints, int maxTargets, double areaBlocks, double expectedTotalDamage
	) {
		this(requestId, previewAvailable, errors, nameError, signature, knownSignature, weight,
				castAetherCost, channelTicks, cooldownTicks, effectSummary, paperCost,
				inscriptionAetherCost, paperHave, aetherHave, affordable, canInscribe,
				voiceChannelTicks, voiceCooldownTicks, powerTier, damageMultiplier, controlMultiplier,
				focusPoints, maxTargets, areaBlocks, expectedTotalDamage,
				0, 0, 0, 0, 0, 0, false, false, "", 0, 0, 0, 0.0, 0.0);
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeVarInt(requestId);
		buffer.writeBoolean(previewAvailable);
		buffer.writeVarInt(errors.size());
		for (PreviewError error : errors) {
			buffer.writeUtf(error.code(), 64);
			buffer.writeUtf(error.detail(), 256);
		}
		buffer.writeUtf(nameError, 64);
		buffer.writeUtf(signature, 128);
		buffer.writeBoolean(knownSignature);
		buffer.writeVarInt(weight);
		buffer.writeVarInt(castAetherCost);
		buffer.writeVarInt(channelTicks);
		buffer.writeVarInt(cooldownTicks);
		buffer.writeUtf(effectSummary, 512);
		buffer.writeVarInt(paperCost);
		buffer.writeVarInt(inscriptionAetherCost);
		buffer.writeVarInt(paperHave);
		buffer.writeVarInt(aetherHave);
		buffer.writeBoolean(affordable);
		buffer.writeBoolean(canInscribe);
		buffer.writeVarInt(voiceChannelTicks);
		buffer.writeVarInt(voiceCooldownTicks);
		buffer.writeUtf(powerTier, 64);
		buffer.writeDouble(damageMultiplier);
		buffer.writeDouble(controlMultiplier);
		buffer.writeVarInt(focusPoints);
		buffer.writeVarInt(maxTargets);
		buffer.writeDouble(areaBlocks);
		buffer.writeDouble(expectedTotalDamage);
		buffer.writeVarInt(chargeTicks);
		buffer.writeVarInt(durationTicks);
		buffer.writeVarInt(complexityUsed);
		buffer.writeVarInt(complexityLimit);
		buffer.writeVarInt(powerUsed);
		buffer.writeVarInt(powerLimit);
		buffer.writeBoolean(budgetWithin);
		buffer.writeBoolean(shoutAvailable);
		buffer.writeUtf(shoutReason, 64);
		buffer.writeVarInt(shoutAetherCost);
		buffer.writeVarInt(shoutCooldownTicks);
		buffer.writeVarInt(shoutChannelTicks);
		buffer.writeDouble(shoutAreaBlocks);
		buffer.writeDouble(shoutExpectedDamage);
	}

	private static ForgePreviewS2C read(RegistryFriendlyByteBuf buffer) {
		int requestId = buffer.readVarInt();
		boolean previewAvailable = buffer.readBoolean();
		int errorCount = buffer.readVarInt();
		List<PreviewError> errors = new ArrayList<>(Math.min(Math.max(errorCount, 0), 64));
		for (int i = 0; i < errorCount; i++) {
			errors.add(new PreviewError(buffer.readUtf(64), buffer.readUtf(256)));
		}
		String nameError = buffer.readUtf(64);
		String signature = buffer.readUtf(128);
		boolean knownSignature = buffer.readBoolean();
		int weight = buffer.readVarInt();
		int castAether = buffer.readVarInt();
		int channel = buffer.readVarInt();
		int cooldown = buffer.readVarInt();
		String summary = buffer.readUtf(512);
		int paperCost = buffer.readVarInt();
		int inscriptionAether = buffer.readVarInt();
		int paperHave = buffer.readVarInt();
		int aetherHave = buffer.readVarInt();
		boolean affordable = buffer.readBoolean();
		boolean canInscribe = buffer.readBoolean();
		int voiceChannel = buffer.readVarInt();
		int voiceCooldown = buffer.readVarInt();
		String powerTier = buffer.readUtf(64);
		double damageMultiplier = buffer.readDouble();
		double controlMultiplier = buffer.readDouble();
		int focusPoints = buffer.readVarInt();
		int maxTargets = buffer.readVarInt();
		double areaBlocks = buffer.readDouble();
		double expectedTotalDamage = buffer.readDouble();
		int chargeTicks = buffer.readVarInt();
		int durationTicks = buffer.readVarInt();
		int complexityUsed = buffer.readVarInt();
		int complexityLimit = buffer.readVarInt();
		int powerUsed = buffer.readVarInt();
		int powerLimit = buffer.readVarInt();
		boolean budgetWithin = buffer.readBoolean();
		boolean shoutAvailable = buffer.readBoolean();
		String shoutReason = buffer.readUtf(64);
		int shoutAetherCost = buffer.readVarInt();
		int shoutCooldownTicks = buffer.readVarInt();
		int shoutChannelTicks = buffer.readVarInt();
		double shoutAreaBlocks = buffer.readDouble();
		double shoutExpectedDamage = buffer.readDouble();
		return new ForgePreviewS2C(
				requestId,
				previewAvailable,
				errors,
				nameError,
				signature,
				knownSignature,
				weight,
				castAether,
				channel,
				cooldown,
				summary,
				paperCost,
				inscriptionAether,
				paperHave,
				aetherHave,
				affordable,
				canInscribe,
				voiceChannel,
				voiceCooldown,
				powerTier,
				damageMultiplier,
				controlMultiplier,
				focusPoints,
				maxTargets,
				areaBlocks,
				expectedTotalDamage,
				chargeTicks,
				durationTicks,
				complexityUsed,
				complexityLimit,
				powerUsed,
				powerLimit,
				budgetWithin,
				shoutAvailable,
				shoutReason,
				shoutAetherCost,
				shoutCooldownTicks,
				shoutChannelTicks,
				shoutAreaBlocks,
				shoutExpectedDamage
		);
	}

	@Override
	public Type<ForgePreviewS2C> type() {
		return TYPE;
	}
}
