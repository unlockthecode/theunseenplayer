package com.example.unseenplayer.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingContext;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;

import com.mojang.blaze3d.platform.InputConstants;

/**
 * Client entrypoint. Registers the config-screen keybind (vanilla widgets
 * only, no ModMenu requirement); the ModMenu integration lives in
 * {@link ModMenuApiImpl}.
 */
public class TheUnseenPlayerClient implements ClientModInitializer {
	private static KeyMapping configKey;

	@Override
	public void onInitializeClient() {
		// 92 = GLFW key code for backslash "\\" (LWJGL is runtime-only on this
		// source set, so the constant is inlined rather than imported).
		// Backslash has no vanilla binding and rarely collides with other mods.
		// ALL context: the default IN_GAME context is inactive while any screen
		// is open, which would make the keybind dead exactly where you need it
		// (title screen, ModMenu, pause menu).
		configKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.theunseenplayer.config",
				InputConstants.Type.KEYBOARD,
				92,
				KeyMapping.Category.MISC), KeyMappingContext.ALL);

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (configKey.consumeClick()) {
				client.setScreenAndShow(new ConfigScreen(null));
			}
		});
	}
}
