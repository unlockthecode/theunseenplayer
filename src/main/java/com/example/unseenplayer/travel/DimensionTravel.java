package com.example.unseenplayer.travel;

import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.core.BlockPos;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.config.ConfigManager;
import com.example.unseenplayer.memory.MemoryManager;

/**
 * Abstract dimension visits (design doc §7 "dimensions are reachable", §14).
 *
 * The presence does not build portals chunk-by-chunk: crossings are rare,
 * abstract, and only "real" while the destination dimension happens to be
 * loaded for someone else (§15 — we never force a dimension to exist).
 * Nether coordinates are the plausible scaled partner of the overworld
 * position, like any player cutting a shortcut through.
 */
public final class DimensionTravel {
	private static final String NETHER = "minecraft:the_nether";
	/** Chance an idle overworld journey crosses dimensions instead. */
	private static final double CROSSING_CHANCE = 0.06;

	private DimensionTravel() {
	}

	/**
	 * Called from {@link TravelSimulator#maybeBeginJourney}. Returns true if
	 * a crossing (or return trip) started.
	 */
	public static boolean maybeCross(long now) {
		if (!ConfigManager.get().dimensionActivity) {
			return false; // Dimension crossings disabled (§12).
		}
		TravelState current = MemoryManager.travel().orElse(TravelState.IDLE_OVERWORLD_SPAWN);
		if (current.isTraveling(now)) {
			return false;
		}
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		if (NETHER.equals(current.simulatedDimension())) {
			// Coming back: return to a scaled-overworld position near where
			// it left this dimension.
			BlockPos home = new BlockPos(
					current.simulatedPos().getX() * 8 + rng.nextInt(-64, 65),
					96,
					current.simulatedPos().getZ() * 8 + rng.nextInt(-64, 65));
			TravelState journey = new TravelState(
					current.simulatedPos(), NETHER, home, TravelState.OVERWORLD,
					now, now + minutes(rng, 3, 12));
			MemoryManager.updateTravel(journey);
			TheUnseenPlayer.LOGGER.debug("[The Unseen Player] Returning from the nether (abstract).");
			return true;
		}
		if (rng.nextDouble() >= CROSSING_CHANCE) {
			return false;
		}
		BlockPos portalSide = new BlockPos(
				Math.max(1, current.simulatedPos().getX() / 8) + rng.nextInt(-32, 33),
				rng.nextInt(32, 96),
				Math.max(1, current.simulatedPos().getZ() / 8) + rng.nextInt(-32, 33));
		TravelState journey = new TravelState(
				current.simulatedPos(), current.simulatedDimension(),
				portalSide, NETHER, now, now + minutes(rng, 2, 10));
		MemoryManager.updateTravel(journey);
		TheUnseenPlayer.LOGGER.debug("[The Unseen Player] A dimension crossing began (abstract).");
		return true;
	}

	private static long minutes(ThreadLocalRandom rng, int min, int max) {
		return (min + rng.nextInt(max - min + 1)) * 60L * 1000L;
	}
}
