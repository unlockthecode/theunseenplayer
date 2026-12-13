package com.example.unseenplayer.state;

import java.util.Optional;

import net.minecraft.server.MinecraftServer;

import com.example.unseenplayer.TheUnseenPlayer;

/**
 * Facade for all persistent state access. Owns the in-memory copy of
 * {@link PresenceStateData}, loads it on server start, persists it on server
 * stop, and hands out event IDs.
 *
 * Callers outside the {@code state} package must go through this class —
 * they never touch the storage or raw records directly.
 */
public final class PersistentStateManager {
	private static PersistentStateManager instance;

	private MinecraftServer server;
	private PresenceStateData state;

	/**
	 * Loads (or initializes) state at SERVER_STARTED, when the overworld's
	 * storage is guaranteed available.
	 */
	public static void onServerStarted(MinecraftServer server) {
		instance = new PersistentStateManager(server);
		instance.logStartup();
	}

	public static void onServerStopping(MinecraftServer server) {
		if (instance != null) {
			instance.persist();
			instance = null;
		}
	}

	/** Current state; {@code empty} before server start or after stop. */
	public static Optional<PresenceStateData> current() {
		return instance == null ? Optional.empty() : Optional.ofNullable(instance.state);
	}

	/**
	 * Allocates a unique event ID. IDs are persisted BEFORE use (callers must
	 * call {@link #persist()} once the event is committed), so an unclean
	 * shutdown can only ever skip IDs, never re-issue one.
	 */
	public static long allocateEventId() {
		PersistentStateManager mgr = requireInstance();
		mgr.state = mgr.state.withAllocatedEventId(mgr.state.lastEventId() + 1, System.currentTimeMillis());
		return mgr.state.lastEventId();
	}

	/**
	 * Elapsed real-world time since the last simulation timestamp (§11).
	 * Negative values (system clock moved back) clamp to zero. The offline
	 * simulator must call {@link #markSimulated(long)} once it has applied
	 * the elapsed time.
	 */
	public static long consumeElapsedMillis() {
		PersistentStateManager mgr = requireInstance();
		long elapsed = System.currentTimeMillis() - mgr.state.lastSimulationTimestamp();
		return Math.max(0, elapsed);
	}

	/** Commits the elapsed-time consumption and persists (§11 step 7). */
	public static void markSimulated(long now) {
		PersistentStateManager mgr = requireInstance();
		mgr.state = mgr.state.withLastSimulationTimestamp(now);
		mgr.persist();
	}

	/** Marks an event as committed and persists immediately (crash-safe). */
	public static void commitEvent() {
		PersistentStateManager mgr = requireInstance();
		mgr.state = mgr.state.withCommittedEvent(System.currentTimeMillis());
		mgr.persist();
	}

	public static void persist() {
		PersistentStateManager mgr = requireInstance();
		try {
			PresenceStateStorage.write(mgr.server, mgr.state);
		} catch (Exception e) {
			TheUnseenPlayer.LOGGER.error("[The Unseen Player] Failed to persist world state.", e);
		}
	}

	private static PersistentStateManager requireInstance() {
		if (instance == null) {
			throw new IllegalStateException("The Unseen Player state accessed outside the server lifecycle");
		}
		return instance;
	}

	private PersistentStateManager(MinecraftServer server) {
		this.server = server;
		this.state = loadOrInit(server);
	}

	private PresenceStateData loadOrInit(MinecraftServer server) {
		long now = System.currentTimeMillis();
		Optional<PresenceStateData> loaded = PresenceStateStorage.read(server);
		if (loaded.isEmpty()) {
			PresenceStateData fresh = PresenceStateData.createNew(now);
			state = fresh;
			// Write directly: persist() requires the static instance, which
			// is not assigned until after this constructor returns (Phase 9
			// disposable-world test caught the fresh-world crash here).
			try {
				PresenceStateStorage.write(server, fresh);
			} catch (Exception e) {
				TheUnseenPlayer.LOGGER.error(
						"[The Unseen Player] Failed to write initial world state.", e);
			}
			return fresh;
		}
		PresenceStateData existing = loaded.get();
		// Migration hook: dataVersion < CURRENT_DATA_VERSION upgrades land here.
		// NOTE: lastSimulationTimestamp is NOT bumped here — the offline
		// simulator consumes the previous timestamp to compute elapsed real
		// time (§11), then calls markSimulated().
		state = existing;
		return state;
	}

	private void logStartup() {
		long now = System.currentTimeMillis();
		long idleMillis = now - state.lastEventTimestamp();
		TheUnseenPlayer.LOGGER.info(
				"[The Unseen Player] World state loaded: worldId={}, eventIds issued={}, last event {}ms ago.",
				state.worldId(), state.lastEventId(), state.lastEventTimestamp() == 0 ? -1 : idleMillis);
	}
}
