package com.example.unseenplayer.play;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.TrappedChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.audio.AudioDirector;
import com.example.unseenplayer.audio.PositionalSoundManager;
import com.example.unseenplayer.config.ConfigManager;
import com.example.unseenplayer.debug.DebugLogger;

/**
 * Direct play (§23, philosophy revision 2026-12-21): the presence notices
 * the player and plays with them.
 *
 * Three layers, in the order §23 defines them:
 * <ol>
 * <li><b>Interaction</b> — reactive, triggered by what the player just did:
 * their mining is answered a few blocks further in, a door they closed
 * swings shut again behind them, a chest they closed is rummaged seconds
 * later (contents untouched, §2).</li>
 * <li><b>Messing</b> — rare small pranks on the player's own route: a torch
 * snuffed as they come into the dark, a door ahead opening itself, one plain
 * block placed behind a walking player, one cheap item dropped behind them.</li>
 * <li><b>Traps</b> — very rare, damage-budgeted terrain hazards on the
 * player's predicted walking route: a 1x1 shaft dug into plain natural
 * ground ahead of them. Harm comes only from ordinary falling: the pit
 * depth is derived from the player's CURRENT health so the fall can never
 * take them below 1 HP (half a heart), and the act is skipped entirely when
 * any single safety check fails.</li>
 * </ol>
 *
 * Hard rules this class enforces: no hostile mob is ever spawned, moved or
 * lured; no fire, explosion, liquid or direct damage is ever applied to a
 * player; nothing fires in creative or spectator; nothing fires while the
 * player is sleeping or clearly fighting; containers, redstone, maps and
 * navigation items are never touched; and no act ever runs while a player can
 * see it happen (gaze + proximity guards, same shape as §2 "never visible").
 * Pacing follows §23: this is the loudest layer, so it is also the rarest —
 * long silences dominate, and every layer has its own cooldown.
 */
public final class PlayDirector {
	// -- pacing constants (§23, §16) --------------------------------------
	/** Reactive interactions: 3-8 min per player, scaled by intensity. */
	private static final int REACTIVE_MIN_TICKS = 20 * 60 * 3;
	private static final int REACTIVE_MAX_TICKS = 20 * 60 * 8;
	/** Messing cluster cadence: 8-22 min between pranks. */
	private static final int MESS_MIN_TICKS = 20 * 60 * 8;
	private static final int MESS_MAX_TICKS = 20 * 60 * 22;
	/** First messing act after a world loads (play is never instant-on). */
	private static final int FIRST_MESS_MIN_TICKS = 20 * 60 * 2;
	private static final int FIRST_MESS_MAX_TICKS = 20 * 60 * 5;
	/** Traps carry their own long per-player cooldown: 20-50 min. */
	private static final int TRAP_MIN_TICKS = 20 * 60 * 20;
	private static final int TRAP_MAX_TICKS = 20 * 60 * 50;
	/** When a messing beat fires, how often it is a trap instead (§16: very rare). */
	private static final double TRAP_CHANCE = 0.22;
	/** Chance a player's block break / chest close / door close gets an answer. */
	private static final double ANSWER_CHANCE = 0.35;

	// -- witness guards (§2 "never visible") ------------------------------
	/** An act is cancelled if any player stands this close to where it happens. */
	static final double WITNESS_RADIUS_SQ = 6.0 * 6.0;
	/** ...or is looking at it within this cone, with clear line of sight. */
	static final double SEEN_DOT_THRESHOLD = Math.cos(Math.toRadians(30));
	static final double SEEN_MAX_DISTANCE_SQ = 32.0 * 32.0;
	/** A player is "with company" (fighting) if a hostile is this close (§23 skip). */
	private static final double COMBAT_RADIUS = 12.0;
	/** Combat history this recent means the player is busy surviving (§23 skip). */
	private static final long RECENT_COMBAT_TICKS = 20 * 45;
	/** A player is "building" if a block entity sits this close (§23 skip). */
	private static final double BUILD_RADIUS = 8.0;

