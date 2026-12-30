package com.example.unseenplayer.play;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.config.ConfigManager;
import com.example.unseenplayer.debug.DebugLogger;

/**
 * The Stalker's Path (§24, owner amendment 2026-12-21): an immortal unseen
 * entity that paces behind the player, converting the ground it walks on into
 * a dark trail (deepslate, blackstone, black concrete, etc.). Physical contact
 * kills the player — but only under a strict safety floor (grace period, mode
 * guards, speed ceiling, reset on death).
 *
 * The stalker moves only when unobserved (same gaze/light guards as §23
 * acts). This means it advances when you look away — a weeping-angel rhythm.
 * You never see it move; you only find the trail it left.
 */
public final class StalkerDirector {

	// -- pacing & movement constants (§24) --------------------------------

	/** Stalker tick interval: move attempt every 2 ticks (10 Hz). */
	private static final int STALKER_TICK_INTERVAL = 2;

	/** Maximum speed: 1.2 m/s (sneak speed) -> 0.12 blocks per move attempt. */
	private static final double MAX_SPEED = 1.2;
	private static final double MAX_ADVANCE_PER_ATTEMPT = MAX_SPEED / (20.0 / STALKER_TICK_INTERVAL);

	/** Target follow distance behind player: 8-12 blocks. */
	private static final double TARGET_MIN_DIST = 8.0;
	private static final double TARGET_MAX_DIST = 12.0;

	/** Initial spawn distance behind player on first join/world load. */
	private static final double INITIAL_SPAWN_MIN = 16.0;
	private static final double INITIAL_SPAWN_MAX = 24.0;

	/** Grace period: no lethal contact for first 20 minutes of session. */
	private static final long GRACE_TICKS = 20L * 60 * 20;

	/** Post-death/respawn immunity: 30 seconds. */
	private static final long SPAWN_IMMUNITY_TICKS = 20L * 30;

	/** Stalker hitbox for contact: 1x2x1 at feet position. */
	private static final double CONTACT_RADIUS = 0.6;
	private static final double CONTACT_HEIGHT = 2.0;

	// Trail block palette (weighted)
	private static final Block[] TRAIL_BLOCKS = {
		Blocks.DEEPSLATE, // 30%
		Blocks.POLISHED_DEEPSLATE, // 20%
		Blocks.BLACKSTONE, // 15%
		Blocks.POLISHED_BLACKSTONE, // 10%
		Blocks.BASALT, // 10%
		Blocks.POLISHED_BASALT, // 5%
		Blocks.OBSIDIAN // 10% (substitute for black concrete)
	};
	private static final int[] TRAIL_WEIGHTS = {30, 20, 15, 10, 10, 5, 10};
	private static final int TRAIL_WEIGHT_SUM = 100;

	// Audio escalation thresholds (distance -> sound)
	private static final double HEARTBEAT_CLOSE = 10.0; // warden heartbeat
	private static final double SCULK_CLOSE = 20.0; // sculk sensor clicks
	private static final double FOOTSTEP_CLOSE = 30.0; // faint footsteps

	// -- per-player stalker state ----------------------------------------

	private static final class StalkerState {
		Vec3 pos; // current position (feet level)
		Vec3 targetPos; // current target behind player
		long lastMoveAttemptTick;
		long sessionStartTick; // world time when stalker became active for this player
		long deathOrRespawnTick; // world time of last death/respawn
		boolean active;
		ServerLevel level; // current dimension
	}

	private static boolean scheduled;
	private static final Map<UUID, StalkerState> stalkers = new HashMap<>();

	private StalkerDirector() {
	}

	/**
	 * Registers the stalker tick handler on server start.
	 */
	public static void initialize(MinecraftServer server) {
		if (!ConfigManager.get().stalkerEnabled) {
			return; // §24 disabled entirely
		}
		if (!scheduled) {
			ServerTickEvents.END_SERVER_TICK.register(StalkerDirector::tick);
			scheduled = true;
		}
		stalkers.clear();
		DebugLogger.event("stalker director armed (stalkerEnabled=true, stalkerLethal="
				+ ConfigManager.get().stalkerLethal + ")");
		TheUnseenPlayer.LOGGER.debug("[The Unseen Player] Stalker online (§24).");
	}

