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
					BlockPos candidate = sampleNear(level, memoryCenter, random);
					if (candidate != null && predicate.test(candidate, level.getBlockState(candidate))) {
						return Optional.of(candidate);
					}
				}
			}
		}
		for (ServerPlayer player : level.players()) {
			BlockPos center = player.blockPosition();
			for (int i = 0; i < MAX_SAMPLES; i++) {
				BlockPos candidate = sampleNear(level, center, random);
				if (candidate != null && predicate.test(candidate, level.getBlockState(candidate))) {
					return Optional.of(candidate);
				}
			}
		}
		return Optional.empty();
	}

	private static BlockPos sampleNear(ServerLevel level, BlockPos center, ThreadLocalRandom random) {
		// Ring band around the player: loaded, but well outside the
		// visibility radius the validator enforces.
		int dx = random.nextInt(-7, 8);
		int dz = random.nextInt(-7, 8);
		int cx = (center.getX() >> 4) + dx;
		int cz = (center.getZ() >> 4) + dz;
		if (dx == 0 && dz == 0 || !level.getChunkSource().hasChunk(cx, cz)) {
			return null;
		}
		int x = random.nextInt(cx << 4, (cx << 4) + 16);
		int z = random.nextInt(cz << 4, (cz << 4) + 16);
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
