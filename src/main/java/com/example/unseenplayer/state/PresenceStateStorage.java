package com.example.unseenplayer.state;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import com.example.unseenplayer.TheUnseenPlayer;

/**
 * Read/write layer for {@link PresenceStateData}: compressed NBT at
 * {@code <world>/data/theunseenplayer/presence_state.nbt}.
 *
 * Writes are atomic (temp file + atomic move) so a crash mid-write can never
 * corrupt the previous state — the mod depends on this file surviving
 * unclean shutdowns to drive offline simulation correctly.
 */
public final class PresenceStateStorage {
	private static final String DATA_DIR = "theunseenplayer";
	private static final String FILE_NAME = "presence_state.nbt";

	private static final String TAG_VERSION = "DataVersion";
	private static final String TAG_WORLD_ID = "WorldId";
	private static final String TAG_LAST_SIMULATION = "LastSimulationTimestamp";
	private static final String TAG_LAST_EVENT_ID = "LastEventId";
	private static final String TAG_LAST_EVENT_TIME = "LastEventTimestamp";

	private PresenceStateStorage() {
	}

	public static Path resolveFile(MinecraftServer server) {
		return server.getWorldPath(LevelResource.DATA)
				.resolve(DATA_DIR)
				.resolve(FILE_NAME);
	}

	public static void write(MinecraftServer server, PresenceStateData data) throws IOException {
		Path target = resolveFile(server);
		Files.createDirectories(target.getParent());

		CompoundTag tag = new CompoundTag();
		tag.putInt(TAG_VERSION, data.dataVersion());
		tag.putString(TAG_WORLD_ID, data.worldId().toString());
		tag.putLong(TAG_LAST_SIMULATION, data.lastSimulationTimestamp());
		tag.putLong(TAG_LAST_EVENT_ID, data.lastEventId());
		tag.putLong(TAG_LAST_EVENT_TIME, data.lastEventTimestamp());

		Path temp = target.resolveSibling(FILE_NAME + ".tmp");
		NbtIo.writeCompressed(tag, temp);
		try {
			Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	public static Optional<PresenceStateData> read(MinecraftServer server) {
		Path file = resolveFile(server);
		if (!Files.isRegularFile(file)) {
			return Optional.empty();
		}
		try {
			CompoundTag tag = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
			int version = tag.getIntOr(TAG_VERSION, 0);
			if (version > PresenceStateData.CURRENT_DATA_VERSION) {
				TheUnseenPlayer.LOGGER.warn(
						"[The Unseen Player] World state was written by a newer version ({} > {}); using defaults.",
						version, PresenceStateData.CURRENT_DATA_VERSION);
				return Optional.empty();
			}
			UUID worldId = UUID.fromString(tag.getStringOr(TAG_WORLD_ID, ""));
			return Optional.of(new PresenceStateData(
					version,
					worldId,
					tag.getLongOr(TAG_LAST_SIMULATION, 0L),
					tag.getLongOr(TAG_LAST_EVENT_ID, 0L),
					tag.getLongOr(TAG_LAST_EVENT_TIME, 0L)
			));
		} catch (Exception e) {
			// Corrupt file: back it up and start fresh rather than crashing the
			// server. The presence rebuilds its understanding over time (imperfect
			// memory is part of the design, §3).
			TheUnseenPlayer.LOGGER.error(
					"[The Unseen Player] Failed to read world state; backing up and starting fresh.", e);
			try {
				Files.move(file, file.resolveSibling(FILE_NAME + ".corrupt"),
						StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException io) {
				TheUnseenPlayer.LOGGER.error("[The Unseen Player] Could not move corrupt state file.", io);
			}
			return Optional.empty();
		}
	}
}
