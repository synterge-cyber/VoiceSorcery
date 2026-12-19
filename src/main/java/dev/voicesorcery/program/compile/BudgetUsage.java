package dev.voicesorcery.program.compile;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Deterministic proficiency budget usage shared by validation, previews, and UI. */
public record BudgetUsage(
		int complexityUsed,
		int complexityLimit,
		int powerUsed,
		int powerLimit,
		int basePowerLimit,
		int chargeAllowance,
		int tollAllowance,
		boolean withinComplexity,
		boolean withinPower,
		Map<String, Integer> details
) {
	public BudgetUsage {
		complexityUsed = Math.max(0, complexityUsed);
		complexityLimit = Math.max(0, complexityLimit);
		powerUsed = Math.max(0, powerUsed);
		powerLimit = Math.max(0, powerLimit);
		basePowerLimit = Math.max(0, basePowerLimit);
		chargeAllowance = Math.max(0, chargeAllowance);
		tollAllowance = Math.max(0, tollAllowance);
		details = Collections.unmodifiableMap(new LinkedHashMap<>(details == null ? Map.of() : details));
	}

	public boolean withinBudget() {
		return withinComplexity && withinPower;
	}

	public Map<String, Integer> asPreviewMap() {
		Map<String, Integer> map = new LinkedHashMap<>(details);
		map.put("complexityUsed", complexityUsed);
		map.put("complexityLimit", complexityLimit);
		map.put("powerUsed", powerUsed);
		map.put("powerLimit", powerLimit);
		map.put("basePowerLimit", basePowerLimit);
		map.put("chargeAllowance", chargeAllowance);
		map.put("tollAllowance", tollAllowance);
		return Collections.unmodifiableMap(map);
	}
}
