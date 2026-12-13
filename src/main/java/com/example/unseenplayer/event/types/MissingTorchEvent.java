package com.example.unseenplayer.event.types;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.HolderGetter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BaseTorchBlock;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.event.EventTargetFinder;
import com.example.unseenplayer.event.EventType;
import com.example.unseenplayer.event.PresenceEvent;

/**
 * "A missing torch." A light source quietly disappears from somewhere the
 * player has lit up. No drops are spawned: the presence "takes" it, and the
 * darkness that follows is the entire message (§5 ordinary disturbances).
 */
public final class MissingTorchEvent extends PresenceEvent {
	public static final Identifier TYPE_ID = TheUnseenPlayer.id("missing_torch");
	public static final EventType<MissingTorchEvent> TYPE = EventType.of(TYPE_ID, MissingTorchEvent::new);

	private BlockPos target;

	private MissingTorchEvent(long eventId, long createdTimestamp) {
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
		target = EventTargetFinder.findTorch(level).orElse(null);
		return target != null;
	}

	@Override
	protected boolean validateSelf(ServerLevel level) {
		return level.getBlockState(target).getBlock() instanceof BaseTorchBlock;
	}

	@Override
	protected void executeSelf(ServerLevel level) {
		mutate(level, target, lvl -> lvl.removeBlock(target, true));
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
		return "MissingTorchEvent{" + eventId() + " -> " + target + "}";
	}
}
