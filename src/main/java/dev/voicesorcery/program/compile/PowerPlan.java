package dev.voicesorcery.program.compile;

import java.util.Objects;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import org.jetbrains.annotations.Nullable;

/**
 * Compiled focus/power plan. Legacy schema-1 blueprints keep exact v0.1.4
 * focus and tier scaling; schema-2 programs use tier base damage/control with
 * focus 0 until v0.2.0 proficiency.
 */
public record PowerPlan(
		int focusPoints,
		boolean cantrip,
		boolean schema2,
		@Nullable Blueprint legacyBlueprint
) {
	public PowerPlan {
		focusPoints = Math.max(0, focusPoints);
		if (!schema2 && legacyBlueprint != null) {
			legacyBlueprint = legacyBlueprint.canonical();
		}
	}

	public SpellPower resolve(WandTier tier, BalanceDefaults balance) {
		Objects.requireNonNull(tier, "tier");
		Objects.requireNonNull(balance, "balance");
		if (cantrip) {
			return new SpellPower(tier, 1.0, 1.0, 0);
		}
		int focus = schema2 ? 0 : focusPoints;
		WandTier.Power tierPower = balance.power(tier);
		double damage = tierPower.damage() * (1.0 + focus * balance.focusDamageBonusPerPoint());
		double control = tierPower.control() * (1.0 + focus * balance.focusControlBonusPerPoint());
		return new SpellPower(tier, damage, control, focus);
	}
}
