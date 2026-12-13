package com.example.unseenplayer.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import net.fabricmc.loader.api.FabricLoader;

import com.example.unseenplayer.TheUnseenPlayer;

/**
 * Loads and owns the mod configuration (§12). Read once at server start;
 * values live for the session. Corrupt or partial files fall back to
 * defaults — a bad config file must never take a world down (§20).
 */
public final class ConfigManager {
	private static final String FILE_NAME = "theunseenplayer.properties";
	private static ModConfig config = new ModConfig();

	private ConfigManager() {
	}

	public static ModConfig get() {
		return config;
	}

	public static void load() {
		Path file = FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
		Properties props = new Properties();
		if (Files.exists(file)) {
			try (InputStream in = Files.newInputStream(file)) {
				props.load(in);
			} catch (IOException e) {
				TheUnseenPlayer.LOGGER.error(
						"[The Unseen Player] Could not read config, using defaults: {}", e.toString());
			}
		}
		config = ModConfig.fromProperties(props);
		if (!Files.exists(file)) {
			save();
		}
		TheUnseenPlayer.LOGGER.info("[The Unseen Player] Config loaded (intensity {}, debug {}).",
				config.intensity, config.debugMode);
	}

	public static void save() {
		Path file = FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
		try {
			Files.createDirectories(file.getParent());
			try (OutputStream out = Files.newOutputStream(file)) {
				config.toProperties().store(out, "The Unseen Player configuration (see THE_UNSEEN_PLAYER_DESIGN.md §12)");
			}
		} catch (IOException e) {
			TheUnseenPlayer.LOGGER.error("[The Unseen Player] Could not save config: {}", e.toString());
		}
	}
}