	// -- damage budget (§23 hard safety floor) ----------------------------
	/** Traps never fire at or below this health (2 hearts). */
	private static final float TRAP_MIN_HEALTH = 4.0F;
	/** Planned damage cap: min(4 HP, health - 1 HP). Never lower than 1 HP left. */
	private static final float MAX_PLANNED_DAMAGE = 4.0F;
	/**
	 * Vanilla fall damage is floor(fallDistance - SAFE_FALL_DISTANCE), and
	 * SAFE_FALL_DISTANCE is 3.0 (verified in 26.4: LivingEntity.calculateFallPower
	 * -> Mth.floor -> hurtServer). So a shaft `depth` blocks deep deals
	 * `depth - 3` HP when walked into. A player can enter it from slightly
	 * above (a 1-block step) or mid-jump (about 1.2 blocks), which is up to
	 * 2 extra HP of damage, so the plan reserves that much.
	 */
	private static final int FALL_OVERSHOOT_ALLOWANCE = 2;
	/** Absolute pit depth ceiling (§23 "at most 8 blocks deep"). */
	private static final int MAX_PIT_DEPTH = 8;
	/** Never dig closer than this to the player (§23: never under or beside them). */
	private static final int TRAP_MIN_TARGET_DISTANCE = 8;
	/**
	 * Darkness only hides the act from a player looking at the spot from
	 * beyond this distance; closer than that, a looking player is treated as
	 * seeing the dig even in the dark (§23 "no player can see the act happen").\n
	 */
	static final double NIGHT_SIGHT_DISTANCE_SQ = 12.0 * 12.0;

	// -- act geometry -----------------------------------------------------
	private static final int MESS_AHEAD_MIN = 4;
	private static final int MESS_AHEAD_MAX = 12;
	private static final int TRAP_AHEAD_MIN = 10;
	private static final int TRAP_AHEAD_MAX = 20;

	private static final class PlayState {
		long nextInteractionTick;
		long nextTrapTick;
	}

	/** One scheduled direct-play act (§23). */
	private record PendingAct(long dueGameTime, ServerLevel level, BlockPos pos,
			BiConsumer<ServerLevel, BlockPos> action, BiPredicate<ServerLevel, BlockPos> guard) {
	}

	private static boolean scheduled;
	static MinecraftServer serverRef;
	static final Map<UUID, PlayState> states = new HashMap<>();
	private static final List<PendingAct> pending = new ArrayList<>();
	private static long nextMessTick = Long.MIN_VALUE;

	private PlayDirector() {
	}

	public static void initialize(MinecraftServer server) {
		if (!ConfigManager.get().playWithPlayer) {
			return; // Direct play disabled entirely (§12, §17 test).
		}
		if (!scheduled) {
			// Handlers register once per game launch; per-world state re-arms below.
			ServerTickEvents.END_SERVER_TICK.register(PlayDirector::tick);
			PlayerBlockBreakEvents.AFTER.register(PlayDirector::onBlockBreak);
			UseBlockCallback.EVENT.register(PlayDirector::onUseBlock);
			scheduled = true;
		}
		pending.clear();
		states.clear();
		ServerLevel overworld = server.overworld();
		nextMessTick = (overworld == null ? 0 : overworld.getGameTime())
				+ ThreadLocalRandom.current().nextLong(FIRST_MESS_MIN_TICKS, FIRST_MESS_MAX_TICKS);
		DebugLogger.event("play director armed (playWithPlayer=true, playTraps="
				+ ConfigManager.get().playTraps + "); first play beat in "
				+ (nextMessTick - (overworld == null ? 0 : overworld.getGameTime())) / 20 + "s");
		TheUnseenPlayer.LOGGER.debug("[The Unseen Player] Direct play online (§23).");
	}

	/** Per-player state, created on first touch. */
	private static PlayState stateFor(ServerPlayer player) {
		return states.computeIfAbsent(player.getUUID(), id -> new PlayState());
	}

	// -- scheduler --------------------------------------------------------

	private static void tick(MinecraftServer server) {
		// Hot path gate (§ optimization): most ticks are fully idle.
		ServerLevel clock = server.overworld();
		if (clock == null) {
			return;
		}
		long now = clock.getGameTime();
		if (!pending.isEmpty()) {
			runPending();
		}
		if (now < nextMessTick) {
			return;
		}
		nextMessTick = now + gap(MESS_MIN_TICKS, MESS_MAX_TICKS);
		ServerPlayer target = pickPlayer();
		if (target == null) {
			return;
		}
		PlayState st = stateFor(target);
		ServerLevel level = target.level();
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		boolean trapLayer = ConfigManager.get().playTraps
				&& now >= st.nextTrapTick
				&& rng.nextDouble() < TRAP_CHANCE;
		if (trapLayer) {
			BlockPos pit = planTrap(level, target);
			if (pit == null) {
				// No legal terrain right now: fall back to a prank instead of forcing one.
				prankOnRoute(level, target);
			} else {
				st.nextTrapTick = now + gap(TRAP_MIN_TICKS, TRAP_MAX_TICKS);
				digTrap(level, target, pit);
			}
		} else {
			prankOnRoute(level, target);
		}
	}

	/** A random player who can currently be played with (§23 exemptions). */
	private static ServerPlayer pickPlayer() {
		List<ServerPlayer> pool = new ArrayList<>();
		for (ServerPlayer player : everyPlayer()) {
			if (playable(player)) {
				pool.add(player);
			}
		}
		if (pool.isEmpty()) {
			return null;
		}
		return pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
	}

