package com.example.unseenplayer.memory;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

/**
 * A project the presence is (or was) working on. Projects are the backbone
 * of believable history: abandoned projects remain part of the world (§17
 * simulation tests), and there is always at most one active project (§3).
 */
public record ProjectRecord(
		long id,
		ProjectKind kind,
		BlockPos anchor,
		String dimension,
		Status status,
		int progress,
		int goal,
		long startedTimestamp,
		long endedTimestamp) {

	public enum Status {
		ACTIVE,
		ABANDONED,
		COMPLETED
	}

	public ProjectRecord withProgress(int newProgress, long now) {
		return new ProjectRecord(id, kind, anchor, dimension, status, newProgress, goal, startedTimestamp, endedTimestamp);
	}

	public ProjectRecord withStatus(Status newStatus, long now) {
		return new ProjectRecord(id, kind, anchor, dimension, newStatus, progress, goal, startedTimestamp, now);
	}

	public CompoundTag toNbt() {
		CompoundTag tag = new CompoundTag();
		tag.putLong("Id", id);
		tag.putString("Kind", kind.name());
		tag.putLong("Anchor", anchor.asLong());
		tag.putString("Dimension", dimension);
		tag.putString("Status", status.name());
		tag.putInt("Progress", progress);
		tag.putInt("Goal", goal);
		tag.putLong("Started", startedTimestamp);
		tag.putLong("Ended", endedTimestamp);
		return tag;
	}

	public static ProjectRecord fromNbt(CompoundTag tag) {
		Status status;
		try {
			status = Status.valueOf(tag.getStringOr("Status", Status.ABANDONED.name()));
		} catch (IllegalArgumentException e) {
			status = Status.ABANDONED;
		}
		ProjectKind kind;
		try {
			kind = ProjectKind.valueOf(tag.getStringOr("Kind", ProjectKind.SHELTER.name()));
		} catch (IllegalArgumentException e) {
			kind = ProjectKind.SHELTER;
		}
		return new ProjectRecord(
				tag.getLongOr("Id", 0L),
				kind,
				BlockPos.of(tag.getLongOr("Anchor", 0L)),
				tag.getStringOr("Dimension", "minecraft:overworld"),
				status,
				tag.getIntOr("Progress", 0),
				tag.getIntOr("Goal", 1),
				tag.getLongOr("Started", 0L),
				tag.getLongOr("Ended", 0L));
	}
}
