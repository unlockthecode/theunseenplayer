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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.levelgen.Heightmap;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.config.ConfigManager;

/**
 * The presence's audible life (§9, §16).
 *
 * The soundscape runs on a tension curve: long randomized silences broken
 * occasionally by short CLUSTERS of scenes (§16 balance pass), so dread
 * builds in bursts rather than a uniform, learnable sprinkle — but nothing
 * can be predicted from rhythm (§2). A session opens with a settling-in
 * warm-up (§16 first-hour pass): activity arrives early — footsteps inside
 * the opening minute, traces within two — then the curve cools into the
 * long-silence dread of a long-established haunting. Scenes spawn mostly
 * BEHIND the listener,
 * just outside view, and cut to silence the instant anyone walks up close
 * or turns to look at them. Scenes are player-like: walking bursts on the
 * local surface material (sometimes closing in on the listener and cutting
 * out right behind them), a short mining rhythm that cuts off mid-swing,
 * a single door sound, an isolated block placement, a chest rummaged
 * through out of sight, a stumble just past the edge of view. Everything
 * is vanilla audio at a world position — the presence is never rendered (§2).
 */
public final class AudioDirector {
	/** Quiet gaps between scenes: 2.5-9 minutes — silence is common, not constant. */
	private static final int MIN_QUIET_TICKS = 20 * 60 * 5 / 2;
	private static final int MAX_QUIET_TICKS = 20 * 60 * 9;
	/**
	 * Settling-in warm-up (§16, first-hour pass): for roughly the first
	 * 40-60 minutes of a session the soundscape runs hotter — the first
	 * scene arrives inside the opening minute, gaps are cut to a fraction,
	 * clusters start more often — then it cools into the long-silence
	 * curve. Gaps stay random inside the window (§2).
	 */
	private static final double WARMUP_GAP_MULTIPLIER = 0.45;
	private static final double WARMUP_CLUSTER_BONUS = 0.25;
	/** First scene of a session: 20-60 s after load-in, before the curve. */
	private static final int ARRIVAL_MIN_TICKS = 20 * 20;
	private static final int ARRIVAL_MAX_TICKS = 20 * 60;
	/** Sometimes the silence stretches far beyond expectation (§9). */
	private static final double LONG_SILENCE_CHANCE = 0.15;
	private static final int MIN_LONG_QUIET_TICKS = 20 * 60 * 18;
	private static final int MAX_LONG_QUIET_TICKS = 20 * 60 * 35;
	/**
	 * Tension curve (§16, balance pass): scenes sometimes chain into a
	 * cluster — a follow-up scene 20-90 s after the previous one — so
	 * activity arrives in unsettling bursts rather than a uniform,
	 * learnable sprinkle. Chance and chain length scale with the intensity
	 * setting (§12) and stay randomized; nothing is predictable (§2).
	 */
	private static final int MIN_CLUSTER_GAP_TICKS = 20 * 20;
	private static final int MAX_CLUSTER_GAP_TICKS = 20 * 90;
	/**
	 * A scene never starts closer than this to a listener, and the band
	 * tops out close enough to hear clearly: proximity IS the scare (§9).
	 */
	private static final int MIN_DISTANCE = 8;
	private static final int MAX_DISTANCE = 18;
	/** A scene dies the moment someone gets this close (§9 "abrupt silence"). */
	private static final double APPROACH_ABORT_SQ = 7.5 * 7.5;
	/**
	 * A scene also dies the moment someone LOOKS at it (§2 "never visible",
	 * §9 "abrupt silence"): if a listener's gaze crosses the origin within
	 * this angle (and line of sight is clear), the scene cuts off.
	 */
	private static final double SEEN_DOT_THRESHOLD = Math.cos(Math.toRadians(30));
	private static final double SEEN_MAX_DISTANCE_SQ = 28.0 * 28.0;
	/**
	 * How often scenes spawn behind the listener instead of in a random
	 * direction: dread lives just outside your view (§9).
	 */
	private static final double BEHIND_BIAS_CHANCE = 0.75;
	private static final double BEHIND_HALF_ARC_RADIANS = Math.toRadians(55);
	/**
	 * Approach bursts (§9): some footstep bursts walk AT the listener and
	 * stop on their own just short of the abort radius — footsteps that
	 * close in behind you and then cut to nothing.
	 */
	private static final double FOLLOW_CHANCE = 0.40;
	private static final int FOLLOW_STOP_DISTANCE = 9;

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
	/** Follow-up scenes still owed by an active tension cluster (§16). */
	private static int clusterRemaining;
	/** Session warm-up window (§16): when it started and how long it runs. */
	private static long sessionStartWall;
	private static long warmupWindowMs;

