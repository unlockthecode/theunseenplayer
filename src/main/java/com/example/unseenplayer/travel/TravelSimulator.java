package com.example.unseenplayer.travel;

import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.core.BlockPos;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.memory.LocationKind;
import com.example.unseenplayer.config.ConfigManager;
import com.example.unseenplayer.memory.MemoryManager;

/**
 * Abstract travel simulation (design doc §7).
 *
 * The presence can travel anywhere; travel time accounts for distance and
 * plausible transportation. Travel NEVER loads chunks — it only advances a
 * simulated position, optionally biased toward remembered locations.
 *
 * All methods are server-thread only and deliberately cheap.
 */
public final class TravelSimulator {
	/** Blocks per second for plausible transport modes, with jitter. */
	private static final double WALK_SPEED = 4.3;
	private static final double HORSE_SPEED = 9.0;
	private static final double BOAT_SPEED = 8.0;
	/** Terrain is rarely a straight flat line (§7: terrain accounted for). */
	private static final double TERRAIN_FACTOR = 1.35;

	private TravelSimulator() {
	}

	public static TravelState state() {
		return MemoryManager.travel().orElse(TravelState.IDLE_OVERWORLD_SPAWN);
	}

	public static boolean isTraveling(long now) {
		return state().isTraveling(now);
	}

	/**
	 * Starts a journey to {@code destination} if it is meaningfully far from
	 * the simulated position. Returns true if a journey began.
	 */
	public static boolean beginJourney(BlockPos destination, long now) {
		TravelState current = state();
		if (current.isTraveling(now)) {
			return false;
		}
		double distance = Math.sqrt(current.simulatedPos().distSqr(destination)) * TERRAIN_FACTOR;
		if (distance < 64.0) {
			return false; // Already "there" — no journey to simulate.
		}
		double speed = chooseSpeed(distance);
		double seconds = distance / speed;
		long travelMillis = (long) (seconds * 1000.0);
		TravelState journey = new TravelState(
				current.simulatedPos(), current.simulatedDimension(),
				destination, current.simulatedDimension(),
				now, now + travelMillis);
		MemoryManager.updateTravel(journey);
		TheUnseenPlayer.LOGGER.debug("[The Unseen Player] Journey begun: {} blocks, ~{}s (abstract).",
				(int) distance, (int) seconds);
		return true;
	}

	/**
	 * Advances travel by {@code elapsedMillis} of real time. Called at world
	 * open (offline travel continued, §7) and cheap enough to call per tick.
	 */
	public static void advance(long elapsedMillis, long now) {
		TravelState current = state();
		if (current.hasArrived(now)) {
			TravelState arrived = current.arrive(now);
			MemoryManager.updateTravel(arrived);
			MemoryManager.recordActivity(arrived.simulatedPos(), LocationKind.ROUTE);
		}
	}

	/**
	 * Occasionally decides to travel somewhere: a remembered location far
	 * away, or — for a young memory — an exploration point some distance
	 * from anywhere it knows. Emergent, never timer-driven (§4).
	 */
	public static void maybeBeginJourney(long now) {
		if (!ConfigManager.get().travel) {
			return; // Travel disabled (§12): the presence stays put.
		}
		var memory = MemoryManager.current();
		if (memory.isEmpty() || memory.get().knownLocations().isEmpty()) {
			return;
		}
		TravelState current = state();
		if (current.isTraveling(now)) {
			return;
		}
		// Dimension crossings (and the return trip) take priority (§7).
		if (DimensionTravel.maybeCross(now)) {
			return;
		}
		var locations = memory.get().knownLocations();
		// Prefer a location far from the current simulated position.
		BlockPos best = null;
		double bestDist = 0;
		for (int i = 0; i < 4; i++) {
			BlockPos candidate = locations.get(
					ThreadLocalRandom.current().nextInt(locations.size())).pos();
			double dist = Math.sqrt(current.simulatedPos().distSqr(candidate));
			if (dist > bestDist) {
				bestDist = dist;
				best = candidate;
			}
		}
		if (best != null && bestDist > 256.0) {
			beginJourney(best, now);
		}
	}

	private static double chooseSpeed(double distance) {
		ThreadLocalRandom random = ThreadLocalRandom.current();
		double base;
		if (distance > 2000.0) {
			base = HORSE_SPEED;   // Long hauls by mount (or boat/minecart).
		} else if (distance > 300.0) {
			base = BOAT_SPEED;    // Plausible mixed transport.
		} else {
			base = WALK_SPEED;
		}
		return base * (0.85 + random.nextDouble() * 0.3);
	}
}
