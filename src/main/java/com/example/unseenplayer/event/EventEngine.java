package com.example.unseenplayer.event;

import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import net.minecraft.server.MinecraftServer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.config.ConfigManager;
import com.example.unseenplayer.debug.DebugLogger;
import com.example.unseenplayer.memory.LocationKind;
import com.example.unseenplayer.memory.MemoryManager;
import com.example.unseenplayer.state.PersistentStateManager;
import com.example.unseenplayer.travel.TravelSimulator;

/**
 * The presence's activity loop (design doc §16 scheduling).
 *
 * Scheduling is deliberately NOT periodic: the next attempt happens after a
 * randomized delay (uniform over a wide band), with long quiet periods, so
 * activity can never be predicted from a fixed schedule (§2). The scheduler
 * picks a random event type from the registry; validation decides whether it
 * actually happens. A failed attempt is silently absorbed — the presence
 * "decided not to", which is indistinguishable from randomness to the player.
 */
public final class EventEngine {
	/**
	 * Minimum gap between event attempts: 5 minutes of game time.
	 */
	private static final int MIN_GAP_TICKS = 20 * 60 * 5;
	/** Maximum gap: up to ~25 minutes, so quiet watches are common. */
	private static final int MAX_GAP_TICKS = 20 * 60 * 25;
	/**
	 * Tension curve (§16, balance pass): after a committed event the
	 * presence sometimes keeps working — a follow-up event 45-150 s later —
	 * so traces appear in unsettling bursts. Chance and chain length scale
	 * with the intensity setting (§12) and stay randomized; nothing is
	 * predictable (§2).
	 */
	private static final int CLUSTER_GAP_MIN_TICKS = 20 * 45;
	private static final int CLUSTER_GAP_MAX_TICKS = 20 * 150;
	/** Short gap used between bounded offline catch-up events (§11). */
	private static final int OFFLINE_GAP_MIN_TICKS = 20 * 30;
	private static final int OFFLINE_GAP_MAX_TICKS = 20 * 60 * 8;
	/**
	 * Settling-in warm-up (§16, first-hour pass): for roughly the first
	 * hour of a session the presence is busier — first traces arrive within
	 * minutes of loading in, gaps run at a fraction of the normal band —
	 * then the schedule cools into the long-silence curve. The window
	 * length is randomized, and the gaps inside it stay random too (§2).
	 */
	private static final double WARMUP_GAP_MULTIPLIER = 0.4;
	/** First trace of a session: 20-90 s after load-in, before the curve. */
	private static final int ARRIVAL_MIN_TICKS = 20 * 20;
	private static final int ARRIVAL_MAX_TICKS = 20 * 90;

	private static boolean scheduled;
	private static long nextAttemptTick = Long.MIN_VALUE;
	private static EventJournal journal;
	/** Bounded offline events still owed to the world (§11), max 2. */
	private static int pendingOfflineEvents;
	/** Follow-up events still owed by an active tension cluster (§16). */
	private static int clusterRemaining;
	/** Session warm-up window (§16): when it started and how long it runs. */
	private static long sessionStartWall;
	private static long warmupWindowMs;
	/** Last committed type, so warm-up sessions don't repeat one trace. */
	private static String lastCommittedType;

	private EventEngine() {
	}

	public static void initialize(MinecraftServer server) {
		journal = EventJournal.recoverAndOpen(server, server.registryAccess());
		ServerLevel overworld = server.overworld();
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		sessionStartWall = System.currentTimeMillis();
		warmupWindowMs = (40 + rng.nextInt(21)) * 60_000L; // 40-60 min (§16)
		// Reset per-world state: cluster chains and the last-type memory
		// belong to the previous world's session, never this one.
		clusterRemaining = 0;
		lastCommittedType = null;
		if (pendingOfflineEvents == 0) {
			// The offline simulator may already have queued catch-up events
			// (it runs before this initializer); otherwise the presence
			// "notices you moved in": the first trace lands 20-90 s in.
			nextAttemptTick = (overworld == null ? 0 : overworld.getGameTime())
					+ rng.nextLong(ARRIVAL_MIN_TICKS, ARRIVAL_MAX_TICKS);
		}
		if (!scheduled) {
			ServerTickEvents.END_SERVER_TICK.register(EventEngine::tick);
			scheduled = true;
		}
	}

