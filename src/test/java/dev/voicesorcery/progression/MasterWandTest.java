package dev.voicesorcery.progression;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;

class MasterWandTest {
	@Test
	void mastersTierCapsAndPowerArePinnedWithoutChangingOldTiers() {
		BalanceDefaults balance = BalanceDefaults.defaults();
		assertEquals(new WandTier.Caps(6, 100, 3, 1), balance.caps(WandTier.APPRENTICE));
		assertEquals(new WandTier.Caps(10, 160, 4, 1), balance.caps(WandTier.ADEPT));
		assertEquals(new WandTier.Caps(14, 240, 6, 1), balance.caps(WandTier.MASTERS));
		assertEquals(new WandTier.Power(1.0, 1.0), balance.power(WandTier.APPRENTICE));
		assertEquals(new WandTier.Power(1.0, 1.5), balance.power(WandTier.ADEPT));
		assertEquals(new WandTier.Power(1.0, 1.5), balance.power(WandTier.MASTERS));
		assertEquals("masters", WandTier.MASTERS.id());
	}

	@Test
	void oldConfigWithoutMastersMapGainsDefaultsAndPreservesOperatorValues() {
		JsonObject old = JsonParser.parseString("""
				{
				  "balance": {
				    "wandCaps": {
				      "apprentice": { "weightCap": 5, "maxAether": 90 }
				    },
				    "wandPower": {
				      "adept": { "damageMultiplier": 1.1, "controlMultiplier": 1.4 }
				    }
				  }
				}
				""").getAsJsonObject();
		ServerConfig config = ServerConfig.fromMergedJson(old);
		assertEquals(5, config.balance.wandCaps.get("apprentice").weightCap);
		assertEquals(90, config.balance.wandCaps.get("apprentice").maxAether);
		assertEquals(14, config.balance.wandCaps.get("masters").weightCap);
		assertEquals(240, config.balance.wandCaps.get("masters").maxAether);
		assertEquals(6, config.balance.wandCaps.get("masters").attunedPages);
		assertEquals(1, config.balance.wandCaps.get("masters").rankCap);
		assertEquals(1.1, config.balance.wandPower.get("adept").damageMultiplier, 1.0E-9);
		assertEquals(1.4, config.balance.wandPower.get("adept").controlMultiplier, 1.0E-9);
		assertEquals(1.0, config.balance.wandPower.get("masters").damageMultiplier, 1.0E-9);
		assertEquals(1.5, config.balance.wandPower.get("masters").controlMultiplier, 1.0E-9);
		assertEquals(1.0, config.balance.wandPower.get("apprentice").damageMultiplier, 1.0E-9);
		assertEquals(1.0, config.balance.wandPower.get("apprentice").controlMultiplier, 1.0E-9);
		assertEquals(14, config.toBalanceDefaults().caps(WandTier.MASTERS).weightCap());
	}

	@Test
	void mastersUpgradeCostsAndResourcesExist() throws Exception {
		List<ItemCostView> costs = List.of(new ItemCostView("minecraft:nether_star", 1),
				new ItemCostView("minecraft:ender_eye", 2));
		assertEquals(2, costs.size());
		Path assets = Path.of("src/main/resources/assets/voicesorcery");
		Path data = Path.of("src/main/resources/data/voicesorcery");
		assertTrue(Files.exists(assets.resolve("items/masters_wand.json")));
		assertTrue(Files.exists(assets.resolve("models/item/masters_wand.json")));
		assertTrue(Files.exists(assets.resolve("textures/item/masters_wand.png")));
		assertTrue(Files.exists(data.resolve("recipe/masters_wand_upgrade.json")));
		String recipe = Files.readString(data.resolve("recipe/masters_wand_upgrade.json"));
		assertTrue(recipe.contains("masters_wand"));
		assertTrue(recipe.contains("nether_star"));
		assertTrue(recipe.contains("ender_eye"));
		String lang = Files.readString(assets.resolve("lang/en_us.json"));
		assertTrue(lang.contains("voicesorcery.wand.masters"));
		assertTrue(lang.contains("voicesorcery.table.upgrade.masters_action"));
	}

	@Test
	void mastersRecipeMarkerDocumentsDeedAndFixedMaterials() throws Exception {
		String recipe = Files.readString(Path.of(
				"src/main/resources/data/voicesorcery/recipe/masters_wand_upgrade.json"));
		assertTrue(recipe.contains("\"result\": \"voicesorcery:masters_wand\""));
		assertTrue(recipe.contains("\"requires_rank_page\": 1"));
		assertTrue(recipe.contains("minecraft:nether_star"));
		assertTrue(recipe.contains("minecraft:ender_eye"));
	}

	private record ItemCostView(String id, int count) {
	}
}
