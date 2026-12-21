package com.example.unseenplayer.event;

import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.BaseTorchBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Finds concrete world targets for Phase 3 event types.
 *
 * Strategy: loaded chunks only, and always inside the band between
 * {@link EventValidator#MIN_PLAYER_DISTANCE_SQR} and the edge of the loaded
 * area, sampled from real player positions. The presence therefore works
 * around where the player has been, without ever approaching them.
 *
 * Scans are sampled (never exhaustive) and capped, and an unsuccessful
 * search simply returns empty — the event aborts silently and the presence
 * "decided not to", keeping behavior unpredictable (§2).
 */
public final class EventTargetFinder {
	/** Max sampled positions per search; keeps scans off the hot path. */
	private static final int MAX_SAMPLES = 220;
	/** Vertical search band around each sampled player-relative column. */
	private static final int Y_SAMPLES = 12;
	/**
	 * Ring band (§2): every sample starts at least the validator's
	 * personal-area distance from the search center, so candidates land
	 * inside the legal band instead of being rejected in bulk.
	 */
	private static final int MIN_RING_DISTANCE = 66;
	private static final int MAX_RING_DISTANCE = 110;
	/**
	 * Home bias (§7): when the player is far from their respawn point,
	 * half of the searches center there instead — usually the first base.
	 * Traces that wait for you at home are the signature scare.
	 */
	private static final double HOME_BIAS_CHANCE = 0.5;
	private static final double HOME_FAR_SQ = 80.0 * 80.0;

	private EventTargetFinder() {
	}

	public static Optional<BlockPos> findDoor(ServerLevel level) {
		return findMatching(level, EventTargetFinder::isDoor);
	}

	public static Optional<BlockPos> findTorch(ServerLevel level) {
		return findMatching(level, EventTargetFinder::isTorch);
	}

	/** A single natural block that can plausibly look player-mined. */
	public static Optional<BlockPos> findMineable(ServerLevel level) {
		return findMatching(level, EventTargetFinder::isMineable);
	}

	public static Optional<BlockPos> findChest(ServerLevel level) {
		return findMatching(level, EventTargetFinder::isChest);
	}

	/** Public re-check for use by events after target selection. */
	public static boolean isMineablePublic(BlockPos pos, BlockState state) {
		return isMineable(pos, state);
	}

/**
	 * Generic search: level-aware predicate over sampled loaded positions.
	 * Used by Phase 6 event types (crops, snow, fires, cairns, water).
	 */
	public static Optional<BlockPos> findNearby(ServerLevel level, TargetPredicate predicate) {
		return findMatching(level, (pos, state) -> predicate.test(level, pos, state));
	}

	@FunctionalInterface
	public interface TargetPredicate {
		boolean test(ServerLevel level, BlockPos pos, BlockState state);
	}

	private static Optional<BlockPos> findMatching(ServerLevel level, BlockPredicate predicate) {
		ThreadLocalRandom random = ThreadLocalRandom.current();
		// Memory bias (Phase 4, §4): the presence prefers places it "knows".
		// With some probability the search centers on a remembered location
		// instead of the players' surroundings.
		if (com.example.unseenplayer.memory.MemoryManager.current().isPresent() && random.nextDouble() < 0.40) {
			var locations = com.example.unseenplayer.memory.MemoryManager.current().get().knownLocations();
			if (!locations.isEmpty()) {
				var memoryCenter = locations.get(random.nextInt(locations.size())).pos();
				for (int i = 0; i < MAX_SAMPLES; i++) {
					BlockPos candidate = sampleRing(level, memoryCenter, random);
					if (candidate != null && predicate.test(candidate, level.getBlockState(candidate))) {
						return Optional.of(candidate);
					}
				}
			}
		}
		BlockPos home = level.getRespawnData().pos();
		for (ServerPlayer player : level.players()) {
			BlockPos center = player.blockPosition();
			// Home bias (§7): while the player is away from their respawn
			// point, the presence works around THAT — traces wait for them
			// at home. The validator still keeps every event 64+ blocks
			// from wherever the player actually stands (§2).
			if (home.distSqr(center) > HOME_FAR_SQ && random.nextDouble() < HOME_BIAS_CHANCE) {
				center = home;
			}
			for (int i = 0; i < MAX_SAMPLES; i++) {
				BlockPos candidate = sampleRing(level, center, random);
				if (candidate != null && predicate.test(candidate, level.getBlockState(candidate))) {
					return Optional.of(candidate);
				}
			}
		}
		return Optional.empty();
	}

	private static BlockPos sampleRing(ServerLevel level, BlockPos center, ThreadLocalRandom random) {
		// Ring band (§2): draw a radius inside the legal band first, so
		// samples are never rejected for being too close. The old chunk-
		// cube sampler wasted most of its picks inside the personal area,
		// which starved the validator of usable targets.
		double angle = random.nextDouble() * Math.PI * 2;
		int dist = MIN_RING_DISTANCE + random.nextInt(MAX_RING_DISTANCE - MIN_RING_DISTANCE + 1);
		int x = center.getX() + (int) Math.round(Math.cos(angle) * dist);
		int z = center.getZ() + (int) Math.round(Math.sin(angle) * dist);
		if (!level.getChunkSource().hasChunk(x >> 4, z >> 4)) {
			return null;
		}
		for (int j = 0; j < Y_SAMPLES; j++) {
			int y = center.getY() + random.nextInt(-20, 21);
			BlockPos pos = new BlockPos(x, y, z);
			if (level.isLoaded(pos)) {
				return pos;
			}
		}
		return null;
	}

	private static boolean isDoor(BlockPos pos, BlockState state) {
		return state.getBlock() instanceof DoorBlock;
	}

	private static boolean isTorch(BlockPos pos, BlockState state) {
		return state.getBlock() instanceof BaseTorchBlock;
	}

	private static boolean isChest(BlockPos pos, BlockState state) {
		return state.getBlock() instanceof net.minecraft.world.level.block.ChestBlock;
	}

	private static boolean isMineable(BlockPos pos, BlockState state) {
		return state.getBlock() == net.minecraft.world.level.block.Blocks.STONE
				|| state.getBlock() == net.minecraft.world.level.block.Blocks.DIRT
				|| state.getBlock() == net.minecraft.world.level.block.Blocks.GRASS_BLOCK
				|| state.getBlock() == net.minecraft.world.level.block.Blocks.COBBLESTONE
				|| state.getBlock() == net.minecraft.world.level.block.Blocks.DEEPSLATE;
	}

	@FunctionalInterface
	private interface BlockPredicate {
		boolean test(BlockPos pos, BlockState state);
	}
}
