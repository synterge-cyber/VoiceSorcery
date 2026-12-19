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
		for (String kind : List.of("ember", "rime", "shock", "rend", "impact", "quake")) {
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
				"voicesorcery.word.quake",
				"voicesorcery.word.beam",
				"voicesorcery.word.cone",
				"voicesorcery.word.chain",
				"voicesorcery.word.pierce",
				"voicesorcery.word.detonate",
				"voicesorcery.word.rime.description",
				"voicesorcery.word.shock.description",
				"voicesorcery.word.rend.description",
				"voicesorcery.word.quake.description",
				"voicesorcery.word.beam.description",
				"voicesorcery.word.cone.description",
				"voicesorcery.word.chain.description",
				"voicesorcery.word.pierce.description",
				"voicesorcery.word.detonate.description",
				"voicesorcery.word.split.description",
				"voicesorcery.mutation.shock_chain",
				"voicesorcery.mutation.overload",
				"voicesorcery.mutation.deep_cut",
				"voicesorcery.mutation.sunder",
				"voicesorcery.mutation.aftershock",
				"voicesorcery.mutation.concussion",
				"voicesorcery.mutation.shock_chain.description",
				"voicesorcery.mutation.overload.description",
				"voicesorcery.mutation.deep_cut.description",
				"voicesorcery.mutation.sunder.description",
				"voicesorcery.mutation.aftershock.description",
				"voicesorcery.mutation.concussion.description",
				"voicesorcery.mutation.deep_chill.description",
				"voicesorcery.mutation.frostbite.description",
				"voicesorcery.research.shock",
				"voicesorcery.research.rend",
				"voicesorcery.research.beam",
				"voicesorcery.research.cone",
				"voicesorcery.research.quake",
				"voicesorcery.research.chain",
				"voicesorcery.research.pierce",
				"voicesorcery.research.detonate",
				"voicesorcery.trial.shock_hostile",
				"voicesorcery.trial.bleed_hostile",
				"voicesorcery.trial.beam_hostile",
				"voicesorcery.trial.cone_hostile",
				"voicesorcery.trial.quake_hostile",
				"voicesorcery.blueprint.error.modifier_limit_exceeded",
				"voicesorcery.blueprint.error.modifier_conflict",
				"voicesorcery.table.preview.metrics",
				"death.attack.voicesorcery.ember",
				"death.attack.voicesorcery.rime",
				"death.attack.voicesorcery.shock",
				"death.attack.voicesorcery.rend",
				"death.attack.voicesorcery.impact",
				"death.attack.voicesorcery.quake",
				"voicesorcery.combat.immune",
				"voicesorcery.combat.resisted")) {
			assertTrue(lang.has(key) && !lang.get(key).getAsString().isBlank(), "missing localization key " + key);
		}
		assertTrue(lang.get("voicesorcery.mutation.deep_chill.description").getAsString().contains("Freeze"));
		assertTrue(lang.get("voicesorcery.mutation.frostbite.description").getAsString().contains("already"));
		assertEquals("Shock Chain", lang.get("voicesorcery.mutation.shock_chain").getAsString());
		assertEquals("Aftershock", lang.get("voicesorcery.mutation.aftershock").getAsString());
		assertEquals("Concussion", lang.get("voicesorcery.mutation.concussion").getAsString());
		assertEquals("%1$s was crushed by Quake", lang.get("death.attack.voicesorcery.quake").getAsString());
	}

	@Test
	void researchDefaultsContainElevenRecipesIncludingV014Words() {
		List<ResearchRecipe> recipes = ResearchRecipe.defaults();
		assertEquals(16, recipes.size());
		assertEquals(WordRegistry.WARD, recipe(recipes, WordRegistry.AURA).parentWordId());
		assertEquals(WordRegistry.EMBER, recipe(recipes, WordRegistry.ZONE).parentWordId());
		assertEquals(WordRegistry.RIME, recipe(recipes, WordRegistry.SIGIL).parentWordId());
		assertEquals(WordRegistry.GALE, recipe(recipes, WordRegistry.SKYFALL).parentWordId());
		assertEquals(WordRegistry.GALE, recipe(recipes, WordRegistry.VORTEX).parentWordId());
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

		assertRecipe(recipes, WordRegistry.BEAM, WordRegistry.FLICK, 25,
				Items.SPYGLASS, 1, Items.PRISMARINE_CRYSTALS, 2);
		assertRecipe(recipes, WordRegistry.CONE, WordRegistry.GALE, 25,
				Items.WIND_CHARGE, 1, Items.FEATHER, 2);
		assertRecipe(recipes, WordRegistry.QUAKE, WordRegistry.REND, 30,
				Items.IRON_INGOT, 2, Items.GUNPOWDER, 2);
		assertRecipe(recipes, WordRegistry.CHAIN, WordRegistry.SHOCK, 25,
				Items.IRON_CHAIN, 1, Items.AMETHYST_SHARD, 2);
		assertRecipe(recipes, WordRegistry.PIERCE, WordRegistry.FLICK, 20,
				Items.ARROW, 2, Items.IRON_INGOT, 1);
		assertRecipe(recipes, WordRegistry.DETONATE, WordRegistry.EMBER, 25,
				Items.GUNPOWDER, 2, Items.FIRE_CHARGE, 1);
	}

	private static void assertRecipe(
			List<ResearchRecipe> recipes,
			Identifier wordId,
			Identifier parentId,
			int aether,
			net.minecraft.world.item.Item firstItem,
			int firstCount,
			net.minecraft.world.item.Item secondItem,
			int secondCount
	) {
		ResearchRecipe recipe = recipe(recipes, wordId);
		assertEquals(parentId, recipe.parentWordId());
		assertEquals(aether, recipe.aetherCost());
		assertEquals(2, recipe.materials().size());
		assertTrue(recipe.materials().stream().anyMatch(cost -> cost.item() == firstItem && cost.count() == firstCount));
		assertTrue(recipe.materials().stream().anyMatch(cost -> cost.item() == secondItem && cost.count() == secondCount));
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