	private AudioDirector() {
	}

	public static void initialize(MinecraftServer server) {
		if (!ConfigManager.get().audio) {
			return; // Simulated sounds disabled (§12): permanent silence.
		}
		if (!scheduled) {
			// The tick handler registers once per game launch; everything
			// else re-arms per server start below.
			ServerTickEvents.END_SERVER_TICK.register(AudioDirector::tick);
			scheduled = true;
		}
		// Re-arm for THIS world: game time resets in a fresh world, so a
		// schedule left over from a previous world would silently never
		// come due. Also drop any half-played scenes from the old world.
		pending.clear();
		activeBurst = null;
		clusterRemaining = 0;
		ServerLevel overworld = server.overworld();
		sessionStartWall = System.currentTimeMillis();
		warmupWindowMs = (40 + ThreadLocalRandom.current().nextInt(21)) * 60_000L; // 40-60 min (§16)
		// The arrival scene is not scaled by intensity: even a modest
		// setting deserves its first-unsettling-moment hook (§16).
		nextSceneTick = (overworld == null ? 0 : overworld.getGameTime())
				+ ThreadLocalRandom.current().nextLong(ARRIVAL_MIN_TICKS, ARRIVAL_MAX_TICKS);
		com.example.unseenplayer.debug.DebugLogger.event("audio director armed; first scene in "
				+ (nextSceneTick - (overworld == null ? 0 : overworld.getGameTime())) / 20 + "s");
		TheUnseenPlayer.LOGGER.debug("[The Unseen Player] Audio director online (§9).");
	}

	/** Settling-in warm-up (§16): true for roughly the session's first hour. */
	private static boolean isWarmup() {
		return System.currentTimeMillis() - sessionStartWall < warmupWindowMs;
	}