	private static long randomGap() {
		// Uniform in [min, max] — no fixed rhythm to learn. Intensity (§12)
		// scales the quiet band without ever making it rhythmic.
		long gap = ThreadLocalRandom.current().nextLong(MIN_GAP_TICKS, MAX_GAP_TICKS);
		return (long) (gap * ConfigManager.get().gapFactor());
	}

	/** Called by the offline simulator (§11): bounded catch-up events. */
	public static void queueOfflineEvents(int count, long gameTickNow) {
		pendingOfflineEvents = Math.min(2, Math.max(0, count));
		if (pendingOfflineEvents > 0) {
			nextAttemptTick = gameTickNow + ThreadLocalRandom.current()
					.nextLong(OFFLINE_GAP_MIN_TICKS, OFFLINE_GAP_MAX_TICKS);
		}
	}

	private static void tick(MinecraftServer server) {
		// Hot path (runs every server tick): gate on the shared game clock
		// first and bail before touching travel state or level resolution.
		// Game time is global across dimensions, so this matches the
		// active-level check below exactly. Optimization (post-Phase 9).
		ServerLevel overworld = server.overworld();
		if (overworld == null || overworld.getGameTime() < nextAttemptTick) {
			return;
		}
		// Events happen where the presence currently is (§7, Phase 6): the
		// simulated dimension's level if it is loaded and observed-safe,
		// otherwise the overworld.
		ServerLevel active = resolveActiveLevel(server);
		if (active == null || active.players().isEmpty()) {
			return;
		}
		long now = active.getGameTime();
		long wallNow = System.currentTimeMillis();
		if (pendingOfflineEvents > 0) {
			pendingOfflineEvents--;
			nextAttemptTick = now + ThreadLocalRandom.current()
					.nextLong(OFFLINE_GAP_MIN_TICKS, OFFLINE_GAP_MAX_TICKS);
		} else if (clusterRemaining > 0) {
			// Tension cluster (§16): the next trace is close on the heels
			// of the last one. The gap stays random (§2), and travel logic
			// does not interrupt a cluster — the presence is finishing a
			// thought where it already is.
			clusterRemaining--;
			nextAttemptTick = now + (long) (ThreadLocalRandom.current()
					.nextLong(CLUSTER_GAP_MIN_TICKS, CLUSTER_GAP_MAX_TICKS)
					* ConfigManager.get().gapFactor());
		} else {
			// Settling-in warm-up (§16): early in a session the gaps run at a
			// fraction of the normal band; afterwards the curve cools (§2, §9).
			nextAttemptTick = now + (long) (randomGap() * (isWarmup() ? WARMUP_GAP_MULTIPLIER : 1.0));
			// While traveling, the presence is usually elsewhere: journeys
			// begin and end emergently, and attempts are often skipped (§7).
			// During warm-up it stays home, settling in (§16).
			if (isWarmup()) {
				// No travel skips while the presence is settling in.
			} else if (TravelSimulator.isTraveling(wallNow)) {
				if (ThreadLocalRandom.current().nextDouble() < 0.5) {
					return; // Decided not to act right now.
				}
			} else if (ThreadLocalRandom.current().nextDouble() < 0.10) {
				TravelSimulator.maybeBeginJourney(wallNow);
			}
		}

		journal.dropIf(e -> e.state() != EventState.EXECUTING);
		Optional<PresenceEvent> candidate = pickCandidate();
		if (candidate.isEmpty()) {
			return;
		}
		PresenceEvent event = candidate.get();
		DebugLogger.proposed(event.typeId().getPath(), event.eventId());
		if (event.run(active, journal)) {
			DebugLogger.committed(event.typeId().getPath(), event.eventId(),
					event.anchor(), active.dimension().identifier().toString());
			onCommitted(event, active == overworld, now);
		} else {
			DebugLogger.skipped(event.typeId().getPath(), event.eventId(),
					"validation or execution failed");
		}
	}

