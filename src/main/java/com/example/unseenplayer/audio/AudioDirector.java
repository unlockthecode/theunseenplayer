package com.example.unseenplayer.audio;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.TrappedChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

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
 * or turns to look at them.
 *
 * Scenes are ANCHORED TO REAL WORLD OBJECTS wherever one exists in the
 * band behind the listener (§22 noticeability pass): a wooden door actually
 * opens — its real sound at its real hinge — and sometimes stays open as a
 * findable trace; a chest or barrel is rummaged at its own position; a
 * torch or lantern is snuffed out and drops where it hung; a mining rhythm
 * lands on real ground and finishes by breaking the block it hammered,
 * leaving a fresh hole; footstep bursts pursue the listener, re-aiming as
 * the listener moves, and cut out just short of them. With no real object
 * nearby a scene plays as phantom audio instead. Every interaction is a
 * plain block/sound operation with no entity: the presence itself is never
 * rendered, and no scene ever fires while a listener is looking at it
 * (§2 "never visible" — the act is never witnessed, only its result).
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
	 * Approach bursts (§9): most footstep bursts walk AT the listener,
	 * re-aiming as the listener moves, and cut out just short of them —
	 * footsteps that close in behind you and then stop.
	 */
	private static final double FOLLOW_CHANCE = 0.60;
	private static final int FOLLOW_STOP_DISTANCE = 9;
	/**
	 * Anchored scenes (§22): how hard the director looks for a real door /
	 * container / light behind the listener before falling back to phantom
	 * audio. Each sample is a legal scene origin; the object must sit
	 * within {@link #ANCHOR_RADIUS} blocks of one of them.
	 */
	private static final int ANCHOR_SEARCH_SAMPLES = 8;
	private static final int ANCHOR_RADIUS = 3;
	/** A door opened out of sight sometimes stays open — a findable trace. */
	private static final double DOOR_STAY_OPEN_CHANCE = 0.30;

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
		/** True when this burst re-aims at the listener every step (§9). */
		boolean follow;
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
		int roll = rng.nextInt(12);
		String kind;
		if (roll < 5) {
			kind = "footsteps";
		} else if (roll < 7) {
			kind = "mining";
		} else if (roll == 7) {
			kind = "torch";
		} else if (roll == 8) {
			kind = "door";
		} else if (roll == 9) {
			kind = "chest";
		} else if (roll == 10) {
			kind = "placement";
		} else {
			kind = "grunt";
		}
		BlockPos where = scheduleKind(level, now, kind);
		if (where == null && !kind.equals("footsteps")) {
			// No real door/chest/light in the band (or no legal origin):
			// fall back to walking sounds rather than dropping the scene.
			com.example.unseenplayer.debug.DebugLogger.event(
					"scene re-rolled: no anchor for " + kind);
			kind = "footsteps";
			where = scheduleFootsteps(level, now, pickOrigin(level));
		}
		if (where == null) {
			return; // Nothing legal this tick — stay silent instead of forced.
		}
		// §13 diagnostics: scenes are loggable decisions, never player-facing.
		com.example.unseenplayer.debug.DebugLogger.event(
				"scene scheduled: " + kind + " at " + where.toShortString()
						+ (clusterRemaining > 0 ? " (cluster, " + clusterRemaining + " left)" : ""));
	}

	/**
	 * Runs one kind of scene. Returns the scene's world position, or null
	 * when the kind needs an anchor that nothing nearby satisfies (a real
	 * door / container / light) — the caller decides whether to re-roll or
	 * stay silent.
	 */
	private static BlockPos scheduleKind(ServerLevel level, long now, String kind) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		switch (kind) {
			case "footsteps" -> {
				return scheduleFootsteps(level, now, pickOrigin(level));
			}
			case "mining" -> {
				BlockPos origin = pickOrigin(level);
				return origin == null ? null : scheduleMining(level, now, origin);
			}
			case "placement" -> {
				BlockPos origin = pickOrigin(level);
				if (origin == null) {
					return null;
				}
				pending.add(new PendingSound(now + rng.nextInt(20, 60), origin, (lvl, pos) ->
						PositionalSoundManager.placement(lvl, pos), AudioDirector::farEnough));
				return origin;
			}
			case "door" -> {
				BlockPos door = findAnchor(level, AudioDirector::isClosedHandDoor);
				return door == null ? null : scheduleDoor(level, now, door);
			}
			case "chest" -> {
				BlockPos chest = findAnchor(level, AudioDirector::isRummageableContainer);
				return chest == null ? null : scheduleChest(level, now, chest);
			}
			case "torch" -> {
				BlockPos light = findAnchor(level, AudioDirector::isSnuffableLight);
				return light == null ? null : scheduleTorch(level, now, light);
			}
			case "grunt" -> {
				BlockPos origin = pickOrigin(level);
				if (origin == null) {
					return null;
				}
				pending.add(new PendingSound(now + rng.nextInt(10, 40), origin, (lvl, pos) ->
						PositionalSoundManager.playAt(lvl, pos, SoundEvents.GENERIC_SMALL_FALL, 0.7f,
								0.85f + lvl.getRandom().nextFloat() * 0.2f), AudioDirector::farEnough));
				return origin;
			}
			default -> {
				return null;
			}
		}
	}

	/**
	 * Finds a real object to interact with (§22): samples legal scene
	 * origins behind the listener and looks for a matching block within
	 * {@link #ANCHOR_RADIUS} blocks of each. Returns the object's position.
	 */
	private static BlockPos findAnchor(ServerLevel level, Predicate<BlockState> match) {
		for (int i = 0; i < ANCHOR_SEARCH_SAMPLES; i++) {
			BlockPos candidate = pickOrigin(level);
			if (candidate == null) {
				continue;
			}
			for (BlockPos p : BlockPos.betweenClosed(
					candidate.offset(-ANCHOR_RADIUS, -ANCHOR_RADIUS, -ANCHOR_RADIUS),
					candidate.offset(ANCHOR_RADIUS, ANCHOR_RADIUS, ANCHOR_RADIUS))) {
				if (match.test(level.getBlockState(p))) {
					return p.immutable();
				}
			}
		}
		return null;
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
	 * A walking burst (§9): 6-20 steps at a human walking cadence. Each
	 * step re-surfaces via the heightmap, so the path follows terrain
	 * instead of cutting through hills. Following bursts re-aim AT the
	 * listener EVERY step — they track you as you move — and cut to
	 * nothing just short of them.
	 */
	private static BlockPos scheduleFootsteps(ServerLevel level, long now, BlockPos origin) {
		if (origin == null) {
			return null;
		}
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		FootstepBurst burst = new FootstepBurst();
		burst.cursor = origin.above();
		burst.direction = Direction.Plane.HORIZONTAL.getRandomDirection(level.getRandom());
		int steps = 6 + rng.nextInt(15);
		ServerPlayer nearest = nearestListener(level, origin);
		if (nearest != null && rng.nextDouble() < FOLLOW_CHANCE) {
			double dist = Math.sqrt(nearest.distanceToSqr(
					origin.getX(), origin.getY(), origin.getZ()));
			if (dist > FOLLOW_STOP_DISTANCE + 2) {
				// Aim at the listener and keep re-aiming as they move (§9).
				// The farEnough guard still cuts the walk dead if they turn
				// and LOOK.
				burst.follow = true;
				burst.direction = Direction.getNearest(
						nearest.getBlockX() - origin.getX(), 0,
						nearest.getBlockZ() - origin.getZ(), Direction.NORTH);
				steps = 4 + rng.nextInt(Math.max(2, (int) dist - FOLLOW_STOP_DISTANCE));
			}
		}
		burst.remaining = steps;
		burst.cadence = 6 + rng.nextInt(2); // ~0.3s per step
		burst.nextTick = now;
		activeBurst = burst;
		return origin;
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
	 * A real chest or barrel rummaged just out of sight (§9, §22): its own
	 * lid opens at its own position, it is worked for a couple of seconds,
	 * then the lid closes. In a base this reads as an intrusion; in the
	 * wild, as a stranger's cache. The container's contents are never
	 * touched (§2) — the sound comes from the real block you own.
	 */
	private static BlockPos scheduleChest(ServerLevel level, long now, BlockPos chestPos) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		boolean barrel = level.getBlockState(chestPos).getBlock() instanceof BarrelBlock;
		pending.add(new PendingSound(now + rng.nextInt(10, 40), chestPos, (lvl, pos) ->
				PositionalSoundManager.playAt(lvl, pos,
						barrel ? SoundEvents.BARREL_OPEN : SoundEvents.CHEST_OPEN, 0.8f,
						0.95f + lvl.getRandom().nextFloat() * 0.1f),
				AudioDirector::farEnough));
		pending.add(new PendingSound(now + rng.nextInt(80, 160), chestPos, (lvl, pos) ->
				PositionalSoundManager.playAt(lvl, pos,
						barrel ? SoundEvents.BARREL_CLOSE : SoundEvents.CHEST_CLOSE, 0.8f,
						0.95f + lvl.getRandom().nextFloat() * 0.1f),
				AudioDirector::farEnough));
		return chestPos;
	}

	/**
	 * A real wooden door opens out of sight (§22): the actual door block
	 * flips via vanilla's own toggle — its real sound, at its real hinge —
	 * and closes itself a few seconds later. Sometimes it stays open: a
	 * door you closed, found open, hours later. If anyone turns to look
	 * before it fires, nothing happens; if someone is watching when it
	 * closes, it closes without a sound.
	 */
	private static BlockPos scheduleDoor(ServerLevel level, long now, BlockPos doorPos) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		boolean stayOpen = rng.nextDouble() < DOOR_STAY_OPEN_CHANCE;
		pending.add(new PendingSound(now + rng.nextInt(20, 80), doorPos, (lvl, pos) -> {
			openDoor(lvl, pos);
			if (!stayOpen) {
				// Self-revert. The guard is intentionally pass-through: an
				// open door left mid-room is a lingering manifestation, so
				// it always closes — quietly if someone is watching.
				pending.add(new PendingSound(lvl.getGameTime() + rng.nextInt(60, 140), pos,
						AudioDirector::closeDoor, (l, p) -> true));
			}
		}, AudioDirector::farEnough));
		return doorPos;
	}

	/** The LOWER half position of the door at {@code pos}, or null. */
	private static BlockPos doorBasePos(ServerLevel level, BlockPos pos) {
		BlockState s = level.getBlockState(pos);
		if (s.getBlock() instanceof DoorBlock) {
			return s.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos;
		}
		BlockState below = level.getBlockState(pos.below());
		if (below.getBlock() instanceof DoorBlock) {
			return below.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER ? pos.below().below() : pos.below();
		}
		return null;
	}

	private static void openDoor(ServerLevel level, BlockPos pos) {
		BlockPos base = doorBasePos(level, pos);
		if (base == null) {
			return;
		}
		BlockState baseState = level.getBlockState(base);
		if (!(baseState.getBlock() instanceof DoorBlock door)) {
			return;
		}
		// Vanilla toggle: flips both halves and plays the door's own sound (§22).
		door.setOpen(null, level, baseState, base, true);
	}

	private static void closeDoor(ServerLevel level, BlockPos pos) {
		BlockPos base = doorBasePos(level, pos);
		if (base == null) {
			return;
		}
		BlockState baseState = level.getBlockState(base);
		if (!(baseState.getBlock() instanceof DoorBlock door)) {
			return;
		}
		if (farEnough(level, base)) {
			door.setOpen(null, level, baseState, base, false); // closes with its normal sound
			return;
		}
		// Someone is watching or standing right there: the door closes
		// silently — a raw setBlock bypasses the door's sound, and flag 10
		// leaves observers inert (§2 "no redstone interference").
		level.setBlock(base, baseState.setValue(DoorBlock.OPEN, false), 10);
		BlockPos upper = base.above();
		BlockState upperState = level.getBlockState(upper);
		if (upperState.getBlock() instanceof DoorBlock) {
			level.setBlock(upper, upperState.setValue(DoorBlock.OPEN, false), 10);
		}
	}

	/**
	 * A light snuffed out behind you (§22): the actual torch or lantern is
	 * extinguished at its real position — the fizz plays, the block drops
	 * where it hung, and the corner you lit an hour ago is dark. Redstone
	 * torches are never touched (§2).
	 */
	private static BlockPos scheduleTorch(ServerLevel level, long now, BlockPos lightPos) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		pending.add(new PendingSound(now + rng.nextInt(10, 60), lightPos, (lvl, pos) -> {
			PositionalSoundManager.playAt(lvl, pos, SoundEvents.FIRE_EXTINGUISH, 0.7f,
					0.9f + lvl.getRandom().nextFloat() * 0.2f);
			lvl.destroyBlock(pos, true); // drops the torch: a trace exactly where the light was
		}, AudioDirector::farEnough));
		return lightPos;
	}

	/** A closed wooden door nobody's machinery is holding shut (§2). */
	private static boolean isClosedHandDoor(BlockState s) {
		return s.getBlock() instanceof DoorBlock door
				&& door.type().canOpenByHand()
				&& !s.getValue(DoorBlock.POWERED)
				&& !s.getValue(DoorBlock.OPEN);
	}

	/** Chests and barrels; trapped chests excluded (their trigger is redstone, §2). */
	private static boolean isRummageableContainer(BlockState s) {
		Block b = s.getBlock();
		return (b instanceof ChestBlock || b instanceof BarrelBlock)
				&& !(b instanceof TrappedChestBlock);
	}

	/** Torches and lanterns; redstone variants are circuitry — off-limits (§2). */
	private static boolean isSnuffableLight(BlockState s) {
		Block b = s.getBlock();
		return (b instanceof TorchBlock || b instanceof LanternBlock)
				&& !(b instanceof RedstoneTorchBlock);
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
		if (burst.follow) {
			ServerPlayer target = nearestListener(level, burst.cursor);
			if (target == null) {
				activeBurst = null;
				return false;
			}
			double dx = target.getX() - (burst.cursor.getX() + 0.5);
			double dz = target.getZ() - (burst.cursor.getZ() + 0.5);
			if (dx * dx + dz * dz <= (FOLLOW_STOP_DISTANCE + 1.0) * (FOLLOW_STOP_DISTANCE + 1.0)) {
				activeBurst = null; // Arrived just short of the listener: cut to nothing (§9).
				com.example.unseenplayer.debug.DebugLogger.event(
						"following footsteps stopped just short of the listener ("
								+ burst.remaining + " steps left)");
				return false;
			}
			// Re-aim at the listener's CURRENT position with a wobble, so
			// the pursuit tracks movement without being laser-straight.
			double angle = Math.atan2(dz, dx) + (level.getRandom().nextDouble() - 0.5) * 0.7;
			burst.direction = Direction.getNearest(
					(int) Math.round(Math.cos(angle) * 100), 0,
					(int) Math.round(Math.sin(angle) * 100), Direction.NORTH);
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
	 * A short mining rhythm (§9, §22): regular hits on ONE real block,
	 * then the break sound — and if the block is plain natural ground,
	 * it is actually broken: a fresh hole in the terrain behind you with
	 * the block dropped in it. Someone walking up close first drops the
	 * whole schedule, and only silence answers.
	 */
	private static BlockPos scheduleMining(ServerLevel level, long now, BlockPos origin) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		boolean realBreak = canTakeBlock(level, origin);
		int hits = 4 + rng.nextInt(9);
		long cadence = 10 + rng.nextInt(5);
		for (int i = 0; i < hits; i++) {
			long tick = now + i * cadence + rng.nextInt(3);
			boolean last = i == hits - 1;
			pending.add(new PendingSound(tick, origin, last
					? (lvl, pos) -> {
						PositionalSoundManager.miningHit(lvl, pos);
						PositionalSoundManager.miningBreak(lvl, pos);
						if (realBreak) {
							lvl.destroyBlock(pos, true); // the heard mining leaves the hole it promised
						}
					}
					: (lvl, pos) -> PositionalSoundManager.miningHit(lvl, pos),
					AudioDirector::farEnough));
		}
		return origin;
	}

	/**
	 * Only untouched natural terrain gets broken by a mining scene (§22):
	 * base stone, dirt and sand. Placed blocks, containers, anything
	 * supporting something on top, and all machinery stay exactly where
	 * the player left them (§2).
	 */
	private static boolean canTakeBlock(ServerLevel level, BlockPos pos) {
		BlockState s = level.getBlockState(pos);
		if (s.getBlock() instanceof BaseEntityBlock || !s.isSolid()) {
			return false;
		}
		boolean natural = s.is(BlockTags.BASE_STONE_OVERWORLD)
				|| s.is(BlockTags.DIRT)
				|| s.is(BlockTags.SAND);
		if (!natural) {
			return false;
		}
		// Never undermine anything: only break free-standing terrain with
		// air above and solid ground beneath.
		return level.getBlockState(pos.above()).isAir() && !level.getBlockState(pos.below()).isAir();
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
	 * Anchored kinds (door/chest/torch) need a real object in the band;
	 * returns false when audio is disabled or nothing legal exists.
	 */
	public static boolean triggerScene(ServerLevel level, String kind) {
		if (!ConfigManager.get().audio) {
			return false; // Simulated sounds disabled (§12).
		}
		BlockPos where = scheduleKind(level, level.getGameTime(), kind);
		if (where == null) {
			return false;
		}
		com.example.unseenplayer.debug.DebugLogger.event(
				"debug scene triggered: " + kind + " at " + where.toShortString());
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
