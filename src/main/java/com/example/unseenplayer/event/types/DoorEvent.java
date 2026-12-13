package com.example.unseenplayer.event.types;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.HolderGetter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.event.EventTargetFinder;
import com.example.unseenplayer.event.EventType;
import com.example.unseenplayer.event.PresenceEvent;

/**
 * "A door left open." Toggles a door's open state somewhere the player is
 * bound to walk past later. One of the smallest believable disturbances —
 * and the one that reads most like another survivor's carelessness (§5).
 */
public final class DoorEvent extends PresenceEvent {
	public static final Identifier TYPE_ID = TheUnseenPlayer.id("door");
	public static final EventType<DoorEvent> TYPE = EventType.of(TYPE_ID, DoorEvent::new);

	private BlockPos target;

	private DoorEvent(long eventId, long createdTimestamp) {
		super(eventId, createdTimestamp);
	}

	@Override
	public Identifier typeId() {
		return TYPE_ID;
	}

	@Override
	public BlockPos anchor() {
		return target;
	}

	@Override
	protected boolean prepare(ServerLevel level) {
		target = EventTargetFinder.findDoor(level).orElse(null);
		return target != null;
	}

	@Override
	protected boolean validateSelf(ServerLevel level) {
		if (!(level.getBlockState(target).getBlock() instanceof DoorBlock)) {
			return false;
		}
		// Never touch a door whose other half is missing (broken by the
		// player between selection and execution).
		return level.getBlockState(target.below()).getBlock() instanceof DoorBlock
				|| level.getBlockState(target.above()).getBlock() instanceof DoorBlock;
	}

	@Override
	protected void executeSelf(ServerLevel level) {
		// The lower half owns the door state in vanilla; toggle from there.
		BlockPos statePos = level.getBlockState(target.below()).getBlock() instanceof DoorBlock
				? target.below() : target;
		BlockState doorState = level.getBlockState(statePos);
		boolean open = doorState.getValueOrElse(DoorBlock.OPEN, false);
		mutate(level, statePos, lvl ->
				lvl.setBlock(statePos, doorState.setValue(DoorBlock.OPEN, !open), 3));
	}

	@Override
	protected CompoundTag saveSelf(CompoundTag tag) {
		if (target != null) {
			tag.putLong("Target", target.asLong());
		}
		return tag;
	}

	@Override
	protected void restoreSelf(CompoundTag tag, HolderGetter.Provider registries) {
		long pos = tag.getLongOr("Target", 0L);
		target = pos == 0 ? null : BlockPos.of(pos);
	}

	@Override
	public String toString() {
		return "DoorEvent{" + eventId() + " -> " + target + "}";
	}
}
