package com.example.unseenplayer.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * ModMenu integration (optional): shows the "Configure" button on the Mods
 * screen. This class is only loaded when ModMenu is installed and invokes
 * the "modmenu" entrypoint — the mod works identically without it.
 */
public final class ModMenuApiImpl implements ModMenuApi {
	@Override
	public ConfigScreenFactory<ConfigScreen> getModConfigScreenFactory() {
		return ConfigScreen::new;
	}
}
