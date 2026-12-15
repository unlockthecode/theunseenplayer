package com.example.unseenplayer.audio;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.levelgen.Heightmap;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.config.ConfigManager;

/**
 * The presence's audible life (§9, §16).
 *
 * Long silences are the norm: the next "sound scene" is scheduled after a
 * randomized delay of minutes, occasionally much longer, so nothing can be
 * learned from rhythm (§2). Scenes are player-like: walking bursts on the
 * local surface material, a short mining rhythm that cuts off mid-swing,
 * a single door sound, an isolated block placement. Everything is vanilla
 * audio at a world position — the presence is never rendered (§2).
 */
public final class AudioDirector {
	/** Quiet gaps between scenes: 4-18 minutes, so silence dominates. */
	private static final int MIN_QUIET_TICKS = 20 * 60 * 4;
	private static final int MAX_QUIET_TICKS = 20 * 60 * 18;
	/** Sometimes the silence stretches far beyond expectation (§9). */
	private static final double LONG_SILENCE_CHANCE = 0.15;
	private static final int MIN_LONG_QUIET_TICKS = 20 * 60 * 25;
	private static final int MAX_LONG_QUIET_TICKS = 20 * 60 * 45;
	/** A scene never starts closer than this to a listener. */
	private static final int MIN_DISTANCE = 12;
	private static final int MAX_DISTANCE = 30;
	/** A scene dies the moment someone gets this close (§9 "abrupt silence"). */
	private static final double APPROACH_ABORT_SQ = 8.0 * 8.0;

	/** One scheduled one-shot sound (door, placement, mining hit). */
	private record PendingSound(long tick, BlockPos pos,
			BiConsumer<ServerLevel, BlockPos> action,
			BiPredicate<ServerLevel, BlockPos> guard) {
	}

	/** A multi-step walking burst that re-surfaces as it moves. */
	private static final class FootstepBurst {
		BlockPos cursor;
		Direction direction;
		int remaining;
		int cadence;
		long nextTick;
	}

	private static boolean scheduled;
	private static long nextSceneTick = Long.MIN_VALUE;
	private static final Deque<PendingSound> pending = new ArrayDeque<>();
	private static FootstepBurst activeBurst;

	private AudioDirector() {
	}

	public static void initialize(MinecraftServer server) {
		if (scheduled) {
			return;
		}
		if (!ConfigManager.get().audio) {
			return; // Simulated sounds disabled (§12): permanent silence.
		}
		ServerLevel overworld = server.overworld();
		nextSceneTick = (overworld == null ? 0 : overworld.getGameTime()) + randomQuietGap();
		ServerTickEvents.END_SERVER_TICK.register(AudioDirector::tick);
		scheduled = true;
		TheUnseenPlayer.LOGGER.debug("[The Unseen Player] Audio director online (§9).");
	}

	private static long randomQuietGap() {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		double factor = ConfigManager.get().gapFactor();
		if (rng.nextDouble() < LONG_SILENCE_CHANCE) {
			return (long) (rng.nextLong(MIN_LONG_QUIET_TICKS, MAX_LONG_QUIET_TICKS) * factor);
		}
		return (long) (rng.nextLong(MIN_QUIET_TICKS, MAX_QUIET_TICKS) * factor);
	}

	private static void tick(MinecraftServer server) {
		// Hot path (runs every server tick): the fully-idle gate below
		// avoids the player-list touch on the vast majority of ticks.
		// Optimization (post-Phase 9).
		ServerLevel level = server.overworld();
		if (level == null) {
			return;
		}
		long now = level.getGameTime();
		if (activeBurst == null && pending.isEmpty() && now < nextSceneTick) {
			return; // Fully idle: nothing owed, no scene due.
		}
		if (level.players().isEmpty()) {
			return;
		}
		if (runFootstepBurst(level, now)) {
			return; // A scene is in progress: never overlap scenes (§9).
		}
		while (!pending.isEmpty() && pending.peek().tick() <= now) {
			PendingSound sound = pending.poll();
			if (sound.guard().test(level, sound.pos())) {
				sound.action().accept(level, sound.pos());
			} else {
				// Approached (or otherwise interrupted): the rest dies with
				// it — abrupt silence is part of the design (§9).
				pending.clear();
			}
		}
		if (now < nextSceneTick || !pending.isEmpty()) {
			return;
		}
		nextSceneTick = now + randomQuietGap();
		scheduleScene(level, now);
	}

