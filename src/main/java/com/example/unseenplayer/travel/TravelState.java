package com.example.unseenplayer.travel;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

/**
 * The presence's simulated location and current journey (design doc §7).
 *
 * Purely abstract: no chunk is ever loaded to simulate travel. A journey is
 * just (from, to, arrival time in real milliseconds); while the world is
 * closed, elapsed real time advances it.
 *
 * {@code destination == BlockPos.ZERO} means "not traveling".
 */
public record TravelState(
		BlockPos simulatedPos,
		String simulatedDimension,
		BlockPos destination,
		String destinationDimension,
		long departureTimestamp,
		long arrivalTimestamp) {

	public static final String OVERWORLD = "minecraft:overworld";
	public static final TravelState IDLE_OVERWORLD_SPAWN =
			new TravelState(BlockPos.ZERO, OVERWORLD, BlockPos.ZERO, OVERWORLD, 0L, 0L);

	public boolean isTraveling(long now) {
		return !destination.equals(BlockPos.ZERO) && arrivalTimestamp > now;
	}

	public boolean hasArrived(long now) {
		return !destination.equals(BlockPos.ZERO) && arrivalTimestamp <= now;
	}

	public TravelState arrive(long now) {
		// Arrival lands approximately at the destination; exact coordinates
		// are only needed when actually interacting with blocks (§7).
		return new TravelState(destination, destinationDimension, BlockPos.ZERO, destinationDimension, 0L, 0L);
	}

	public CompoundTag toNbt() {
		CompoundTag tag = new CompoundTag();
		tag.putLong("SimulatedPos", simulatedPos.asLong());
		tag.putString("SimulatedDimension", simulatedDimension);
		tag.putLong("Destination", destination.asLong());
		tag.putString("DestinationDimension", destinationDimension);
		tag.putLong("Departure", departureTimestamp);
		tag.putLong("Arrival", arrivalTimestamp);
		return tag;
	}

	public static TravelState fromNbt(CompoundTag tag) {
		return new TravelState(
				BlockPos.of(tag.getLongOr("SimulatedPos", 0L)),
				tag.getStringOr("SimulatedDimension", OVERWORLD),
				BlockPos.of(tag.getLongOr("Destination", 0L)),
				tag.getStringOr("DestinationDimension", OVERWORLD),
				tag.getLongOr("Departure", 0L),
				tag.getLongOr("Arrival", 0L));
	}
}
