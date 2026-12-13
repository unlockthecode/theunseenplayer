package com.example.unseenplayer.debug;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.config.ConfigManager;

import net.minecraft.core.BlockPos;

/**
 * Debug decision logging (§13).
 *
 * Reports proposed / selected / executed / skipped events with reasons,
 * travel decisions, and audio scheduling — but ONLY when the config file
 * sets {@code debugMode=true}. This is a log, not a mechanic: it never
 * touches gameplay and must never become a player-facing detection tool
 * (§2 "never add detection or investigation mechanics").
 */
public final class DebugLogger {
	private DebugLogger() {
	}

	public static boolean enabled() {
		return ConfigManager.get().debugMode;
	}

	public static void proposed(String typeId, long eventId) {
		if (enabled()) {
			TheUnseenPlayer.LOGGER.info("[TUP Debug] proposed event {} (type {})", eventId, typeId);
		}
	}

	public static void skipped(String typeId, long eventId, String reason) {
		if (enabled()) {
			TheUnseenPlayer.LOGGER.info("[TUP Debug] skipped event {} ({}): {}", eventId, typeId, reason);
		}
	}

	public static void committed(String typeId, long eventId, BlockPos anchor, String dimension) {
		if (enabled()) {
			TheUnseenPlayer.LOGGER.info("[TUP Debug] committed event {} (type {}) at {} in {}",
					eventId, typeId, anchor == null ? "?" : anchor.toShortString(), dimension);
		}
	}

	public static void event(String message) {
		if (enabled()) {
			TheUnseenPlayer.LOGGER.info("[TUP Debug] {}", message);
		}
	}
}
