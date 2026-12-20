package dev.voicesorcery.spellcraft;

import java.util.Set;

import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.progression.ProficiencyService;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Server-thread snapshot of the requesting player's authoring state. Workers
 * and the pure expander only see this immutable value, never a live
 * ServerPlayer or level reference.
 */
public record SpellArchitectPlayerSnapshot(
		WandTier heldTier,
		Set<Identifier> knownWords,
		Set<String> knownSignatures,
		ProficiencyProfile profile,
		ServerConfig config,
		boolean sessionValid,
		boolean progressBlocked,
		boolean firstAttunementComplete,
		int paperHave,
		int aetherHave,
		double casterMaxHealth,
		double availableHealth,
		Set<String> existingPageNames
) {
	public static final int MAX_NAME_CHARS = 32;

	public SpellArchitectPlayerSnapshot {
		heldTier = heldTier == null ? WandTier.APPRENTICE : heldTier;
		knownWords = knownWords == null ? Set.of() : Set.copyOf(knownWords);
		knownSignatures = knownSignatures == null ? Set.of() : Set.copyOf(knownSignatures);
		config = config == null ? new ServerConfig() : config.copy();
		if (profile == null) {
			profile = ProficiencyService.profile(heldTier, 0, 0, config);
		}
		paperHave = Math.max(0, paperHave);
		aetherHave = Math.max(0, aetherHave);
		casterMaxHealth = Double.isFinite(casterMaxHealth) && casterMaxHealth > 0.0 ? casterMaxHealth : 20.0;
		availableHealth = Double.isFinite(availableHealth) && availableHealth >= 0.0 ? availableHealth : 20.0;
		existingPageNames = existingPageNames == null ? Set.of() : Set.copyOf(existingPageNames);
	}

	public static String sanitizeName(@Nullable String raw) {
		if (raw == null) {
			return "";
		}
		String stripped = raw.replaceAll("(?i)\u00A7[0-9A-FK-OR]", "");
		return stripped.trim();
	}

	/** Mirrors the ordinary page name validation rules for deterministic preview snapshots. */
	public static @Nullable String validateName(String name, Set<String> existingNames) {
		if (name == null || name.isEmpty()) {
			return "invalid_name";
		}
		if (name.length() > MAX_NAME_CHARS) {
			return "invalid_name";
		}
		for (int i = 0; i < name.length(); i++) {
			char c = name.charAt(i);
			if (c < 0x20 || c == 0x7f) {
				return "invalid_name";
			}
		}
		if (existingNames != null) {
			for (String existing : existingNames) {
				if (existing != null && existing.equalsIgnoreCase(name)) {
					return "name_taken";
				}
			}
		}
		return null;
	}

	public @Nullable String nameError(String sanitizedName) {
		return validateName(sanitizedName, existingPageNames);
	}

	public String limitSummary() {
		var balance = config.toBalanceDefaults();
		return "heldTier=" + heldTier.id()
				+ ", complexityBudget=" + profile.complexityBudget()
				+ ", powerBudget=" + profile.powerBudget()
				+ ", weightCap=" + balance.caps(heldTier).weightCap()
				+ ", maxAether=" + balance.caps(heldTier).maxAether()
				+ ", paper=" + paperHave + ", aether=" + aetherHave;
	}
}
