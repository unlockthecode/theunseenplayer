package com.example.unseenplayer.event;

import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import net.minecraft.server.MinecraftServer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.memory.LocationKind;
import com.example.unseenplayer.memory.MemoryManager;
import com.example.unseenplayer.state.PersistentStateManager;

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
	 * Minimum gap between event attempts: 10 minutes of game time.
	 */
	private static final int MIN_GAP_TICKS = 20 * 60 * 10;
	/** Maximum gap: up to ~50 minutes, so quiet periods are the norm. */
	private static final int MAX_GAP_TICKS = 20 * 60 * 50;

	private static boolean scheduled;
	private static long nextAttemptTick = Long.MIN_VALUE;
	private static EventJournal journal;

	private EventEngine() {
	}

	public static void initialize(MinecraftServer server) {
		journal = EventJournal.recoverAndOpen(server, server.registryAccess());
		ServerLevel overworld = server.overworld();
		nextAttemptTick = (overworld == null ? 0 : overworld.getGameTime()) + randomGap();
		if (!scheduled) {
			ServerTickEvents.END_SERVER_TICK.register(EventEngine::tick);
			scheduled = true;
		}
	}

	private static long randomGap() {
		// Uniform in [min, max] — no fixed rhythm to learn.
		return ThreadLocalRandom.current().nextLong(MIN_GAP_TICKS, MAX_GAP_TICKS);
	}

	private static void tick(MinecraftServer server) {
		ServerLevel overworld = server.overworld();
		if (overworld == null || overworld.players().isEmpty()) {
			return;
		}
		long now = overworld.getGameTime();
		if (now < nextAttemptTick) {
			return;
		}
		nextAttemptTick = now + randomGap();

		journal.dropIf(e -> e.state() != EventState.EXECUTING);
		Optional<PresenceEvent> candidate = pickCandidate();
		if (candidate.isEmpty()) {
			return;
		}
		PresenceEvent event = candidate.get();
		if (event.run(overworld, journal)) {
			onCommitted(event);
		}
	}

	/**
	 * After a committed event: memory records the activity (locations,
	 * project progress, occasional new project — Phase 4) and the abstract
	 * inventory is updated (§5 resource requirements).
	 */
	private static void onCommitted(PresenceEvent event) {
		String path = event.typeId().getPath();
		BlockPos anchor = event.anchor();
		if (anchor == null) {
			return;
		}
		switch (path) {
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
			default -> MemoryManager.onEventCommitted(anchor, LocationKind.ROUTE);
		}
	}

	private static Optional<PresenceEvent> pickCandidate() {
		var types = EventTypeRegistry.all();
		if (types.isEmpty()) {
			return Optional.empty();
		}
		EventType<?> type = types.get(ThreadLocalRandom.current().nextInt(types.size()));
		long id = PersistentStateManager.allocateEventId();
		long now = System.currentTimeMillis();
		return Optional.of(type.create(id, now));
	}
}
