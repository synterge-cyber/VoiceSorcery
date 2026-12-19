package dev.voicesorcery.client.input;

import com.mojang.blaze3d.platform.InputConstants;

import dev.voicesorcery.VoiceSorcery;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

/** Client keybinds registered through Fabric's key-binding API. */
public final class Keybinds {
	public static final String CATEGORY_KEY = "key.category.voicesorcery.controls";
	public static KeyMapping RADIAL;
	public static KeyMapping CYCLE;
	public static KeyMapping TOGGLE_MODE;
	public static KeyMapping SETTINGS;
	public static KeyMapping SHOUT;

	private Keybinds() {
	}

	public static void init() {
		if (RADIAL != null) {
			return;
		}
		KeyMapping.Category category = KeyMapping.Category.register(VoiceSorcery.id("controls"));
		RADIAL = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.voicesorcery.radial", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, category));
		CYCLE = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.voicesorcery.cycle", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_C, category));
		TOGGLE_MODE = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.voicesorcery.toggle_mode", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, category));
		SETTINGS = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.voicesorcery.settings", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, category));
		SHOUT = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.voicesorcery.shout", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_SHIFT, category));
	}

	/**
	 * Reads the physical key/mouse state instead of the KeyMapping down flag.
	 * Opening a Screen calls KeyMapping.releaseAll(), which would otherwise make
	 * a held radial key release immediately inside RadialMenuScreen.
	 */
	public static boolean isPhysicallyDown(KeyMapping mapping) {
		if (mapping == null) {
			return false;
		}
		Minecraft client = Minecraft.getInstance();
		if (client == null || client.getWindow() == null) {
			return mapping.isDown();
		}
		InputConstants.Key bound = KeyBindingHelper.getBoundKeyOf(mapping);
		if (bound == null) {
			return mapping.isDown();
		}
		if (bound.getType() == InputConstants.Type.KEYSYM) {
			if (bound.getValue() < 0) {
				return false;
			}
			return InputConstants.isKeyDown(client.getWindow(), bound.getValue());
		}
		if (bound.getType() == InputConstants.Type.MOUSE) {
			if (bound.getValue() < 0) {
				return false;
			}
			return GLFW.glfwGetMouseButton(client.getWindow().handle(), bound.getValue()) == GLFW.GLFW_PRESS;
		}
		return mapping.isDown();
	}
}
