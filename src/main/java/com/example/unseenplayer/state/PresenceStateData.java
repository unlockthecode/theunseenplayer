package com.example.unseenplayer.state;

import java.util.UUID;

/**
 * Immutable snapshot of the presence's persistent, world-specific state.
 *
 * Stored as compressed NBT in the world's data directory
 * ({@code data/theunseenplayer/presence_state.nbt}) — deliberately NOT a
 * vanilla {@code SavedData}, so the format is fully under our control and
 * cannot be corrupted by unrelated datafixers.
 *
 * Server-authoritative by design (design doc §15, multiplayer preparation):
 * all persistence flows through the integrated server's world directory.
 *
 * @param dataVersion              internal schema version of this record
 * @param worldId                  stable random ID generated once per world,
 *                                 later used to detect copied world folders
 * @param lastSimulationTimestamp  epoch millis (UTC) of the last persist
 * @param lastEventId              monotonic counter; event IDs are allocated
 *                                 by incrementing this before use, so a crash
 *                                 can never re-issue an ID that was used
 * @param lastEventTimestamp       epoch millis (UTC) of the most recent
 *                                 committed event, for offline-simulation
 *                                 bookkeeping (Phase 5)
 */
public record PresenceStateData(
		int dataVersion,
		UUID worldId,
		long lastSimulationTimestamp,
		long lastEventId,
		long lastEventTimestamp
) {
	public static final int CURRENT_DATA_VERSION = 1;

	public static PresenceStateData createNew(long nowMillis) {
		return new PresenceStateData(
				CURRENT_DATA_VERSION,
				UUID.randomUUID(),
				nowMillis,
				0L,
				0L
		);
	}

	public PresenceStateData withLastSimulationTimestamp(long nowMillis) {
		return new PresenceStateData(dataVersion, worldId, nowMillis, lastEventId, lastEventTimestamp);
	}

	public PresenceStateData withAllocatedEventId(long newLastEventId, long nowMillis) {
		return new PresenceStateData(dataVersion, worldId, lastSimulationTimestamp, newLastEventId, lastEventTimestamp);
	}

	public PresenceStateData withCommittedEvent(long nowMillis) {
		return new PresenceStateData(dataVersion, worldId, nowMillis, lastEventId, nowMillis);
	}
}