	private static ServerLevel resolveActiveLevel(MinecraftServer server) {
		String dimension = TravelSimulator.state().simulatedDimension();
		if ("minecraft:the_nether".equals(dimension)) {
			// Only act in the nether while someone else keeps it loaded:
			// the presence never FORCES a dimension to exist (§15).
			ServerLevel nether = server.getLevel(net.minecraft.world.level.Level.NETHER);
			return nether != null && !nether.players().isEmpty() ? nether : server.overworld();
		}
		return server.overworld();
	}

	/**
	 * After a committed event: memory records the activity (locations,
	 * project progress, occasional new project — Phase 4) and the abstract
	 * inventory is updated (§5 resource requirements).
	 */
	private static void onCommitted(PresenceEvent event, boolean inOverworld, long gameTime) {
		lastCommittedType = event.typeId().getPath();
		// Tension cluster (§16, balance pass): a committed trace sometimes
		// means the presence is mid-task — schedule 1-3 follow-up attempts
		// seconds-to-a-minute later instead of the long quiet gap. Offline
		// catch-up (§11) keeps its own bounded schedule.
		if (pendingOfflineEvents == 0
				&& ThreadLocalRandom.current().nextDouble()
						< ConfigManager.get().clusterChance()) {
			clusterRemaining = 1 + ThreadLocalRandom.current()
					.nextInt(ConfigManager.get().clusterMaxLength());
			nextAttemptTick = gameTime + (long) (ThreadLocalRandom.current()
					.nextLong(CLUSTER_GAP_MIN_TICKS, CLUSTER_GAP_MAX_TICKS)
					* ConfigManager.get().gapFactor());
		}
		String path = event.typeId().getPath();
		BlockPos anchor = event.anchor();
		if (anchor == null) {
			return;
		}
		switch (path) {
			case "harvested_crop" -> {
				MemoryManager.onEventCommitted(anchor, LocationKind.FARM);
				MemoryManager.inventoryAdd("food", 1);
			}
			case "shaft_stub" -> {
				MemoryManager.onEventCommitted(anchor, LocationKind.MINE);
				MemoryManager.inventoryAdd("stone", 2 + java.util.concurrent.ThreadLocalRandom.current().nextInt(3));
			}
			case "small_cairn" -> {
				MemoryManager.onEventCommitted(anchor, LocationKind.WORKSTATION);
				MemoryManager.inventoryRemove("cobblestone", 1);
			}
			case "vanished_animal" -> {
				MemoryManager.onEventCommitted(anchor, LocationKind.CACHE);
				MemoryManager.inventoryAdd("food", 2);
			}
			case "door" -> MemoryManager.onEventCommitted(anchor, LocationKind.SHELTER);
			case "altered_chest" -> MemoryManager.onEventCommitted(anchor, LocationKind.CACHE);
			case "missing_torch" -> {
				MemoryManager.onEventCommitted(anchor, LocationKind.SHELTER);
				MemoryManager.inventoryAdd("torch", 1);
			}
			case "mined_spot" -> {
				MemoryManager.onEventCommitted(anchor, LocationKind.MINE);
				MemoryManager.inventoryAdd("stone", 1 + java.util.concurrent.ThreadLocalRandom.current().nextInt(2));
			}
			// Nether activity must not poison overworld memory coordinates.
			case "block_toggle" -> {
				if (inOverworld) {
					MemoryManager.onEventCommitted(anchor, LocationKind.WORKSTATION);
				}
			}
			default -> {
				if (inOverworld) {
					MemoryManager.onEventCommitted(anchor, LocationKind.ROUTE);
				}
			}
		}
	}

	/** Settling-in warm-up (§16): true for roughly the session's first hour. */
	private static boolean isWarmup() {
		return System.currentTimeMillis() - sessionStartWall < warmupWindowMs;
	}

