package com.example.unseenplayer.event;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.state.PersistentStateManager;

/**
 * Base class for everything the presence does to the world (design doc §15).
 *
 * Contract for subclasses:
 * <ul>
 *   <li>{@link #validateSelf} must pass before ANY mutation happens; the
 *       non-negotiable rules (§2) are enforced globally by
 *       {@link EventValidator} before it is called.</li>
 *   <li>Every world mutation must go through {@link #mutate}, which snapshots
 *       each touched block before changing it.</li>
 *   <li>{@link #restoreSelf} must rebuild dynamic state purely from NBT —
 *       no live world access (journal deserialization happens before play).</li>
 * </ul>
 *
 * Events are executed on the server thread only.
 */
public abstract class PresenceEvent {
	private final long eventId;
	private final long createdTimestamp;
	private EventState state = EventState.PROPOSED;
	private String dimensionId = "minecraft:overworld";

	/** Snapshots of every block touched by this event, for rollback. */
	private final List<BlockSnapshot> undoSnapshots = new ArrayList<>();

	protected PresenceEvent(long eventId, long createdTimestamp) {
		this.eventId = eventId;
		this.createdTimestamp = createdTimestamp;
	}

	public abstract Identifier typeId();

	/**
	 * Representative position of this event, used for the global safety
	 * rules (player distance, chunk loaded). Multi-block events return
	 * their center; the anchor alone must be a real world position.
	 */
	public abstract net.minecraft.core.BlockPos anchor();

	/**
	 * Discovers this event's concrete target in the world (e.g. picks a
	 * door). Called once before validation; returning false aborts the event
	 * silently — the presence simply "decided not to".
	 */
	protected abstract boolean prepare(ServerLevel level);

	/** Additional per-event validation; base rules already ran. */
	protected abstract boolean validateSelf(ServerLevel level);

	/** Performs the event's world changes, exclusively via {@link #mutate}. */
	protected abstract void executeSelf(ServerLevel level);

	/** Restores dynamic subclass state from NBT. Default: nothing to restore. */
	protected void restoreSelf(CompoundTag tag, HolderGetter.Provider registries) {
	}

	/**
	 * Best-effort reversal of this event's changes using the undo snapshots.
	 * Used by startup recovery and failure rollback; must not throw.
	 */
	protected void rollback(ServerLevel level) {
		for (BlockSnapshot snapshot : undoSnapshots) {
			try {
				snapshot.restore(level);
			} catch (Exception e) {
				TheUnseenPlayer.LOGGER.error(
						"[The Unseen Player] Rollback failed at {} for event {}",
						snapshot.pos(), eventId, e);
			}
		}
	}

	/** Dimension this event targets; set by {@link #run} before prepare. */
	public final String dimensionId() {
		return dimensionId;
	}

	public final long eventId() {
		return eventId;
	}

	public final long createdTimestamp() {
		return createdTimestamp;
	}

	public final EventState state() {
		return state;
	}

	/**
	 * Runs the full lifecycle: base validation -> subclass validation ->
	 * journal -> execute -> commit. Returns false if any validation failed.
	 */
	public final boolean run(ServerLevel level, EventJournal journal) {
		if (state != EventState.PROPOSED) {
			return false;
		}
		// Remember which level the event belongs to: journal recovery after
		// a crash must roll back in the SAME dimension (Phase 6, §14).
		dimensionId = level.dimension().identifier().toString();
		if (!prepare(level) || !EventValidator.validate(level, this) || !validateSelf(level)) {
			return false;
		}
		// Journal BEFORE the first mutation so a crash mid-execute is
		// recoverable; the journal entry is dropped on commit.
		state = EventState.EXECUTING;
		journal.record(this);
		try {
			executeSelf(level);
		} catch (Exception e) {
			TheUnseenPlayer.LOGGER.error("[The Unseen Player] Event {} failed during execution", eventId, e);
			rollback(level);
			state = EventState.FAILED;
			journal.record(this);
			return false;
		}
		state = EventState.COMMITTED;
		journal.record(this);
		PersistentStateManager.commitEvent();
		return true;
	}

	/** Package bridge for {@link EventJournal} startup recovery. */
	final void performRollback(ServerLevel level) {
		rollback(level);
	}

	/** The ONLY sanctioned way to change the world from inside an event. */
	protected final void mutate(ServerLevel level, BlockPos pos, BlockChange change) {
		undoSnapshots.add(BlockSnapshot.capture(level, pos));
		change.apply(level);
	}

	/** A single-block world change applied after its snapshot was taken. */
	@FunctionalInterface
	protected interface BlockChange {
		void apply(ServerLevel level);
	}

	// -- serialization -----------------------------------------------------

	public final CompoundTag save() {
		CompoundTag tag = new CompoundTag();
		tag.putLong("EventId", eventId);
		tag.putLong("Created", createdTimestamp);
		tag.putString("Type", typeId().toString());
		tag.putString("State", state.name());
		tag.putString("Dimension", dimensionId);
		ListTag snapshots = new ListTag();
		for (BlockSnapshot snapshot : undoSnapshots) {
			snapshots.add(snapshot.save());
		}
		tag.put("Undo", snapshots);
		return saveSelf(tag);
	}

	/** Restores base fields from NBT (state + undo snapshots). */
	public final void restoreBase(CompoundTag tag, HolderGetter.Provider registries) {
		state = EventState.valueOf(tag.getStringOr("State", EventState.EXECUTING.name()));
		dimensionId = tag.getStringOr("Dimension", "minecraft:overworld");
		undoSnapshots.clear();
		for (Tag snapshotTag : tag.getListOrEmpty("Undo")) {
			undoSnapshots.add(BlockSnapshot.load((CompoundTag) snapshotTag, registries));
		}
		restoreSelf(tag, registries);
	}

	/** Hook for subclass-specific serialization. Default: nothing to save. */
	protected CompoundTag saveSelf(CompoundTag tag) {
		return tag;
	}
}
