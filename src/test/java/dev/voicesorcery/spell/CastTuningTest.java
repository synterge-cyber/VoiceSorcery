package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.CostModel;

class CastTuningTest {
	private static final CostModel.Preview BASE = new CostModel.Preview(3, 6, 16, 32, "summary");

	@Test
	void keyboardIsIdenticalToBase() {
		CostModel.Preview effective = CastTuning.effective(BASE, CastSource.KEYBOARD, true, 0.6, 0.75);
		assertEquals(BASE, effective);
	}

	@Test
	void nullSourceDefaultsToKeyboard() {
		assertEquals(BASE, CastTuning.effective(BASE, null, true, 0.6, 0.75));
	}

	@Test
	void voiceAppliesRoundedMultipliersWithoutChangingWeightOrAether() {
		CostModel.Preview effective = CastTuning.effective(BASE, CastSource.VOICE, true, 0.6, 0.75);
		assertEquals(3, effective.weight());
		assertEquals(6, effective.aetherCost());
		assertEquals(10, effective.channelTicks(), "16 * 0.6 = 9.6 rounds to 10");
		assertEquals(24, effective.cooldownTicks(), "32 * 0.75 = 24");
		assertEquals("summary", effective.effectSummary());
	}

	@Test
	void voiceRoundingUsesHalfUp() {
		CostModel.Preview base = new CostModel.Preview(2, 4, 17, 30, "odd");
		CostModel.Preview effective = CastTuning.effective(base, CastSource.VOICE, true, 0.6, 0.75);
		assertEquals(10, effective.channelTicks(), "17 * 0.6 = 10.2 rounds to 10");
		assertEquals(23, effective.cooldownTicks(), "30 * 0.75 = 22.5 rounds to 23");
	}

	@Test
	void voiceDurationsNeverDropBelowOneTick() {
		CostModel.Preview tiny = new CostModel.Preview(1, 2, 1, 1, "tiny");
		CostModel.Preview effective = CastTuning.effective(tiny, CastSource.VOICE, true, 0.25, 0.25);
		assertEquals(1, effective.channelTicks());
		assertEquals(1, effective.cooldownTicks());
	}

	@Test
	void bonusDisabledMakesVoicePayBase() {
		CostModel.Preview effective = CastTuning.effective(BASE, CastSource.VOICE, false, 0.6, 0.75);
		assertEquals(BASE, effective);
	}

	@Test
	void voiceLatencyShortensOnlyTheChannelDownToTheFloor() {
		CostModel.Preview quick = CastTuning.effective(BASE, CastSource.VOICE, true, 0.6, 0.75,
				300, true, 1.0, 2);
		assertEquals(10 - 6, quick.channelTicks(), "300 ms = 6 ticks removed from 10");
		assertEquals(24, quick.cooldownTicks());
		assertEquals(3, quick.weight());
		assertEquals(6, quick.aetherCost());

		CostModel.Preview slow = CastTuning.effective(BASE, CastSource.VOICE, true, 0.6, 0.75,
				1200, true, 1.0, 2);
		assertEquals(2, slow.channelTicks(), "channel never drops below the configured floor");

		CostModel.Preview half = CastTuning.effective(BASE, CastSource.VOICE, true, 0.6, 0.75,
				300, true, 0.5, 2);
		assertEquals(10 - 3, half.channelTicks());
	}

	@Test
	void latencyCompensationIsVoiceOnlyAndCanBeDisabled() {
		assertEquals(BASE, CastTuning.effective(BASE, CastSource.KEYBOARD, true, 0.6, 0.75,
				1200, true, 1.0, 2));
		CostModel.Preview disabled = CastTuning.effective(BASE, CastSource.VOICE, true, 0.6, 0.75,
				1200, false, 1.0, 2);
		assertEquals(10, disabled.channelTicks());
		CostModel.Preview noBonus = CastTuning.effective(BASE, CastSource.VOICE, false, 0.6, 0.75,
				1200, true, 1.0, 2);
		assertEquals(BASE, noBonus);
	}
}
