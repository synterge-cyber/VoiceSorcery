package dev.voicesorcery.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import dev.voicesorcery.research.ResearchRecipe;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;

final class DamageTypeResourceTest {
	private static final Path DATA = Path.of("src/main/resources/data");

	@BeforeAll
	static void bootstrapMinecraft() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void damageTypeFilesMatchTheSettledDesign() throws Exception {
		for (String kind : List.of("ember", "rime", "shock", "rend", "impact")) {
			Path file = DATA.resolve("voicesorcery/damage_type/" + kind + ".json");
			assertTrue(Files.exists(file), "missing damage type file: " + file);
			JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
			assertEquals("voicesorcery." + kind, json.get("message_id").getAsString());
			assertEquals(0.0, json.get("exhaustion").getAsDouble());
			assertEquals("never", json.get("scaling").getAsString());
		}
	}

	@Test
	void vanillaDamageTypeTagsIncludeOnlyTheIntendedVoicesorceryTypes() throws Exception {
		assertEquals(Set.of("voicesorcery:ember"), tagValues("is_fire"));
		assertEquals(Set.of("voicesorcery:rime"), tagValues("is_freezing"));
		assertEquals(Set.of("voicesorcery:shock"), tagValues("is_lightning"));
		assertEquals(Set.of("voicesorcery:shock", "voicesorcery:rend"), tagValues("bypasses_armor"));
		assertFalse(tagValues("is_fire").contains("voicesorcery:rime"));
	}

	@Test
	void localizationCoversNewWordsMutationsTrialsResearchDeathAndCombatKeys() throws Exception {
		JsonObject lang = JsonParser.parseString(
				Files.readString(Path.of("src/main/resources/assets/voicesorcery/lang/en_us.json"))).getAsJsonObject();
		for (String key : List.of(
				"voicesorcery.word.shock",
				"voicesorcery.word.rend",
				"voicesorcery.word.rime.description",
				"voicesorcery.word.shock.description",
				"voicesorcery.word.rend.description",
				"voicesorcery.mutation.shock_chain",
				"voicesorcery.mutation.overload",
				"voicesorcery.mutation.deep_cut",
				"voicesorcery.mutation.sunder",
				"voicesorcery.mutation.shock_chain.description",
				"voicesorcery.mutation.overload.description",
				"voicesorcery.mutation.deep_cut.description",
				"voicesorcery.mutation.sunder.description",
				"voicesorcery.mutation.deep_chill.description",
				"voicesorcery.mutation.frostbite.description",
				"voicesorcery.research.shock",
				"voicesorcery.research.rend",
				"voicesorcery.trial.shock_hostile",
				"voicesorcery.trial.bleed_hostile",
				"death.attack.voicesorcery.ember",
				"death.attack.voicesorcery.rime",
				"death.attack.voicesorcery.shock",
				"death.attack.voicesorcery.rend",
				"death.attack.voicesorcery.impact",
				"voicesorcery.combat.immune",
				"voicesorcery.combat.resisted")) {
			assertTrue(lang.has(key) && !lang.get(key).getAsString().isBlank(), "missing localization key " + key);
		}
		assertTrue(lang.get("voicesorcery.mutation.deep_chill.description").getAsString().contains("Freeze"));
		assertTrue(lang.get("voicesorcery.mutation.frostbite.description").getAsString().contains("already"));
	}

	@Test
	void researchDefaultsContainFiveRecipesIncludingShockAndRend() {
		List<ResearchRecipe> recipes = ResearchRecipe.defaults();
		assertEquals(5, recipes.size());
		assertEquals(WordRegistry.RIME, recipe(recipes, WordRegistry.RIME).wordId());
		assertEquals(WordRegistry.SPLIT, recipe(recipes, WordRegistry.SPLIT).wordId());
		assertEquals(WordRegistry.BLINK, recipe(recipes, WordRegistry.BLINK).wordId());

		ResearchRecipe shock = recipe(recipes, WordRegistry.SHOCK);
		assertEquals(WordRegistry.GALE, shock.parentWordId());
		assertEquals(25, shock.aetherCost());
		assertEquals(2, shock.materials().size());
		assertTrue(shock.materials().stream().anyMatch(cost -> cost.item() == Items.LIGHTNING_ROD && cost.count() == 1));
		assertTrue(shock.materials().stream().anyMatch(cost -> cost.item() == Items.AMETHYST_SHARD && cost.count() == 2));
		ResearchRecipe rend = recipe(recipes, WordRegistry.REND);
		assertEquals(WordRegistry.FLICK, rend.parentWordId());
		assertEquals(25, rend.aetherCost());
		assertEquals(2, rend.materials().size());
		assertTrue(rend.materials().stream().anyMatch(cost -> cost.item() == Items.IRON_INGOT && cost.count() == 1));
		assertTrue(rend.materials().stream().anyMatch(cost -> cost.item() == Items.FLINT && cost.count() == 2));
	}

	private static ResearchRecipe recipe(List<ResearchRecipe> recipes, Identifier wordId) {
		return recipes.stream()
				.filter(recipe -> recipe.wordId().equals(wordId))
				.findFirst()
				.orElseThrow(() -> new AssertionError("missing recipe for " + wordId));
	}

	private static Set<String> tagValues(String tagName) throws Exception {
		Path file = DATA.resolve("minecraft/tags/damage_type/" + tagName + ".json");
		assertTrue(Files.exists(file), "missing tag file: " + file);
		JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
		JsonArray values = json.getAsJsonArray("values");
		return values.asList().stream()
				.map(element -> element.getAsString())
				.collect(Collectors.toSet());
	}
}
