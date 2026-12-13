package com.example.unseenplayer.simulation;

import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.config.ConfigManager;
import com.example.unseenplayer.event.EventEngine;
import com.example.unseenplayer.memory.MemoryManager;
import com.example.unseenplayer.state.PersistentStateManager;
import com.example.unseenplayer.travel.TravelSimulator;

/**
 * Elapsed-time simulation across world close (design doc §11).
 *
 * On world open:
 * 1. Read the last simulation timestamp.
 * 2. Calculate elapsed real-world time (clamped: system-clock changes and
 *    absurd gaps are bounded — §20).
 * 3. Advance travel and abstract activity (inventory, project progress).
 * 4. Select eligible offline events — hard-bounded, never more than two.
 * 5. Events themselves still run through the ordinary engine pipeline:
 *    validation, journal, rollback. Offline is a quota, not a bypass.
 * 6. Persist the updated state.
 *
 * Most sessions should see nothing: absence is ordinary (§4, §16).
 */
public final class OfflineSimulator {
	/** Elapsed time beyond this is treated as exactly this (clock jump / absent weeks). */
	private static final long MAX_ELAPSED_MILLIS = 14L * 24 * 60 * 60 * 1000;
	/** Offline events only accrue after at least this much real absence. */
	private static final long MIN_ELAPSED_FOR_EVENTS = 2L * 60 * 60 * 1000;

	private OfflineSimulator() {
	}

	public static void onServerStarted(MinecraftServer server) {
		long now = System.currentTimeMillis();
		long elapsed = Math.min(PersistentStateManager.consumeElapsedMillis(), MAX_ELAPSED_MILLIS);
		if (elapsed <= 0) {
			// First install (§15: no introductory event) or clock moved back.
			PersistentStateManager.markSimulated(now);
			return;
		}
		if (!ConfigManager.get().offlineSimulation) {
			// Disabled (§12): still mark the timestamp so nothing piles up
			// if the player re-enables it later (§20 bounded simulation).
			PersistentStateManager.markSimulated(now);
			return;
		}

		// Advance travel: the journey continued while the world was closed.
		TravelSimulator.advance(elapsed, now);

		// Abstract activity while "off screen": modest, capped gathering.
		long hours = elapsed / (60L * 60 * 1000);
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		int gathered = 0;
		for (long block = 0; block < hours && gathered < 12; block += 4) {
			if (rng.nextDouble() < 0.6) {
				String resource = switch (rng.nextInt(3)) {
					case 0 -> "wood";
					case 1 -> "stone";
					default -> "dirt";
				};
				int amount = 1 + rng.nextInt(3);
				MemoryManager.inventoryAdd(resource, amount);
				gathered += amount;
			}
			MemoryManager.abstractProjectProgress(now + block * 60 * 60 * 1000, 0.5, rng::nextDouble);
		}

		// Bounded offline event quota: at most one, and only for a real
		// absence. The events themselves go through validation like any
		// other (§11 steps 4-6).
		int offlineEvents = 0;
		if (elapsed >= MIN_ELAPSED_FOR_EVENTS
				&& !TravelSimulator.isTraveling(now)
				&& rng.nextDouble() < 0.5) {
			offlineEvents = 1;
		}
		EventEngine.queueOfflineEvents(offlineEvents, server.overworld() == null ? 0 : server.overworld().getGameTime());

		PersistentStateManager.markSimulated(now);
		TheUnseenPlayer.LOGGER.info(
				"[The Unseen Player] Offline simulation: {}h elapsed, {} events eligible.",
				hours, offlineEvents);
	}

	/** Debug report (§13): current travel + memory summary. */
	public static String describe() {
		var travel = MemoryManager.travel();
		var memory = MemoryManager.current();
		if (travel.isEmpty() || memory.isEmpty()) {
			return "inactive";
		}
		BlockPos pos = travel.get().simulatedPos();
		return "location=(" + pos.getX() + "," + pos.getY() + "," + pos.getZ() + ")"
				+ " traveling=" + travel.get().isTraveling(System.currentTimeMillis())
				+ " locations=" + memory.get().knownLocations().size()
				+ " projects=" + memory.get().projects().size()
				+ " inventory=" + memory.get().inventory();
	}
}
