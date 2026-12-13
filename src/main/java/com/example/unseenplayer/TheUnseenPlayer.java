package com.example.unseenplayer;

import net.fabricmc.api.ModInitializer;

import net.minecraft.resources.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The Unseen Player — main (server/common) entrypoint.
 *
 * A subtle psychological horror mod that simulates another player secretly
 * surviving in the world. The presence is never visible; it is suggested only
 * through environmental changes, believable sounds, and unexplained activity.
 *
 * Design specification: THE_UNSEEN_PLAYER_DESIGN.md
 */
public class TheUnseenPlayer implements ModInitializer {
	public static final String MOD_ID = "theunseenplayer";

	// This logger is used to write text to the console and the log file.
	// It is considered best practice to use your mod id as the logger's name.
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// Phase 0: empty mod. Simulation systems are added phase by phase —
		// see THE_UNSEEN_PLAYER_DESIGN.md section 18 for the roadmap.
		LOGGER.info("[The Unseen Player] initialized");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
