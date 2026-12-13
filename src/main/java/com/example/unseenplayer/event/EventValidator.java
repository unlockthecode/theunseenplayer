package com.example.unseenplayer.event;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Global safety gate for every event (design doc §2 non-negotiable rules,
 * §16 validation). Runs before any event-specific validation and before any
 * mutation. An event that fails here is simply dropped — never retried in a
 * way that would make the presence's behavior look systematic.
 */
public final class EventValidator {
	/**
	 * Events never happen this close to a player: inside this radius the
	 * presence could be seen, which would violate the "never visible" rule.
	 */
	public static final double MIN_PLAYER_DISTANCE_SQR = 64.0 * 64.0;

	private EventValidator() {
	}

	public static boolean validate(ServerLevel level, PresenceEvent event) {
		BlockPos anchor = event.anchor();

		// The chunk must be loaded: mutating unloaded chunks means forced
		// sync loads, which can stutter the game the player IS watching.
		if (!level.getChunkSource().hasChunk(anchor.getX() >> 4, anchor.getZ() >> 4)) {
			return false;
		}

		// Single-player first (design doc §3); with several players, every
		// player must be far from the event.
		return !level.hasNearbyAlivePlayer(
				anchor.getX() + 0.5, anchor.getY() + 0.5, anchor.getZ() + 0.5,
				Math.sqrt(MIN_PLAYER_DISTANCE_SQR));
	}
}