	private static Optional<PresenceEvent> pickCandidate() {
		var types = EventTypeRegistry.all();
		if (types.isEmpty()) {
			return Optional.empty();
		}
		EventType<?> type = null;
		for (int i = 0; i < types.size(); i++) {
			EventType<?> pick = types.get(ThreadLocalRandom.current().nextInt(types.size()));
			if (pick.id().getPath().equals(lastCommittedType) && isWarmup()) {
				// First-hour variety (§16): avoid the same trace twice in a
				// row while the presence is settling in — re-roll once (§2,
				// still random which type comes next).
				pick = types.get(ThreadLocalRandom.current().nextInt(types.size()));
			}
			if (categoryEnabled(pick.id().getPath())) {
				type = pick;
				break;
			}
			DebugLogger.skipped(pick.id().getPath(), -1L, "category disabled in config");
		}
		if (type == null) {
			return Optional.empty(); // Nothing enabled: the presence rests.
		}
		long id = PersistentStateManager.allocateEventId();
		long now = System.currentTimeMillis();
		return Optional.of(type.create(id, now));
	}

	/** §12 category toggles: a disabled activity simply never happens. */
	private static boolean categoryEnabled(String path) {
		var cfg = ConfigManager.get();
		return switch (path) {
			case "altered_chest" -> cfg.storageEvents;
			case "small_cairn" -> cfg.constructionEvents;
			case "shaft_stub" -> cfg.miningEvents;
			case "vanished_animal" -> cfg.animalEvents;
			default -> cfg.ordinaryEvents;
		};
	}

	// -- §13 debug tooling (operator commands; never runs on its own) ------

	/**
	 * Forces one event right now, for playtests and demos (§13): a random
	 * trace when {@code typePath} is null, otherwise the named type. The
	 * full validation pipeline still runs — a forced event that has no
	 * legal target simply fails, which is itself diagnostic.
	 */
	public static boolean triggerEvent(ServerLevel level, String typePath) {
		if (journal == null) {
			return false; // Engine not initialized (no world running).
		}
		EventType<?> type = null;
		if (typePath == null) {
			var types = EventTypeRegistry.all();
			if (!types.isEmpty()) {
				type = types.get(ThreadLocalRandom.current().nextInt(types.size()));
			}
		} else {
			type = EventTypeRegistry.byId(TheUnseenPlayer.id(typePath)).orElse(null);
		}
		if (type == null) {
			return false;
		}
		PresenceEvent event = type.create(PersistentStateManager.allocateEventId(), System.currentTimeMillis());
		DebugLogger.proposed(event.typeId().getPath(), event.eventId());
		if (event.run(level, journal)) {
			DebugLogger.committed(event.typeId().getPath(), event.eventId(),
					event.anchor(), level.dimension().identifier().toString());
			onCommitted(event, level.dimension() == net.minecraft.world.level.Level.OVERWORLD,
					level.getGameTime());
			// Follow the forced trace with the normal cluster delay, so the
			// natural scheduler does not fire on top of the script (§16).
			nextAttemptTick = level.getGameTime() + (long) (ThreadLocalRandom.current()
					.nextLong(CLUSTER_GAP_MIN_TICKS, CLUSTER_GAP_MAX_TICKS) * ConfigManager.get().gapFactor());
			return true;
		}
		DebugLogger.skipped(event.typeId().getPath(), event.eventId(),
				"validation or execution failed");
		return false;
	}

	/** §13: clear cluster chains and reset to a normal quiet gap. */
	public static void silence(ServerLevel level) {
		clusterRemaining = 0;
		pendingOfflineEvents = 0;
		nextAttemptTick = level.getGameTime() + randomGap();
		DebugLogger.event("debug silence: event schedule reset");
	}

	/** §13: one-line scheduler snapshot for /unseen status. */
	public static String statusLine(ServerLevel level) {
		long now = level.getGameTime();
		long in = nextAttemptTick == Long.MIN_VALUE ? -1 : Math.max(0, nextAttemptTick - now) / 20;
		long warmupLeft = Math.max(0, warmupWindowMs - (System.currentTimeMillis() - sessionStartWall)) / 60_000;
		return "next event in " + in + "s, cluster follow-ups " + clusterRemaining
				+ ", last type " + (lastCommittedType == null ? "none" : lastCommittedType)
				+ ", warm-up " + (isWarmup() ? warmupLeft + " min left" : "over");
	}
}
