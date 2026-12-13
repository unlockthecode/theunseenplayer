package com.example.unseenplayer.memory;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import com.example.unseenplayer.TheUnseenPlayer;

/**
 * Read/write layer for {@link PresenceMemoryData}: compressed NBT at
 * {@code <world>/data/theunseenplayer/presence_memory.nbt}.
 *
 * Same atomic-write and corrupt-backup strategy as the world state file:
 * a lost or corrupt memory file degrades gracefully — the presence simply
 * "forgets" and rebuilds its understanding over time (§6), it never crashes
 * the world.
 */
public final class PresenceMemoryStorage {
	private static final String DATA_DIR = "theunseenplayer";
	private static final String FILE_NAME = "presence_memory.nbt";

	private PresenceMemoryStorage() {
	}

	public static Path resolveFile(MinecraftServer server) {
		return server.getWorldPath(LevelResource.DATA)
				.resolve(DATA_DIR)
				.resolve(FILE_NAME);
	}

	public static void write(MinecraftServer server, PresenceMemoryData data) throws IOException {
		Path target = resolveFile(server);
		Files.createDirectories(target.getParent());
		Path temp = target.resolveSibling(FILE_NAME + ".tmp");
		NbtIo.writeCompressed(data.toNbt(), temp);
		try {
			Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	public static Optional<PresenceMemoryData> read(MinecraftServer server) {
		Path file = resolveFile(server);
		if (!Files.isRegularFile(file)) {
			return Optional.empty();
		}
		try {
			CompoundTag tag = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
			PresenceMemoryData data = PresenceMemoryData.fromNbt(tag);
			if (data == null) {
				TheUnseenPlayer.LOGGER.warn(
						"[The Unseen Player] Memory was written by a newer version; starting fresh.");
				return Optional.empty();
			}
			return Optional.of(data);
		} catch (Exception e) {
			TheUnseenPlayer.LOGGER.error(
					"[The Unseen Player] Failed to read memory; backing up and starting fresh.", e);
			try {
				Files.move(file, file.resolveSibling(FILE_NAME + ".corrupt"),
						StandardCopyOption.REPLACE_EXISTING);
			} catch (IOException io) {
				TheUnseenPlayer.LOGGER.error("[The Unseen Player] Could not move corrupt memory file.", io);
			}
			return Optional.empty();
		}
	}
}
