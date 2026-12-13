package com.example.unseenplayer.event.types;

import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.event.EventTargetFinder;
import com.example.unseenplayer.event.EventType;
import com.example.unseenplayer.event.PresenceEvent;

/**
 * Left-open things (§8.3, §8.8): a barrel lid, fence gate, or trapdoor the
 * presence passed through and didn't shut. Same shape as {@link DoorEvent}:
 * one boolean property flipped, snapshot-restored on rollback.
 */
public final class BlockPropertyToggleEvent extends PresenceEvent {
	public static final Identifier TYPE_ID = TheUnseenPlayer.id("block_toggle");
	public static final EventType<BlockPropertyToggleEvent> TYPE =
			EventType.of(TYPE_ID, BlockPropertyToggleEvent::new);

	private BlockPos target;

	private BlockPropertyToggleEvent(long eventId, long createdTimestamp) {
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
		int roll = ThreadLocalRandom.current().nextInt(3);
		target = switch (roll) {
			case 0 -> EventTargetFinder.findNearby(level, (lvl, pos, state) ->
					state.getBlock() instanceof BarrelBlock && !state.getValue(BarrelBlock.OPEN)).orElse(null);
			case 1 -> EventTargetFinder.findNearby(level, (lvl, pos, state) ->
					state.getBlock() instanceof FenceGateBlock && !state.getValue(FenceGateBlock.OPEN)).orElse(null);
			default -> EventTargetFinder.findNearby(level, (lvl, pos, state) ->
					state.getBlock() instanceof TrapDoorBlock && !state.getValue(TrapDoorBlock.OPEN)).orElse(null);
		};
		return target != null;
	}

	@Override
	protected boolean validateSelf(ServerLevel level) {
		return propertyOf(level.getBlockState(target)) != null
				&& !level.getBlockState(target).getValue(propertyOf(level.getBlockState(target)));
	}

	@Override
	protected void executeSelf(ServerLevel level) {
		BlockState state = level.getBlockState(target);
		BooleanProperty property = propertyOf(state);
		if (property != null) {
			mutate(level, target, lvl -> lvl.setBlock(target, state.setValue(property, true), 3));
		}
	}

	private static BooleanProperty propertyOf(BlockState state) {
		Block block = state.getBlock();
		if (block instanceof BarrelBlock) {
			return BarrelBlock.OPEN;
		}
		if (block instanceof FenceGateBlock) {
			return FenceGateBlock.OPEN;
		}
		if (block instanceof TrapDoorBlock) {
			return TrapDoorBlock.OPEN;
		}
		return null;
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
}