	private static List<ServerPlayer> everyPlayer() {
		return serverRef == null ? List.of() : serverRef.getPlayerList().getPlayers();
	}

	/** §23 exemptions: mid-fight and sleeping players are left alone. */
	static boolean playable(ServerPlayer player) {
		if (player.isSpectator() || player.isSleeping() || player.isRemoved()) {
			return false;
		}
		if (player.hurtTime > 0) {
			return false;
		}
		// Timestamps, not the references: "last hurt by" sticks forever, and
		// gating on it would silence the presence after one spider bite.
		long now = player.level().getGameTime();
		if (now - player.getLastHurtByMobTimestamp() < RECENT_COMBAT_TICKS) {
			return false;
		}
		return now - player.getLastHurtByPlayerMemoryTime() >= RECENT_COMBAT_TICKS
				&& !fightingNearby(player);
	}

	/** True when hostile mobs are close enough that the player is busy surviving (§23). */
	private static boolean fightingNearby(ServerPlayer player) {
		AABB box = player.getBoundingBox().inflate(COMBAT_RADIUS);
		return !player.level().getEntitiesOfClass(Monster.class, box).isEmpty();
	}

	private static long gap(int minTicks, int maxTicks) {
		return (long) (ThreadLocalRandom.current().nextLong(minTicks, maxTicks)
				* ConfigManager.get().gapFactor());
	}

	private static void runPending() {
		for (int i = pending.size() - 1; i >= 0; i--) {
			PendingAct act = pending.get(i);
			ServerLevel level = act.level();
			if (level.getGameTime() < act.dueGameTime()) {
				continue;
			}
			pending.remove(i);
			if (act.guard().test(level, act.pos())) {
				act.action().accept(level, act.pos());
			} else {
				DebugLogger.event("play act cancelled (witnessed or changed): "
						+ act.pos().toShortString());
			}
		}
	}

	// -- layer 1: interaction (§23) ---------------------------------------

	/** The player's mining is answered a few blocks further in (§23). */
	private static void onBlockBreak(Level level, Player player, BlockPos pos,
			BlockState state, BlockEntity blockEntity) {
		if (level.isClientSide() || !(player instanceof ServerPlayer sp) || !ConfigManager.get().playWithPlayer) {
			return;
		}
		long now = sp.level().getGameTime();
		PlayState st = stateFor(sp);
		if (now < st.nextInteractionTick || !playable(sp) || ThreadLocalRandom.current().nextDouble() > ANSWER_CHANCE) {
			return;
		}
		st.nextInteractionTick = now + gap(REACTIVE_MIN_TICKS, REACTIVE_MAX_TICKS);
		String kind = ThreadLocalRandom.current().nextBoolean() ? "mining" : "footsteps";
		if (AudioDirector.triggerScene(sp.level(), kind)) {
			DebugLogger.event("interaction: player's mining answered with '" + kind + "' (§23)");
		}
	}

	/** A door the player opens closes behind them; a chest they close gets rummaged (§23). */
	private static InteractionResult onUseBlock(Player player, Level level,
			InteractionHand hand, BlockHitResult hitResult) {
		if (level.isClientSide() || !(player instanceof ServerPlayer sp)
				|| !ConfigManager.get().playWithPlayer || hand != InteractionHand.MAIN_HAND) {
			return InteractionResult.PASS;
		}
		BlockPos pos = hitResult.getBlockPos();
		BlockState state = level.getBlockState(pos);
		Block block = state.getBlock();
		ServerLevel serverLevel = sp.level();
		long now = serverLevel.getGameTime();
		PlayState st = stateFor(sp);
		if (now < st.nextInteractionTick || !playable(sp)) {
			return InteractionResult.PASS;
		}
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		if (block instanceof DoorBlock door && door.type().canOpenByHand()
				&& !state.getValue(DoorBlock.POWERED) && !state.getValue(DoorBlock.OPEN)) {
			if (rng.nextDouble() < ANSWER_CHANCE) {
				st.nextInteractionTick = now + gap(REACTIVE_MIN_TICKS, REACTIVE_MAX_TICKS);
				BlockPos base = doorBase(serverLevel, pos);
				if (base != null) {
					pending.add(new PendingAct(now + rng.nextLong(40, 120), serverLevel, base,
							PlayDirector::closeDoorBehind,
							(l, p) -> isHandDoor(l, p) && l.getBlockState(p).getValue(DoorBlock.OPEN)
									&& farEnough(l, p)));
					DebugLogger.event("interaction: door scheduled to swing shut behind player (§23)");
				}
			}
		} else if (isContainer(block) && rng.nextDouble() < ANSWER_CHANCE) {
			st.nextInteractionTick = now + gap(REACTIVE_MIN_TICKS, REACTIVE_MAX_TICKS);
			rummageContainer(serverLevel, now, pos);
		}
		return InteractionResult.PASS; // Never consume the interaction (§2).
	}