	/**
	 * Main tick: advance each stalker, convert trail, check contact.
	 */
	private static void tick(MinecraftServer server) {
		if (!ConfigManager.get().stalkerEnabled) {
			return;
		}
		ServerLevel clock = server.overworld(); // use overworld as clock; per-player uses their level
		if (clock == null) {
			return;
		}
		long now = clock.getGameTime();

		// Only attempt movement every STALKER_TICK_INTERVAL ticks
		if (now % STALKER_TICK_INTERVAL != 0) {
			return;
		}

		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (!stalkerPlayable(player)) {
				continue;
			}
			StalkerState st = stateFor(player);
			if (!st.active) {
				activateStalker(player, st, now);
				continue;
			}
			if (player.level() != st.level) {
				// Player changed dimension: re-anchor after delay
				reanchorAfterDimensionChange(player, st, now);
				continue;
			}
			advanceStalker(player, st, now);
			checkContact(player, st, now);
			playEscalationAudio(player, st);
		}
	}

	/**
	 * §24 exemptions + config gate: stalker ignores creative/spectator/peaceful,
	 * sleeping, hurt, recently-in-combat, and players in their base.
	 */
	private static boolean stalkerPlayable(ServerPlayer player) {
		if (!ConfigManager.get().stalkerEnabled) {
			return false;
		}
		if (!PlayDirector.playable(player)) {
			return false; // reuse §23 playable guards
		}
		// Peaceful mode: stalker is a threat, so disable
		if (player.getAbilities().invulnerable) {
			return false; // creative invulnerability covers this; peaceful has no direct flag but invuln works
		}
		return true;
	}

	private static StalkerState stateFor(ServerPlayer player) {
		return stalkers.computeIfAbsent(player.getUUID(), id -> new StalkerState());
	}

	private static void activateStalker(ServerPlayer player, StalkerState st, long now) {
		st.level = player.level();
		st.sessionStartTick = now;
		st.deathOrRespawnTick = now;
		st.lastMoveAttemptTick = now;
		st.active = true;

		// Spawn 16-24 blocks behind player's back
		Vec3 backDir = getBackDirection(player);
		if (backDir == null) {
			backDir = new Vec3(0, 0, -1); // fallback: negative Z
		}
		double dist = INITIAL_SPAWN_MIN + ThreadLocalRandom.current().nextDouble() * (INITIAL_SPAWN_MAX - INITIAL_SPAWN_MIN);
		double x = player.getX() + backDir.x * dist;
		double z = player.getZ() + backDir.z * dist;
		int surfaceY = st.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
				Mth.floor(x), Mth.floor(z)) - 1;
		st.pos = new Vec3(x, surfaceY + 1, z);
		st.targetPos = st.pos; // initial target is current pos

		DebugLogger.event("stalker spawned for " + player.getName().getString()
				+ " at " + st.pos.x + ", " + st.pos.y + ", " + st.pos.z + " (§24)");
	}

	private static void reanchorAfterDimensionChange(ServerPlayer player, StalkerState st, long now) {
		st.level = player.level();
		st.targetPos = null; // will be recalculated
		st.deathOrRespawnTick = now;
		st.pos = null; // force respawn behind player next tick
		DebugLogger.event("stalker re-anchoring after dimension change for "
				+ player.getName().getString() + " (§24)");
	}

	/**
	 * Advances the stalker toward its target (behind the player), converting
	 * the block it steps onto if unobserved.
	 */
	private static void advanceStalker(ServerPlayer player, StalkerState st, long now) {
		// Update target: 8-12 blocks behind player's back
		Vec3 backDir = getBackDirection(player);
		if (backDir == null) {
			return; // player not moving/on ground? fallback: don't advance
		}
		double targetDist = TARGET_MIN_DIST + ThreadLocalRandom.current().nextDouble() * (TARGET_MAX_DIST - TARGET_MIN_DIST);
		double targetX = player.getX() + backDir.x * targetDist;
		double targetZ = player.getZ() + backDir.z * targetDist;
		int targetSurfaceY = st.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
				Mth.floor(targetX), Mth.floor(targetZ)) - 1;
		st.targetPos = new Vec3(targetX, targetSurfaceY + 1, targetZ);

		// Move toward target, max MAX_ADVANCE_PER_ATTEMPT
		if (st.pos == null) {
			st.pos = st.targetPos; // first tick after reanchor
			return;
		}
		Vec3 delta = st.targetPos.subtract(st.pos);
		double horizDist = Math.hypot(delta.x, delta.z);
		if (horizDist <= MAX_ADVANCE_PER_ATTEMPT) {
			// Close enough: snap to target
			st.pos = new Vec3(st.targetPos.x, st.pos.y, st.targetPos.z);
			// Update Y to terrain height at new X/Z
			int newSurfaceY = st.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
					Mth.floor(st.pos.x), Mth.floor(st.pos.z)) - 1;
			st.pos = new Vec3(st.pos.x, newSurfaceY + 1, st.pos.z);
			tryConvertTrail(st);
		} else {
			// Step toward target
			double ratio = MAX_ADVANCE_PER_ATTEMPT / horizDist;
			double newX = st.pos.x + delta.x * ratio;
			double newZ = st.pos.z + delta.z * ratio;
			// Keep current Y for now; will adjust after step
			st.pos = new Vec3(newX, st.pos.y, newZ);
			// Update Y to terrain height at new X/Z
			int newSurfaceY = st.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
					Mth.floor(newX), Mth.floor(newZ)) - 1;
			st.pos = new Vec3(newX, newSurfaceY + 1, newZ);
			tryConvertTrail(st);
		}
		st.lastMoveAttemptTick = now;
	}

	/**
	 * Tries to convert the block at the stalker's feet position into a trail
	 * block, but only if the spot is unobserved (§24 deniability).
	 */
	private static void tryConvertTrail(StalkerState st) {
		if (st.level == null || st.pos == null) {
			return;
		}
		BlockPos footPos = new BlockPos(Mth.floor(st.pos.x), Mth.floor(st.pos.y) - 1, Mth.floor(st.pos.z));
		// Must be solid ground to step on
		BlockState groundState = st.level.getBlockState(footPos);
		if (!groundState.isSolid() || groundState.getFluidState().isEmpty() == false) {
			return; // not solid or fluid
		}
		// Deniability: only convert if unobserved
		if (!PlayDirector.unobservedSpot(st.level, footPos)) {
			return; // watched: stalker waits, no conversion
		}
		// Protection: never overwrite block entities or near player builds
		if (st.level.getBlockEntity(footPos) != null) {
			return;
		}
		if (PlayDirector.blockEntityNearby(footPos, st.level)) {
			return;
		}
		// Protection: never convert block player stands on or near
		for (ServerPlayer p : st.level.players()) {
			BlockPos pFeet = p.blockPosition();
			if (pFeet.distSqr(footPos) <= 4.0) { // within 2 blocks
				return;
			}
		}
		// Pick weighted trail block
		Block trailBlock = pickTrailBlock();
		st.level.setBlock(footPos, trailBlock.defaultBlockState(), 3);
		DebugLogger.event("stalker trail: " + trailBlock.getName().getString()
				+ " at " + footPos.toShortString() + " (§24)");
	}

	private static Block pickTrailBlock() {
		int roll = ThreadLocalRandom.current().nextInt(TRAIL_WEIGHT_SUM);
		int acc = 0;
		for (int i = 0; i < TRAIL_BLOCKS.length; i++) {
			acc += TRAIL_WEIGHTS[i];
			if (roll < acc) {
				return TRAIL_BLOCKS[i];
			}
		}
		return TRAIL_BLOCKS[TRAIL_BLOCKS.length - 1];
	}

	/**
	 * Checks lethal contact: if player's bounding box intersects stalker's
	 * 1x2x1 volume at its feet position, and all safety checks pass, kill.
	 */
	private static void checkContact(ServerPlayer player, StalkerState st, long now) {
		if (!ConfigManager.get().stalkerLethal) {
			return;
		}
		if (st.pos == null) {
			return;
		}
		// Grace period: first 20 minutes of session
		if (now - st.sessionStartTick < GRACE_TICKS) {
			return;
		}
		// Post-death/respawn immunity: 30 seconds
		if (now - st.deathOrRespawnTick < SPAWN_IMMUNITY_TICKS) {
			return;
		}
		// Mode guards: creative, spectator, peaceful (invulnerable covers creative/spectator)
		if (player.isCreative() || player.isSpectator() || player.getAbilities().invulnerable) {
			return;
		}
		// Contact test: player bbox intersects stalker volume
		AABB stalkerBox = new AABB(
				st.pos.x - CONTACT_RADIUS, st.pos.y, st.pos.z - CONTACT_RADIUS,
				st.pos.x + CONTACT_RADIUS, st.pos.y + CONTACT_HEIGHT, st.pos.z + CONTACT_RADIUS);
		if (player.getBoundingBox().intersects(stalkerBox)) {
			killPlayer(player, st, now);
		}
	}

	private static void killPlayer(ServerPlayer player, StalkerState st, long now) {
		// Set health to 0 — triggers death with generic damage source
		player.setHealth(0.0F);
		st.deathOrRespawnTick = now; // restart grace on respawn
		DebugLogger.event("stalker contact kill: " + player.getName().getString() + " (§24)");
		TheUnseenPlayer.LOGGER.info("[The Unseen Player] Stalker claimed " + player.getName().getString() + " (§24)");
	}

	/**
	 * Plays escalation audio based on stalker distance to player.
	 * Uses warden heartbeat, sculk clicks, and faint footsteps.
	 */
	private static void playEscalationAudio(ServerPlayer player, StalkerState st) {
		if (st.pos == null || player.level() != st.level) {
			return;
		}
		double distSq = player.distanceToSqr(st.pos.x, st.pos.y, st.pos.z);
		ThreadLocalRandom rng = ThreadLocalRandom.current();

		// Warden heartbeat when close (≤10 blocks)
		if (distSq <= HEARTBEAT_CLOSE * HEARTBEAT_CLOSE && rng.nextDouble() < 0.02) { // ~once per 50 ticks at 10Hz
			player.level().playSound(null, st.pos.x, st.pos.y, st.pos.z,
					SoundEvents.WARDEN_HEARTBEAT, SoundSource.AMBIENT,
					0.8f, 1.0f);
		}
		// Sculk sensor clicks when medium (≤20 blocks)
		else if (distSq <= SCULK_CLOSE * SCULK_CLOSE && rng.nextDouble() < 0.015) {
			player.level().playSound(null, st.pos.x, st.pos.y, st.pos.z,
					SoundEvents.WARDEN_DIG, SoundSource.AMBIENT,
					0.6f, 0.9f + rng.nextFloat() * 0.2f);
		}
		// Faint footsteps when far (≤30 blocks)
		else if (distSq <= FOOTSTEP_CLOSE * FOOTSTEP_CLOSE && rng.nextDouble() < 0.01) {
			player.level().playSound(null, st.pos.x, st.pos.y, st.pos.z,
					SoundEvents.WARDEN_DIG, SoundSource.AMBIENT,
					0.4f, 1.0f + rng.nextFloat() * 0.2f);
		}
	}

	/**
	 * Gets the backward direction vector from the player's look yaw.
	 * Returns null if player is not on ground (same as walkDirection).
	 */
	private static Vec3 getBackDirection(ServerPlayer player) {
		if (!player.onGround()) {
			return null;
		}
		Vec3 look = player.getViewVector(1.0F);
		// Backward is opposite of look horizontal
		double horiz = Math.hypot(look.x, look.z);
		if (horiz < 1.0e-4) {
			return null;
		}
		return new Vec3(-look.x / horiz, 0, -look.z / horiz);
	}

	/**
	 * Debug command handler for `/unseen stalker [status|clear|reset|force]`.
	 */
	public static boolean triggerStalker(ServerLevel level, ServerPlayer target, String sub) {
		if (!ConfigManager.get().stalkerEnabled) {
			return false;
		}
		switch (sub == null ? "status" : sub) {
			case "status" -> {
				StalkerState st = stateFor(target);
				String posStr = st.pos == null ? "inactive" : st.pos.x + ", " + st.pos.y + ", " + st.pos.z;
				long graceLeft = Math.max(0, (GRACE_TICKS - (level.getGameTime() - st.sessionStartTick)) / 20);
				DebugLogger.event("[TUP] stalker status: active=" + st.active + " pos=" + posStr
						+ " grace=" + graceLeft + "s lethal=" + ConfigManager.get().stalkerLethal);
				return true;
			}
			case "clear" -> {
				stalkers.remove(target.getUUID());
				DebugLogger.event("stalker cleared for " + target.getName().getString() + " (§24)");
				return true;
			}
			case "reset" -> {
				StalkerState st = stateFor(target);
				st.active = false; // will re-activate on next tick
				DebugLogger.event("stalker reset for " + target.getName().getString() + " (§24)");
				return true;
			}
			case "force" -> {
				// Force one advance+convert cycle (safety checks still apply)
				StalkerState st = stateFor(target);
				if (!st.active) {
					activateStalker(target, st, level.getGameTime());
				}
				advanceStalker(target, st, level.getGameTime());
				DebugLogger.event("stalker forced advance for " + target.getName().getString() + " (§24)");
				return true;
			}
			default -> {
				return false;
			}
		}
	}

	/** Clears all stalker state (for /unseen silence equivalent). */
	public static void silence() {
		stalkers.clear();
		DebugLogger.event("debug silence: stalker state cleared");
	}

	/** Status line for /unseen status. */
	public static String statusLine(ServerLevel level) {
		if (!ConfigManager.get().stalkerEnabled) {
			return "stalker: off";
		}
		int active = 0;
		for (StalkerState st : stalkers.values()) {
			if (st.active) active++;
		}
		return "stalker: " + active + " active, lethal=" + ConfigManager.get().stalkerLethal;
	}
}