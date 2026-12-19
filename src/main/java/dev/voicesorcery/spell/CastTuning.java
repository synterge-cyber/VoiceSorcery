package dev.voicesorcery.spell;

import java.util.Objects;

import dev.voicesorcery.balance.CostModel;

/**
 * Pure source-based cast tuning. Voice input already pays listening and match
 * latency before CastBegin, so an enabled bonus shortens channel and cooldown
 * without changing Weight or Aether cost.
 */
public final class CastTuning {
	private CastTuning() {
	}

	public static CostModel.Preview effective(
			CostModel.Preview base,
			CastSource source,
			boolean bonusEnabled,
			double channelMultiplier,
			double cooldownMultiplier
	) {
		return effective(base, source, bonusEnabled, channelMultiplier, cooldownMultiplier,
				0, false, 0.0, 1);
	}

	/**
	 * Full voice tuning. In addition to the fixed source multipliers, a voice
	 * cast can credit the server-measured recognition latency against its
	 * channel time. Keyboard casts and zero-latency callers are unchanged.
	 */
	public static CostModel.Preview effective(
			CostModel.Preview base,
			CastSource source,
			boolean bonusEnabled,
			double channelMultiplier,
			double cooldownMultiplier,
			int recognitionLatencyMs,
			boolean latencyCompensationEnabled,
			double latencyCompensationRatio,
			int minVoiceChannelTicks
	) {
		Objects.requireNonNull(base, "base");
		CastSource normalized = CastSource.fromNullable(source);
		if (!bonusEnabled || normalized != CastSource.VOICE) {
			return new CostModel.Preview(
					base.weight(),
					base.aetherCost(),
					base.channelTicks(),
					base.cooldownTicks(),
					base.effectSummary()
			);
		}
		int channelTicks = Math.max(1, (int) Math.round(base.channelTicks() * channelMultiplier));
		int cooldownTicks = Math.max(1, (int) Math.round(base.cooldownTicks() * cooldownMultiplier));
		if (latencyCompensationEnabled && recognitionLatencyMs > 0) {
			double ratio = Math.max(0.0, Math.min(2.0, latencyCompensationRatio));
			int latencyTicks = (int) Math.ceil(recognitionLatencyMs / 50.0);
			int creditTicks = (int) Math.round(latencyTicks * ratio);
			int floor = Math.max(1, minVoiceChannelTicks);
			channelTicks = Math.max(floor, channelTicks - creditTicks);
		}
		return new CostModel.Preview(
				base.weight(),
				base.aetherCost(),
				channelTicks,
				cooldownTicks,
				base.effectSummary()
		);
	}
}
