package com.example.unseenplayer.event;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

import com.example.unseenplayer.TheUnseenPlayer;

/**
 * Write-ahead journal for non-terminal events, persisted at
 * {@code <world>/data/theunseenplayer/event_journal.nbt}.
 *
 * An event enters the journal the moment it transitions to EXECUTING and
 * leaves it when it reaches COMMITTED or FAILED. On startup, whatever
 * remains was interrupted mid-execution by a crash and is rolled back from
 * its undo snapshots (design doc §16 — interrupted simulation recovery).
 */
public final class EventJournal {
	private static final String DATA_DIR = "theunseenplayer";
	private static final String FILE_NAME = "event_journal.nbt";

	private final Path file;
	private final List<PresenceEvent> open = new ArrayList<>();

	private EventJournal(Path file) {
		this.file = file;
	}

	public static Path resolveFile(MinecraftServer server) {
		return server.getWorldPath(LevelResource.DATA)
				.resolve(DATA_DIR)
				.resolve(FILE_NAME);
	}

	/**
	 * Recovers any journal left over from a previous session, rolls back
	 * interrupted mutations, and returns an empty journal for this session.
	 *
	 * @param registries {@code server.registryAccess()}
	 */
	public static EventJournal recoverAndOpen(MinecraftServer server, HolderGetter.Provider registries) {
		Path file = resolveFile(server);
		EventJournal journal = new EventJournal(file);
		if (!Files.isRegularFile(file)) {
			return journal;
		}
		List<PresenceEvent> interrupted;
		try {
			CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
			interrupted = EventTypeRegistry.loadEvents(root.getListOrEmpty("Journal"), registries);
		} catch (Exception e) {
			TheUnseenPlayer.LOGGER.error(
					"[The Unseen Player] Could not read event journal; rolling forward without it.", e);
			backUp(file);
			return journal;
		}
		int rolledBack = 0;
		for (PresenceEvent event : interrupted) {
			if (event.state() == EventState.EXECUTING) {
				try {
					// Roll back in the dimension the event was journal-logged
					// against (Phase 6); unknown dimensions fall back to the
					// overworld, which matches every pre-Phase-6 journal.
					ServerLevel target = resolveLevel(server, event.dimensionId());
					if (target != null) {
						rollback(target, event);
						rolledBack++;
					}
				} catch (Exception e) {
					TheUnseenPlayer.LOGGER.error(
							"[The Unseen Player] Recovery rollback failed for event {}", event.eventId(), e);
				}
			}
		}
		TheUnseenPlayer.LOGGER.info(
				"[The Unseen Player] Event journal recovered: {} interrupted event(s), {} rolled back.",
				interrupted.size(), rolledBack);
		journal.persistEmpty();
		return journal;
	}

	private static ServerLevel resolveLevel(MinecraftServer server, String dimensionId) {
		for (ServerLevel level : server.getAllLevels()) {
			if (level.dimension().identifier().toString().equals(dimensionId)) {
				return level;
			}
		}
		return server.overworld();
	}

	// Rollback needs package access to undoSnapshots; delegate through the
	// event itself to keep that list private.
	private static void rollback(ServerLevel level, PresenceEvent event) {
		event.performRollback(level);
	}

	private static void backUp(Path file) {
		try {
			Files.move(file, file.resolveSibling(FILE_NAME + ".corrupt"),
					StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException io) {
			TheUnseenPlayer.LOGGER.error("[The Unseen Player] Could not move corrupt journal file.", io);
		}
	}

	/**
	 * Adds or updates the entry for this event (removes terminal events) and
	 * rewrites the journal file. Whole-file rewrite is fine: the journal only
	 * ever holds a handful of non-terminal events.
	 */
	public synchronized void record(PresenceEvent event) {
		open.removeIf(e -> e.eventId() == event.eventId());
		if (event.state() == EventState.EXECUTING) {
			open.add(event);
		}
		persist();
	}

	public synchronized int dropIf(Predicate<PresenceEvent> condition) {
		int before = open.size();
		open.removeIf(condition);
		if (open.size() != before) {
			persist();
		}
		return before - open.size();
	}

	private void persistEmpty() {
		persist();
	}

	private synchronized void persist() {
		try {
			Files.createDirectories(file.getParent());
			CompoundTag root = new CompoundTag();
			root.put("Journal", EventTypeRegistry.saveEvents(List.copyOf(open)));
			Path temp = file.resolveSibling(FILE_NAME + ".tmp");
			NbtIo.writeCompressed(root, temp);
			try {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (Exception e) {
			TheUnseenPlayer.LOGGER.error("[The Unseen Player] Failed to persist event journal.", e);
		}
	}
}
