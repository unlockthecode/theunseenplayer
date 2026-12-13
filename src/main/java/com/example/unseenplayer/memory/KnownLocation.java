package com.example.unseenplayer.memory;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

/**
 * A location the presence "knows": where it has been active before. Memory
 * is imperfect — locations are forgotten over time and the position is only
 * as precise as the activity that created it (§6).
 */
public record KnownLocation(
		long id,
		LocationKind kind,
		BlockPos pos,
		String dimension,
		long firstSeenTimestamp,
		long lastSeenTimestamp,
		int visits) {

	public KnownLocation withVisit(long now) {
		return new KnownLocation(id, kind, pos, dimension, firstSeenTimestamp, now, visits + 1);
	}

	public CompoundTag toNbt() {
		CompoundTag tag = new CompoundTag();
		tag.putLong("Id", id);
		tag.putString("Kind", kind.name());
		tag.putLong("Pos", pos.asLong());
		tag.putString("Dimension", dimension);
		tag.putLong("FirstSeen", firstSeenTimestamp);
		tag.putLong("LastSeen", lastSeenTimestamp);
		tag.putInt("Visits", visits);
		return tag;
	}

	public static KnownLocation fromNbt(CompoundTag tag) {
		return new KnownLocation(
				tag.getLongOr("Id", 0L),
				parseKind(tag.getStringOr("Kind", LocationKind.ROUTE.name())),
				BlockPos.of(tag.getLongOr("Pos", 0L)),
				tag.getStringOr("Dimension", "minecraft:overworld"),
				tag.getLongOr("FirstSeen", 0L),
				tag.getLongOr("LastSeen", 0L),
				tag.getIntOr("Visits", 0));
	}

	private static LocationKind parseKind(String name) {
		try {
			return LocationKind.valueOf(name);
		} catch (IllegalArgumentException e) {
			return LocationKind.ROUTE;
		}
	}
}
