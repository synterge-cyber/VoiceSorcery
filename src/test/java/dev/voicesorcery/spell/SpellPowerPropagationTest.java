package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;

import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.spell.modifiers.SplitModifier;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

/** Structural compile gate for the cast-time SpellPower lifecycle. */
final class SpellPowerPropagationTest {
	@Test
	void contextAndProjectileCarrySpellPowerInsteadOfRawPotency() throws Exception {
		RecordComponent contextPower = Arrays.stream(SpellContext.class.getRecordComponents())
				.filter(component -> component.getName().equals("power"))
				.findFirst()
				.orElseThrow();
		assertEquals(SpellPower.class, contextPower.getType());
		assertFalse(Arrays.stream(SpellContext.class.getRecordComponents())
				.anyMatch(component -> component.getName().equals("potency")));

		assertEquals(SpellPower.class, FlickProjectile.class.getDeclaredField("power").getType());
		assertThrows(NoSuchFieldException.class, () -> FlickProjectile.class.getDeclaredField("potency"));
	}

	@Test
	void blinkWardAndSplitCarryTheStoredSpellPower() throws Exception {
		// BlinkForm builds its arrival context with context.power(), and WardManager
		// stores SpellPower on its Ward record and rebuilds retaliation with it.
		Class<?> wardClass = Class.forName("dev.voicesorcery.spell.WardManager$Ward", false,
				SpellPowerPropagationTest.class.getClassLoader());
		assertTrue(wardClass.isRecord());
		RecordComponent wardPower = Arrays.stream(wardClass.getRecordComponents())
				.filter(component -> component.getName().equals("power"))
				.findFirst()
				.orElseThrow();
		assertEquals(SpellPower.class, wardPower.getType());

		Method spawnChildren = SplitModifier.class.getMethod(
				"spawnChildren",
				ServerLevel.class,
				ServerPlayer.class,
				Blueprint.class,
				Vec3.class,
				Vec3.class,
				SpellPower.class);
		assertNotNull(spawnChildren);
	}
}
