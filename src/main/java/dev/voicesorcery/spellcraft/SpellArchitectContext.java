package dev.voicesorcery.spellcraft;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.recipe.SpellRecipe;
import dev.voicesorcery.recipe.SpellRecipeCatalog;

import net.minecraft.resources.Identifier;

/**
 * Pure, bounded snapshot of authoritative server state used to build a spell
 * architect prompt. Contains no live player/level references, no endpoint or
 * credential data, and no chat history.
 */
public record SpellArchitectContext(
		String userRequest,
		List<Identifier> knownWords,
		WandTier heldTier,
		ProficiencyProfile profile,
		ServerConfig config
) {
	public SpellArchitectContext {
		config = config == null ? new ServerConfig() : config.copy();
		ServerConfig.SpellcraftLlm llm = config.spellcraftLlm;
		int maxPrompt = llm == null ? 800 : Math.max(100, Math.min(2000, llm.maxPromptChars));
		String request = userRequest == null ? "" : userRequest;
		userRequest = request.length() > maxPrompt ? request.substring(0, maxPrompt) : request;
		LinkedHashSet<Identifier> words = new LinkedHashSet<>();
		if (knownWords != null) {
			for (Identifier id : knownWords) {
				if (id != null) {
					words.add(id);
				}
			}
		}
		knownWords = List.copyOf(words);
		heldTier = heldTier == null ? WandTier.APPRENTICE : heldTier;
		if (profile == null) {
			profile = dev.voicesorcery.progression.ProficiencyService.profile(heldTier, 0, 0, config);
		}
	}

	public static SpellArchitectContext create(String userRequest, Set<Identifier> knownWords, WandTier heldTier,
			ProficiencyProfile profile, ServerConfig config) {
		return new SpellArchitectContext(userRequest, knownWords == null ? List.of() : new ArrayList<>(knownWords),
				heldTier, profile, config);
	}

	public Set<Identifier> knownWordSet() {
		return Set.copyOf(knownWords);
	}

	public int maxCandidates() {
		ServerConfig.SpellcraftLlm llm = config.spellcraftLlm;
		return llm == null ? 2 : Math.max(1, Math.min(3, llm.maxCandidates));
	}

	public int maxPromptChars() {
		ServerConfig.SpellcraftLlm llm = config.spellcraftLlm;
		return llm == null ? 800 : Math.max(100, Math.min(2000, llm.maxPromptChars));
	}

	public int maxRevisionPasses() {
		ServerConfig.SpellcraftLlm llm = config.spellcraftLlm;
		return llm == null ? 2 : Math.max(0, Math.min(2, llm.maxRevisionPasses));
	}

	/**
	 * Guided recipes whose default build requires only words this player knows.
	 * The prompt and parser both still validate against the full catalog, but
	 * restricting advertised recipes keeps generated candidates usable.
	 */
	public List<SpellRecipe> eligibleRecipes() {
		Set<Identifier> known = knownWordSet();
		List<SpellRecipe> result = new ArrayList<>();
		for (SpellRecipe recipe : SpellRecipeCatalog.all()) {
			SpellRecipeCatalog.BuildResult build = SpellRecipeCatalog.build(recipe.defaultSelection());
			if (!build.success()) {
				continue;
			}
			if (known.containsAll(build.requiredWords())) {
				result.add(recipe);
			}
		}
		return List.copyOf(result);
	}
}