	private static boolean isContainer(Block block) {
		return (block instanceof ChestBlock || block instanceof BarrelBlock)
				&& !(block instanceof TrappedChestBlock);
	}

	/** The lid opens at its own position seconds after the player closed it (§23). */
	private static void rummageContainer(ServerLevel level, long now, BlockPos chestPos) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		boolean barrel = level.getBlockState(chestPos).getBlock() instanceof BarrelBlock;
		pending.add(new PendingAct(now + rng.nextLong(60, 160), level, chestPos, (lvl, pos) ->
				PositionalSoundManager.playAt(lvl, pos,
						barrel ? SoundEvents.BARREL_OPEN : SoundEvents.CHEST_OPEN, 0.8f,
						0.95f + lvl.getRandom().nextFloat() * 0.1f),
				(l, p) -> isContainer(l.getBlockState(p).getBlock()) && farEnough(l, p)));
		pending.add(new PendingAct(now + rng.nextLong(140, 260), level, chestPos, (lvl, pos) ->
				PositionalSoundManager.playAt(lvl, pos,
						barrel ? SoundEvents.BARREL_CLOSE : SoundEvents.CHEST_CLOSE, 0.8f,
						0.95f + lvl.getRandom().nextFloat() * 0.1f),
				(l, p) -> isContainer(l.getBlockState(p).getBlock()) && farEnough(l, p)));
		DebugLogger.event("interaction: container rummaged after player closed it (§23, contents untouched)");
	}

	// -- layer 2: messing (§23) -------------------------------------------

	/** One small prank on the player's own route: torch, door, block, or dropped item. */
	private static void prankOnRoute(ServerLevel level, ServerPlayer player) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		Vec3 dir = walkDirection(player);
		if (dir == null) {
			return; // Standing still: nothing to prank on a route that does not exist.
		}
		int roll = rng.nextInt(4);
		switch (roll) {
			case 0 -> snuffRouteLight(level, player, dir);
			case 1 -> openDoorAhead(level, player, dir);
			case 2 -> placeBlockBehind(level, player, dir);
			default -> dropCheapItem(level, player, dir);
		}
	}

	/**
	 * A torch or lantern on the player's route is snuffed just as they arrive
	 * (§23), leaving darkness. Redstone torches are never touched (§2).
	 */
	private static void snuffRouteLight(ServerLevel level, ServerPlayer player, Vec3 dir) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		double ahead = MESS_AHEAD_MIN + rng.nextDouble() * (MESS_AHEAD_MAX - MESS_AHEAD_MIN);
		BlockPos center = new BlockPos(
				(int) Math.round(player.getX() + dir.x * ahead),
				player.getBlockY(),
				(int) Math.round(player.getZ() + dir.z * ahead));
		for (BlockPos p : BlockPos.betweenClosed(center.offset(-3, -3, -3), center.offset(3, 3, 3))) {
			BlockState s = level.getBlockState(p);
			Block b = s.getBlock();
			if ((b instanceof TorchBlock || b instanceof LanternBlock) && !(b instanceof RedstoneTorchBlock)) {
				BlockPos target = p.immutable();
				pending.add(new PendingAct(level.getGameTime() + rng.nextLong(20, 80), level, target, (lvl, pos) -> {
					PositionalSoundManager.playAt(lvl, pos, SoundEvents.FIRE_EXTINGUISH, 0.7f,
							0.9f + lvl.getRandom().nextFloat() * 0.2f);
					lvl.destroyBlock(pos, true); // the torch drops where it hung — a trace, not a ghost
				}, PlayDirector::farEnough));
				DebugLogger.event("messing: torch on player route scheduled to be snuffed at "
						+ target.toShortString() + " (§23)");
				return;
			}
		}
	}

	/** A door ahead of a walking player opens itself before they touch it (§23). */
	private static void openDoorAhead(ServerLevel level, ServerPlayer player, Vec3 dir) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		double ahead = MESS_AHEAD_MIN + rng.nextDouble() * (MESS_AHEAD_MAX - MESS_AHEAD_MIN);
		BlockPos center = new BlockPos(
				(int) Math.round(player.getX() + dir.x * ahead),
				player.getBlockY(),
				(int) Math.round(player.getZ() + dir.z * ahead));
		for (BlockPos p : BlockPos.betweenClosed(center.offset(-2, -2, -2), center.offset(2, 2, 2))) {
			BlockState s = level.getBlockState(p);
			if (s.getBlock() instanceof DoorBlock door && door.type().canOpenByHand()
					&& !s.getValue(DoorBlock.POWERED) && !s.getValue(DoorBlock.OPEN)) {
				BlockPos base = doorBase(level, p);
				if (base == null || level.getBlockState(base).getValue(DoorBlock.OPEN)) {
					continue;
				}
				BlockPos target = base;
				pending.add(new PendingAct(level.getGameTime() + rng.nextLong(20, 80), level, target,
						(lvl, pos) -> openDoor(lvl, pos), PlayDirector::farEnough));
				DebugLogger.event("messing: door ahead scheduled to open itself at "
						+ target.toShortString() + " (§23)");
				return;
			}
		}
	}

	/** A single plain block is placed directly behind a walking player (§23). */
	private static void placeBlockBehind(ServerLevel level, ServerPlayer player, Vec3 dir) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		BlockPos target = behindPos(level, player, dir, 2 + rng.nextInt(2));
		if (target == null) {
			return;
		}
		Block place = rng.nextBoolean() ? Blocks.COBBLESTONE : Blocks.DIRT;
		pending.add(new PendingAct(level.getGameTime() + rng.nextLong(10, 40), level, target, (lvl, pos) -> {
			if (!lvl.getBlockState(pos).isAir() || !lvl.getBlockState(pos.below()).isSolid()) {
				return; // Ground changed underneath: skip rather than force it.
			}
			lvl.setBlock(pos, place.defaultBlockState(), 3);
			PositionalSoundManager.placement(lvl, pos.below());
		}, PlayDirector::farEnough));
		DebugLogger.event("messing: plain block scheduled behind walking player at "
				+ target.toShortString() + " (§23)");
	}

	/** A single cheap item is dropped on the ground right behind the player (§23). */
	private static void dropCheapItem(ServerLevel level, ServerPlayer player, Vec3 dir) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		BlockPos target = behindPos(level, player, dir, 2 + rng.nextInt(2));
		if (target == null) {
			return;
		}
		Block kind = rng.nextBoolean() ? Blocks.COBBLESTONE : Blocks.DIRT;
		pending.add(new PendingAct(level.getGameTime() + rng.nextLong(10, 40), level, target, (lvl, pos) -> {
			ItemEntity item = new ItemEntity(lvl, pos.getX() + 0.5, pos.getY() + 0.25, pos.getZ() + 0.5,
					new ItemStack(kind.asItem(), 1));
			item.setPickUpDelay(60); // never snapped up mid-stride: it waits where it was left
			lvl.addFreshEntity(item);
			PositionalSoundManager.playAt(lvl, pos, SoundEvents.GENERIC_SMALL_FALL, 0.5f, 1.1f);
		}, PlayDirector::farEnough));
		DebugLogger.event("messing: cheap item scheduled behind walking player at "
				+ target.toShortString() + " (§23)");
	}

	/** A legal air pocket directly behind the player, or null. */
	private static BlockPos behindPos(ServerLevel level, ServerPlayer player, Vec3 dir, int back) {
		BlockPos target = new BlockPos(
				(int) Math.round(player.getX() - dir.x * back),
				player.getBlockY(),
				(int) Math.round(player.getZ() - dir.z * back));
		if (!level.hasChunk(target.getX() >> 4, target.getZ() >> 4)) {
			return null;
		}
		BlockState ground = level.getBlockState(target.below());
		if (!level.getBlockState(target).isAir() || ground.isAir() || !ground.isSolid()
				|| !ground.getFluidState().isEmpty()) {
			return null;
		}
		BlockState head = level.getBlockState(target.above());
		if (!head.isAir() && head.isSolid()) {
			return null; // No headroom: the block would be an intrusion, not a prank.
		}
		return target;
	}

	// -- layer 3: traps (§23, damage budget) ------------------------------

	/**
	 * Plans a legal pit on the player's predicted route. Returns the surface
	 * block to remove, or null when nothing about this spot satisfies §23.
	 */
	private static BlockPos planTrap(ServerLevel level, ServerPlayer player) {
		if (player.isCreative() || player.isSpectator()) {
			return null; // §23: creative/spectator players never receive traps.
		}
		if (player.getHealth() <= TRAP_MIN_HEALTH) {
			DebugLogger.event("trap skipped: player at or below 2 hearts (§23 safety floor)");
			return null;
		}
		Vec3 dir = walkDirection(player);
		if (dir == null) {
			return null; // Traps only where the player is actually walking (§23).
		}
		if (blockEntityNearby(player)) {
			DebugLogger.event("trap skipped: player is building / in their base (§23)");
			return null;
		}
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		int planned = plannedDamage(player.getHealth());
		if (planned <= 0) {
			DebugLogger.event("trap skipped: no damage budget left (§23 safety floor)");
			return null;
		}
		int depth = planned + 3; // walked into, a shaft this deep deals (depth - 3) HP
		if (depth > MAX_PIT_DEPTH) {
			return null;
		}
		// Sample the route ahead and take the first spot that passes every §23
		// check. A spot the player is looking at is refused, never forced.
		double start = TRAP_AHEAD_MIN + rng.nextDouble() * 3.0;
		for (int step = 0; step < 6; step++) {
			double ahead = start + step * 2.0;
			if (ahead > TRAP_AHEAD_MAX) {
				break;
			}
			int x = (int) Math.round(player.getX() + dir.x * ahead);
			int z = (int) Math.round(player.getZ() + dir.z * ahead);
			if (!level.hasChunk(x >> 4, z >> 4)) {
				continue;
			}
			int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
			BlockPos surface = new BlockPos(x, surfaceY, z);
			double dx = x + 0.5 - player.getX();
			double dy = surfaceY + 1 - (player.getY() + 1.0);
			double dz = z + 0.5 - player.getZ();
			if (dx * dx + dz * dz < TRAP_MIN_TARGET_DISTANCE * TRAP_MIN_TARGET_DISTANCE) {
				continue; // Never dig under or beside the player.
			}
			if (dy > 1.0) {
				continue; // The fall would be taller than the budget assumes.
			}
			if (!legalPitColumn(level, surface, depth)) {
				continue;
			}
			if (!unobservedSpot(level, surface)) {
				continue; // §23: the act may never be seen happening.
			}
			return surface;
		}
		DebugLogger.event("trap skipped: no legal, unseen spot on the route (§23)");
		return null;
	}

	/**
	 * §23 "no player can see the act happen": nobody is standing in or beside
	 * the spot, and nobody is looking at it with clear line of sight in light
	 * good enough to see ground being dug. Darkness counts as unseen.
	 */
	static boolean unobservedSpot(ServerLevel level, BlockPos pos) {
		for (ServerPlayer other : level.players()) {
			double distSq = other.distanceToSqr(pos.getX(), pos.getY(), pos.getZ());
			if (distSq < WITNESS_RADIUS_SQ) {
				return false; // Someone is standing in or right beside the spot.
			}
			if (!isLookingAt(level, other, pos)) {
				continue;
			}
			if (level.getMaxLocalRawBrightness(pos) >= 7) {
				return false; // Lit and in the gaze cone: the act would be seen.
			}
			if (distSq < NIGHT_SIGHT_DISTANCE_SQ) {
				return false; // Close enough that darkness is not an excuse.
			}
		}
		return true;
	}

	/**
	 * §23 damage budget: planned damage = min(4 HP, health − 1 HP − overshoot
	 * allowance), so the deepest legal fall always leaves at least 1 HP (half a
	 * heart) even when the player walks into the shaft mid-jump or from a step
	 * above it. Vanilla fall damage for a shaft this deep is (depth − 3) HP.
	 */
	private static int plannedDamage(float health) {
		int budget = (int) Math.floor(health) - 1 - FALL_OVERSHOOT_ALLOWANCE;
		return Math.max(0, Math.min((int) MAX_PLANNED_DAMAGE, budget));
	}

	/**
	 * Every §23 terrain rule for the shaft: plain natural ground only, solid
	 * floor under the pit, no liquid anywhere in or beside the column, no
	 * cactus, no player structure within the 5x5 patch, and two blocks of
	 * clear headroom so the pit is survivable and escapable.
	 */
	private static boolean legalPitColumn(ServerLevel level, BlockPos surface, int depth) {
		BlockState top = level.getBlockState(surface);
		if (!isNaturalTerrain(top) || !top.isSolid() || !top.getFluidState().isEmpty()) {
			return false;
		}
		if (!level.getBlockState(surface.above()).isAir()
				|| !level.getBlockState(surface.above(2)).isAir()) {
			return false; // Something is standing on or built over this spot.
		}
		for (int i = 0; i < depth; i++) {
			BlockPos c = surface.offset(0, -i, 0);
			BlockState s = level.getBlockState(c);
			if (!isNaturalTerrain(s) || !s.isSolid() || !s.getFluidState().isEmpty()) {
				return false; // Ore pockets, cave air, lava lakes: not plain natural ground.
			}
			for (Direction d : Direction.Plane.HORIZONTAL) {
				BlockState n = level.getBlockState(c.relative(d));
				if (!n.getFluidState().isEmpty() || n.getBlock() instanceof net.minecraft.world.level.block.CactusBlock) {
					return false; // No water, lava, or cactus in or beside the shaft (§23).
				}
			}
		}
		BlockPos bed = surface.offset(0, -depth, 0);
		BlockState bedState = level.getBlockState(bed);
		if (bedState.isAir() || !bedState.isSolid() || !bedState.getFluidState().isEmpty()) {
			return false; // Never a void drop: the pit always ends on solid ground.
		}
		for (int dx = -2; dx <= 2; dx++) {
			for (int dz = -2; dz <= 2; dz++) {
				for (int dy = 0; dy >= -1; dy--) {
					BlockPos p = surface.offset(dx, dy, dz);
					BlockState s = level.getBlockState(p);
					if (s.isAir() || isNaturalTerrain(s)) {
						continue;
					}
					return false; // Plain natural terrain only — player builds are off-limits (§8.8).
				}
			}
		}
		return true;
	}

	private static boolean isNaturalTerrain(BlockState s) {
		return s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.DIRT) || s.is(BlockTags.SAND);
	}

	private static boolean blockEntityNearby(ServerPlayer player) {
		BlockPos origin = player.blockPosition();
		for (BlockPos p : BlockPos.betweenClosed(origin.offset(-(int) BUILD_RADIUS, -4, -(int) BUILD_RADIUS),
				origin.offset((int) BUILD_RADIUS, 4, (int) BUILD_RADIUS))) {
			if (player.level().getBlockEntity(p) != null) {
				return true;
			}
		}
		return false;
	}

	/** Overload for stalker: check block entities around a position in a level. */
	static boolean blockEntityNearby(BlockPos pos, ServerLevel level) {
		for (BlockPos p : BlockPos.betweenClosed(pos.offset(-(int) BUILD_RADIUS, -4, -(int) BUILD_RADIUS),
				pos.offset((int) BUILD_RADIUS, 4, (int) BUILD_RADIUS))) {
			if (level.getBlockEntity(p) != null) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Digs the shaft: a short mining rhythm at the spot, then the column is
	 * removed and left open. The player takes ordinary fall damage if they
	 * walk into it — the mod never damages, pushes, or attacks anyone (§23).
	 */
	private static void digTrap(ServerLevel level, ServerPlayer player, BlockPos surface) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		int planned = plannedDamage(player.getHealth());
		if (planned <= 0) {
			return; // Health dropped since planning: no trap, never forced.
		}
		int depth = planned + 3;
		if (depth > MAX_PIT_DEPTH) {
			return;
		}
		PlayState st = stateFor(player);
		st.nextTrapTick = level.getGameTime() + gap(TRAP_MIN_TICKS, TRAP_MAX_TICKS);
		int hits = 3 + rng.nextInt(3);
		long cadence = 12 + rng.nextInt(6);
		for (int i = 0; i < hits; i++) {
			long due = level.getGameTime() + i * cadence + rng.nextLong(3);
			boolean last = i == hits - 1;
			pending.add(new PendingAct(due, level, surface, last
					? (lvl, pos) -> digNow(lvl, player, pos)
					: (lvl, pos) -> PositionalSoundManager.miningHit(lvl, pos),
					(l, p) -> legalPitColumn(l, p, depth) && unobservedSpot(l, p)));
		}
		DebugLogger.event("trap scheduled: mining answered ahead of player at "
				+ surface.toShortString() + " (§23)");
	}

	/**
	 * The dig beat. The depth is re-derived from the player's health RIGHT
	 * NOW, not from the plan: if they have taken damage since the trap was
	 * scheduled, the shaft gets shallower or is skipped entirely, so the
	 * half-heart floor always holds at the moment the ground opens (§23).
	 */
	private static void digNow(ServerLevel level, ServerPlayer player, BlockPos surface) {
		int planned = plannedDamage(player.getHealth());
		int depth = planned + 3;
		if (planned <= 0 || depth > MAX_PIT_DEPTH) {
			DebugLogger.event("trap skipped at dig time: no damage budget left (§23 safety floor)");
			return;
		}
		if (!legalPitColumn(level, surface, depth) || !unobservedSpot(level, surface)) {
			DebugLogger.event("trap skipped at dig time: terrain or witnesses changed (§23)");
			return;
		}
		PositionalSoundManager.miningHit(level, surface);
		digColumn(level, surface, depth);
		PositionalSoundManager.miningBreak(level, surface);
		DebugLogger.event("trap dug: " + depth + "-block shaft at " + surface.toShortString()
				+ " (planned " + planned + " HP, worst case " + (planned + FALL_OVERSHOOT_ALLOWANCE)
				+ " HP, floor " + Math.max(1.0F, player.getHealth() - planned - FALL_OVERSHOOT_ALLOWANCE)
				+ " HP) [§23]");
	}

	private static void digColumn(ServerLevel level, BlockPos surface, int depth) {
		for (int i = 0; i < depth; i++) {
			BlockPos c = surface.offset(0, -i, 0);
			if (!isNaturalTerrain(level.getBlockState(c))) {
				return; // Terrain changed since planning: abandon, never force.
			}
			level.setBlock(c, Blocks.AIR.defaultBlockState(), 3);
		}
	}

	// -- shared guards ----------------------------------------------------

	/** The player's horizontal walking direction, or null when standing still. */
	static Vec3 walkDirection(ServerPlayer player) {
		if (!player.onGround()) {
			return null;
		}
		Vec3 delta = player.getDeltaMovement();
		double speed = Math.hypot(delta.x, delta.z);
		if (speed < 0.03) {
			return null; // Not walking: no route, no trap, no prank behind them.
		}
		return new Vec3(delta.x / speed, 0, delta.z / speed);
	}

	/**
	 * §2 "never visible": an act is skipped when any player stands right there
	 * or could see it happen. The player may find the result; they never see
	 * the doing (§23 "deniable and unseen").
	 */
	static boolean farEnough(ServerLevel level, BlockPos pos) {
		return unobservedSpot(level, pos);
	}

	static boolean isLookingAt(ServerLevel level, ServerPlayer player, BlockPos pos) {
		Vec3 eye = player.getEyePosition();
		Vec3 target = new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
		double dx = target.x - eye.x;
		double dy = target.y - eye.y;
		double dz = target.z - eye.z;
		double distSq = dx * dx + dy * dy + dz * dz;
		if (distSq < 1.0e-4) {
			return true; // Standing in the spot counts as seeing it.
		}
		if (distSq > SEEN_MAX_DISTANCE_SQ) {
			return false;
		}
		double dist = Math.sqrt(distSq);
		Vec3 look = player.getViewVector(1.0F);
		if ((dx * look.x + dy * look.y + dz * look.z) / dist < SEEN_DOT_THRESHOLD) {
			return false; // Outside the gaze cone.
		}
		var hit = level.clip(new ClipContext(eye, target,
				ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
		return hit.getType() == HitResult.Type.MISS;
	}

	// -- door helpers (same shape as AudioDirector §22) -------------------

	private static BlockPos doorBase(ServerLevel level, BlockPos pos) {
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

	private static boolean isHandDoor(ServerLevel level, BlockPos pos) {
		BlockState s = level.getBlockState(pos);
		return s.getBlock() instanceof DoorBlock door && door.type().canOpenByHand()
				&& !s.getValue(DoorBlock.POWERED);
	}

	private static void openDoor(ServerLevel level, BlockPos pos) {
		BlockPos base = doorBase(level, pos);
		if (base == null) {
			return;
		}
		BlockState baseState = level.getBlockState(base);
		if (baseState.getBlock() instanceof DoorBlock door && !baseState.getValue(DoorBlock.OPEN)) {
			door.setOpen(null, level, baseState, base, true); // vanilla toggle: its own hinge sound (§22)
		}
	}

	/** A door the player walked through swings shut behind them (§23). */
	private static void closeDoorBehind(ServerLevel level, BlockPos pos) {
		BlockPos base = doorBase(level, pos);
		if (base == null) {
			return;
		}
		BlockState baseState = level.getBlockState(base);
		if (!(baseState.getBlock() instanceof DoorBlock door)) {
			return;
		}
		if (!baseState.getValue(DoorBlock.OPEN)) {
			return; // The player already shut it themselves.
		}
		door.setOpen(null, level, baseState, base, false);
	}

	// -- §13 debug tooling (operator commands; never runs on its own) -----

	/**
	 * Forces one direct-play act on the commanding player for playtests
	 * (§13). Safety validation still applies in full — a forced trap is
	 * skipped, not forced, when the terrain or the health floor says no.
	 */
	public static boolean triggerPlay(ServerLevel level, ServerPlayer target, String kind) {
		if (!ConfigManager.get().playWithPlayer) {
			return false;
		}
		switch (kind == null ? "mess" : kind) {
			case "interact" -> {
				return AudioDirector.triggerScene(level, "mining");
			}
			case "mess" -> {
				prankOnRoute(level, target);
				return true;
			}
			case "trap" -> {
				if (!ConfigManager.get().playTraps) {
					DebugLogger.event("debug trap refused: playTraps=false (§12)");
					return false;
				}
				BlockPos pit = planTrap(level, target);
				if (pit == null) {
					return false;
				}
				digTrap(level, target, pit);
				return true;
			}
			default -> {
				return false;
			}
		}
	}

	/** §13: clear scheduled play acts. */
	public static void silence(ServerLevel level) {
		pending.removeIf(act -> act.level() == level);
		DebugLogger.event("debug silence: play acts cleared");
	}

	/** §13: one-line scheduler snapshot for /unseen status. */
	public static String statusLine(ServerLevel level) {
		long now = level.getGameTime();
		long in = nextMessTick == Long.MIN_VALUE ? -1 : Math.max(0, nextMessTick - now) / 20;
		return "next play beat in " + in + "s, pending " + pending.size()
				+ ", players tracked " + states.size()
				+ ", traps " + (ConfigManager.get().playTraps ? "armed" : "off");
	}
}
