package com.example.unseenplayer.event.types;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.event.EventTargetFinder;
import com.example.unseenplayer.event.EventType;
import com.example.unseenplayer.event.PresenceEvent;

/**
 * A pond one source lower than it was (§8.6): the presence drew a bucket.
 * Only removes a source surrounded by other water, so the pond visibly
 * dips instead of draining. No bucket item is ever touched (§2 inventory).
 */
public final class MissingWaterSourceEvent extends PresenceEvent {
	public static final Identifier TYPE_ID = TheUnseenPlayer.id("missing_water_source");
	public static final EventType<MissingWaterSourceEvent> TYPE =
			EventType.of(TYPE_ID, MissingWaterSourceEvent::new);

	private BlockPos target;

	private MissingWaterSourceEvent(long eventId, long createdTimestamp) {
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
		target = EventTargetFinder.findNearby(level, (lvl, pos, state) ->
				state.getBlock() == Blocks.WATER
						&& state.getFluidState().is(Fluids.WATER)
						&& countWaterNeighbors(lvl, pos) >= 3).orElse(null);
		return target != null;
	}

	@Override
	protected boolean validateSelf(ServerLevel level) {
		BlockState state = level.getBlockState(target);
		return state.getBlock() == Blocks.WATER && state.getFluidState().is(Fluids.WATER);
	}

	@Override
	protected void executeSelf(ServerLevel level) {
		BlockPos at = target;
		mutate(level, at, lvl -> lvl.removeBlock(at, false));
	}

	private static int countWaterNeighbors(ServerLevel level, BlockPos pos) {
		int count = 0;
		for (Direction direction : Direction.Plane.HORIZONTAL) {
			BlockState state = level.getBlockState(pos.relative(direction));
			if (state.getBlock() == Blocks.WATER) {
				count++;
			}
		}
		return count;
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