	private static long randomQuietGap() {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		double factor = ConfigManager.get().gapFactor();
		// Warm-up (§16): shorter gaps, and no forced long silences yet —
		// dread needs something to be quiet about first.
		boolean warmup = isWarmup();
		if (!warmup && rng.nextDouble() < LONG_SILENCE_CHANCE) {
			return (long) (rng.nextLong(MIN_LONG_QUIET_TICKS, MAX_LONG_QUIET_TICKS) * factor);
		}
		long gap = (long) (rng.nextLong(MIN_QUIET_TICKS, MAX_QUIET_TICKS) * factor);
		return warmup ? (long) (gap * WARMUP_GAP_MULTIPLIER) : gap;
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
				// Approached (or looked at): the rest dies with it —
				// abrupt silence is part of the design (§9).
				pending.clear();
				com.example.unseenplayer.debug.DebugLogger.event(
						"scene cut to silence: listener reached or saw " + sound.pos().toShortString());
			}
		}
		if (now < nextSceneTick || !pending.isEmpty()) {
			return;
		}
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		if (clusterRemaining > 0) {
			// Tension cluster (§16): the next scene is close on the heels
			// of this one. The gap stays random, so no rhythm emerges (§2).
			clusterRemaining--;
			nextSceneTick = now + (long) (rng.nextLong(MIN_CLUSTER_GAP_TICKS, MAX_CLUSTER_GAP_TICKS)
					* ConfigManager.get().gapFactor());
		} else {
			nextSceneTick = now + randomQuietGap();
			// Warm-up (§16): clusters start more often while the presence
			// is settling in — the first hour should hum with activity.
			double chance = ConfigManager.get().clusterChance()
					+ (isWarmup() ? WARMUP_CLUSTER_BONUS : 0.0);
			if (rng.nextDouble() < chance) {
				clusterRemaining = 1 + rng.nextInt(ConfigManager.get().clusterMaxLength());
			}
		}
		scheduleScene(level, now);
	}

	private static void scheduleScene(ServerLevel level, long now) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		BlockPos origin = pickOrigin(level);
		if (origin == null) {
			return; // No plausible spot this tick — silent instead of forced.
		}
		int roll = rng.nextInt(10);
		String kind;
		if (roll < 4) {
			kind = "footsteps";
			scheduleFootsteps(level, now, origin);
		} else if (roll < 6) {
			kind = "mining";
			scheduleMining(level, now, origin);
		} else if (roll < 7) {
			kind = "placement";
			pending.add(new PendingSound(now + rng.nextInt(20, 60), origin, (lvl, pos) ->
					PositionalSoundManager.placement(lvl, pos), AudioDirector::farEnough));
		} else if (roll < 8) {
			kind = "door";
			long tick = now + rng.nextInt(20, 80);
			pending.add(new PendingSound(tick, origin, (lvl, pos) ->
					PositionalSoundManager.playAt(lvl, pos, SoundEvents.WOODEN_DOOR_OPEN, 0.8f,
							0.9f + lvl.getRandom().nextFloat() * 0.15f), AudioDirector::farEnough));
		} else if (roll < 9) {
			kind = "chest";
			scheduleChest(level, now, origin);
		} else {
			kind = "grunt";
			pending.add(new PendingSound(now + rng.nextInt(10, 40), origin, (lvl, pos) ->
					PositionalSoundManager.playAt(lvl, pos, SoundEvents.GENERIC_SMALL_FALL, 0.7f,
							0.85f + lvl.getRandom().nextFloat() * 0.2f), AudioDirector::farEnough));
		}
		// §13 diagnostics: scenes are loggable decisions, never player-facing.
		com.example.unseenplayer.debug.DebugLogger.event(
				"scene scheduled: " + kind + " at " + origin.toShortString()
						+ (clusterRemaining > 0 ? " (cluster, " + clusterRemaining + " left)" : ""));
	}

	/**
	 * A loaded, solid-surface position at a believable distance (§9).
	 * Usually just BEHIND the listener — the direction you cannot check
	 * without turning around — because dread lives outside your view (§9).
	 */
	private static BlockPos pickOrigin(ServerLevel level) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		var players = level.players();
		if (players.isEmpty()) {
			return null;
		}
		var listener = players.get(rng.nextInt(players.size()));
		double angle;
		if (rng.nextDouble() < BEHIND_BIAS_CHANCE) {
			// Listener look vector in the XZ plane is (-sin(yaw), cos(yaw));
			// the behind direction (cos a, sin a) therefore has
			// a = atan2(-cos(yaw), sin(yaw)). Wobble within an arc so the
			// exact bearing is never learnable (§2).
			double yaw = Math.toRadians(listener.getYRot());
			double behind = Math.atan2(-Math.cos(yaw), Math.sin(yaw));
			angle = behind + (rng.nextDouble() - 0.5) * 2 * BEHIND_HALF_ARC_RADIANS;
		} else {
			angle = rng.nextDouble() * Math.PI * 2;
		}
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
	 * follows terrain instead of cutting through hills. Sometimes the burst
	 * walks AT the listener and stops on its own just short of them —
	 * footsteps that close in behind you and cut to nothing.
	 */
	private static void scheduleFootsteps(ServerLevel level, long now, BlockPos origin) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		FootstepBurst burst = new FootstepBurst();
		burst.cursor = origin.above();
		burst.direction = Direction.Plane.HORIZONTAL.getRandomDirection(level.getRandom());
		int steps = 6 + rng.nextInt(15);
		ServerPlayer nearest = nearestListener(level, origin);
		if (nearest != null && rng.nextDouble() < FOLLOW_CHANCE) {
			double dist = Math.sqrt(nearest.distanceToSqr(
					origin.getX(), origin.getY(), origin.getZ()));
			if (dist > FOLLOW_STOP_DISTANCE + 3) {
				// Aim at the listener, walking the surface (§9). The guard
				// below still cuts the walk dead if they turn and LOOK.
				burst.direction = Direction.getNearest(
						nearest.getBlockX() - origin.getX(), 0,
						nearest.getBlockZ() - origin.getZ(), Direction.NORTH);
				steps = Math.max(2, Math.min(10, (int) dist - FOLLOW_STOP_DISTANCE));
			}
		}
		burst.remaining = steps;
		burst.cadence = 6 + rng.nextInt(2); // ~0.3s per step
		burst.nextTick = now;
		activeBurst = burst;
	}

	/** Nearest listener to a position, or null when nobody is around. */
	private static ServerPlayer nearestListener(ServerLevel level, BlockPos pos) {
		ServerPlayer nearest = null;
		double best = Double.MAX_VALUE;
		for (ServerPlayer player : level.players()) {
			double d = player.distanceToSqr(pos.getX(), pos.getY(), pos.getZ());
			if (d < best) {
				best = d;
				nearest = player;
			}
		}
		return nearest;
	}

	/**
	 * Someone rummaging just out of sight (§9): a chest opens, is worked
	 * for a couple of seconds, then closes. In a base this reads as an
	 * intrusion; in the wild, as a stranger's cache.
	 */
	private static void scheduleChest(ServerLevel level, long now, BlockPos origin) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		pending.add(new PendingSound(now + rng.nextInt(10, 40), origin, (lvl, pos) ->
				PositionalSoundManager.playAt(lvl, pos, SoundEvents.CHEST_OPEN, 0.7f, 1.0f),
				AudioDirector::farEnough));
		pending.add(new PendingSound(now + rng.nextInt(80, 160), origin, (lvl, pos) ->
				PositionalSoundManager.playAt(lvl, pos, SoundEvents.CHEST_CLOSE, 0.7f, 1.0f),
				AudioDirector::farEnough));
	}

	private static boolean runFootstepBurst(ServerLevel level, long now) {
		FootstepBurst burst = activeBurst;
		if (burst == null) {
			return false;
		}
		if (now < burst.nextTick) {
			return true;
		}
		if (burst.remaining <= 0 || !level.hasChunk(burst.cursor.getX() >> 4, burst.cursor.getZ() >> 4)) {
			activeBurst = null; // Finished, or walked out of loaded ground.
			return false;
		}
		if (!farEnough(level, burst.cursor)) {
			activeBurst = null; // Abrupt silence (§9).
			com.example.unseenplayer.debug.DebugLogger.event(
					"footstep burst cut short by a listener (" + burst.remaining + " steps left)");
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

	/**
	 * Scene guard (§9 "abrupt silence", §2 "never visible"): the scene dies
	 * if anyone walks up close OR turns and looks straight at the origin
	 * (within the gaze cone, unobstructed line of sight). Turning around
	 * and finding silence is the mod's signature scare; the player never
	 * catches anything, because there is nothing there to catch.
	 */
	private static boolean farEnough(ServerLevel level, BlockPos pos) {
		for (var player : level.players()) {
			if (player.distanceToSqr(pos.getX(), pos.getY(), pos.getZ()) < APPROACH_ABORT_SQ) {
				return false;
			}
			if (isLookingAt(level, player, pos)) {
				return false;
			}
		}
		return true;
	}

	/** True when {@code player} is gazing at {@code pos} with clear line of sight. */
	private static boolean isLookingAt(ServerLevel level, ServerPlayer player,
			BlockPos pos) {
		net.minecraft.world.phys.Vec3 eye = player.getEyePosition();
		double dx = pos.getX() + 0.5 - eye.x;
		double dy = pos.getY() + 0.5 - eye.y;
		double dz = pos.getZ() + 0.5 - eye.z;
		double distSq = dx * dx + dy * dy + dz * dz;
		if (distSq > SEEN_MAX_DISTANCE_SQ || distSq < 1.0e-4) {
			return distSq <= 1.0e-4; // Overlapping the spot counts as seen.
		}
		double dist = Math.sqrt(distSq);
		net.minecraft.world.phys.Vec3 look = player.getViewVector(1.0F);
		double dot = (dx * look.x + dy * look.y + dz * look.z) / dist;
		if (dot < SEEN_DOT_THRESHOLD) {
			return false; // Outside the gaze cone.
		}
		var hit = level.clip(new net.minecraft.world.level.ClipContext(
				eye, new net.minecraft.world.phys.Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5),
				net.minecraft.world.level.ClipContext.Block.COLLIDER,
				net.minecraft.world.level.ClipContext.Fluid.NONE, player));
		return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS;
	}

	// -- §13 debug tooling (operator commands; never runs on its own) ------

	/**
	 * Forces one scene right now, for playtests and demo footage (§13).
	 * Returns false when audio is disabled or no plausible origin exists.
	 */
	public static boolean triggerScene(ServerLevel level, String kind) {
		if (!ConfigManager.get().audio) {
			return false; // Simulated sounds disabled (§12).
		}
		long now = level.getGameTime();
		BlockPos origin = pickOrigin(level);
		if (origin == null) {
			return false;
		}
		switch (kind) {
			case "footsteps" -> scheduleFootsteps(level, now, origin);
			case "mining" -> scheduleMining(level, now, origin);
			case "placement" -> pending.add(new PendingSound(now, origin, (lvl, pos) ->
					PositionalSoundManager.placement(lvl, pos), AudioDirector::farEnough));
			case "door" -> pending.add(new PendingSound(now, origin, (lvl, pos) ->
					PositionalSoundManager.playAt(lvl, pos, SoundEvents.WOODEN_DOOR_OPEN, 0.8f, 1.0f),
					AudioDirector::farEnough));
			case "chest" -> scheduleChest(level, now, origin);
			case "grunt" -> pending.add(new PendingSound(now, origin, (lvl, pos) ->
					PositionalSoundManager.playAt(lvl, pos, SoundEvents.GENERIC_SMALL_FALL, 0.7f, 1.0f),
					AudioDirector::farEnough));
			default -> {
				return false;
			}
		}
		com.example.unseenplayer.debug.DebugLogger.event(
				"debug scene triggered: " + kind + " at " + origin.toShortString());
		return true;
	}

	/**
	 * A scripted scare sequence for testing and demos (§13): approaching
	 * footsteps, a mining burst, a chest, a forced world trace, and a
	 * stumble — spread over roughly one to two minutes.
	 */
	public static boolean queueSequence(ServerLevel level) {
		if (!ConfigManager.get().audio) {
			return false;
		}
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		long now = level.getGameTime();
		pending.clear();
		activeBurst = null;
		if (!triggerScene(level, "footsteps")) {
			return false;
		}
		pending.add(new PendingSound(now + rng.nextInt(200, 400), BlockPos.ZERO, (lvl, pos) ->
				triggerScene(lvl, "mining"), (lvl, pos) -> true));
		pending.add(new PendingSound(now + rng.nextInt(500, 800), BlockPos.ZERO, (lvl, pos) ->
				triggerScene(lvl, "chest"), (lvl, pos) -> true));
		pending.add(new PendingSound(now + rng.nextInt(900, 1400), BlockPos.ZERO, (lvl, pos) ->
				com.example.unseenplayer.event.EventEngine.triggerEvent(lvl, null), (lvl, pos) -> true));
		pending.add(new PendingSound(now + rng.nextInt(1600, 2200), BlockPos.ZERO, (lvl, pos) ->
				triggerScene(lvl, "grunt"), (lvl, pos) -> true));
		nextSceneTick = now + 20 * 150; // the natural curve resumes after the script
		com.example.unseenplayer.debug.DebugLogger.event("debug sequence queued (5 beats, ~1-2 min)");
		return true;
	}

	/** §13: clear every scheduled scene and reset to a quiet gap. */
	public static void silence(ServerLevel level) {
		pending.clear();
		activeBurst = null;
		clusterRemaining = 0;
		nextSceneTick = level.getGameTime() + randomQuietGap();
		com.example.unseenplayer.debug.DebugLogger.event("debug silence: all scenes cleared");
	}

	/** §13: one-line scheduler snapshot for /unseen status. */
	public static String statusLine(ServerLevel level) {
		long now = level.getGameTime();
		long in = nextSceneTick == Long.MIN_VALUE ? -1 : Math.max(0, nextSceneTick - now) / 20;
		long warmupLeft = Math.max(0, warmupWindowMs - (System.currentTimeMillis() - sessionStartWall)) / 60_000;
		return "next scene in " + in + "s, pending " + pending.size()
				+ (activeBurst != null ? " + live footstep burst" : "")
				+ ", cluster follow-ups " + clusterRemaining
				+ ", warm-up " + (isWarmup() ? warmupLeft + " min left" : "over");
	}
}