	private static void scheduleScene(ServerLevel level, long now) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		BlockPos origin = pickOrigin(level);
		if (origin == null) {
			return; // No plausible spot this tick — silent instead of forced.
		}
		int roll = rng.nextInt(10);
		if (roll < 5) {
			scheduleFootsteps(level, now, origin);
		} else if (roll < 7) {
			scheduleMining(level, now, origin);
		} else if (roll < 8) {
			pending.add(new PendingSound(now + rng.nextInt(20, 60), origin, (lvl, pos) ->
					PositionalSoundManager.placement(lvl, pos), AudioDirector::farEnough));
		} else {
			long tick = now + rng.nextInt(20, 80);
			pending.add(new PendingSound(tick, origin, (lvl, pos) ->
					PositionalSoundManager.playAt(lvl, pos, SoundEvents.WOODEN_DOOR_OPEN, 0.8f,
							0.9f + lvl.getRandom().nextFloat() * 0.15f), AudioDirector::farEnough));
		}
	}

	/** A loaded, solid-surface position at a believable distance (§9). */
	private static BlockPos pickOrigin(ServerLevel level) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		var players = level.players();
		if (players.isEmpty()) {
			return null;
		}
		var listener = players.get(rng.nextInt(players.size()));
		double angle = rng.nextDouble() * Math.PI * 2;
		double distance = MIN_DISTANCE + rng.nextInt(MAX_DISTANCE - MIN_DISTANCE + 1);
		int x = (int) Math.round(listener.getX() + Math.cos(angle) * distance);
		int z = (int) Math.round(listener.getZ() + Math.sin(angle) * distance);
		if (!level.hasChunk(x >> 4, z >> 4)) {
			return null;
		}
		int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
		BlockPos surface = new BlockPos(x, y - 1, z);
		if (y <= level.getMinY() + 1 || level.getBlockState(surface).isAir()) {
			return null;
		}
		return surface;
	}

	/**
	 * A walking burst (§9): 6-20 steps at a human walking cadence, drifting
	 * in one direction. Each step re-surfaces via the heightmap, so the path
	 * follows terrain instead of cutting through hills.
	 */
	private static void scheduleFootsteps(ServerLevel level, long now, BlockPos origin) {
		FootstepBurst burst = new FootstepBurst();
		burst.cursor = origin.above();
		burst.direction = Direction.Plane.HORIZONTAL.getRandomDirection(level.getRandom());
		burst.remaining = 6 + ThreadLocalRandom.current().nextInt(15);
		burst.cadence = 6 + ThreadLocalRandom.current().nextInt(2); // ~0.3s per step
		burst.nextTick = now;
		activeBurst = burst;
	}

	private static boolean runFootstepBurst(ServerLevel level, long now) {
		FootstepBurst burst = activeBurst;
		if (burst == null) {
			return false;
		}
		if (now < burst.nextTick) {
			return true;
		}
		if (burst.remaining <= 0 || !farEnough(level, burst.cursor)
				|| !level.hasChunk(burst.cursor.getX() >> 4, burst.cursor.getZ() >> 4)) {
			activeBurst = null; // Abrupt silence (§9).
			return false;
		}
		PositionalSoundManager.footstep(level, burst.cursor.below());
		burst.remaining--;
		burst.nextTick = now + burst.cadence + level.getRandom().nextInt(2);
		BlockPos next = burst.cursor.relative(burst.direction);
		if (level.hasChunk(next.getX() >> 4, next.getZ() >> 4)) {
			int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, next.getX(), next.getZ());
			burst.cursor = new BlockPos(next.getX(), surfaceY, next.getZ());
		}
		return true;
	}

	/**
	 * A short mining rhythm (§9): regular hits on one block, then the break
	 * sound — unless someone walks up close first, in which case the rest
	 * of the schedule is dropped and only silence answers.
	 */
	private static void scheduleMining(ServerLevel level, long now, BlockPos origin) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		int hits = 4 + rng.nextInt(9);
		long cadence = 10 + rng.nextInt(5);
		for (int i = 0; i < hits; i++) {
			long tick = now + i * cadence + rng.nextInt(3);
			boolean last = i == hits - 1;
			pending.add(new PendingSound(tick, origin, last
					? (lvl, pos) -> {
						PositionalSoundManager.miningHit(lvl, pos);
						PositionalSoundManager.miningBreak(lvl, pos);
					}
					: (lvl, pos) -> PositionalSoundManager.miningHit(lvl, pos),
					AudioDirector::farEnough));
		}
	}

	private static boolean farEnough(ServerLevel level, BlockPos pos) {
		for (var player : level.players()) {
			if (player.distanceToSqr(pos.getX(), pos.getY(), pos.getZ()) < APPROACH_ABORT_SQ) {
				return false;
			}
		}
		return true;
	}
}
