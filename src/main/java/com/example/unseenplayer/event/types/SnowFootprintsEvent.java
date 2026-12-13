package com.example.unseenplayer.event.types;

import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.event.EventTargetFinder;
import com.example.unseenplayer.event.EventType;
import com.example.unseenplayer.event.PresenceEvent;

/**
 * Footprints in snow: a short line of deep snow layers reduced by one.
 * Only happens when snow is actually on the ground — no blocks are added,
 * nothing is built (§2, §5 traces of passage).
 */
public final class SnowFootprintsEvent extends PresenceEvent {
	public static final Identifier TYPE_ID = TheUnseenPlayer.id("snow_footprints");
	public static final EventType<SnowFootprintsEvent> TYPE =
			EventType.of(TYPE_ID, SnowFootprintsEvent::new);

	private BlockPos start;
	private Direction step;
	private int count;

	private SnowFootprintsEvent(long eventId, long createdTimestamp) {
		super(eventId, createdTimestamp);
	}

	@Override
	public Identifier typeId() {
		return TYPE_ID;
	}

	@Override
	public BlockPos anchor() {
		return start;
	}

	@Override
	protected boolean prepare(ServerLevel level) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		start = EventTargetFinder.findNearby(level, (lvl, pos, state) ->
				isSteppableSnow(lvl, pos, state)).orElse(null);
		if (start == null) {
			return false;
		}
		step = Direction.Plane.HORIZONTAL.getRandomDirection(level.getRandom());
		count = 2 + rng.nextInt(2); // 2-3 footprints
		return true;
	}

	@Override
	protected boolean validateSelf(ServerLevel level) {
		return isSteppableSnow(level, start, level.getBlockState(start));
	}

	@Override
	protected void executeSelf(ServerLevel level) {
		BlockPos pos = start;
		for (int i = 0; i < count; i++) {
			BlockState state = level.getBlockState(pos);
			if (!isSteppableSnow(level, pos, state)) {
				break;
			}
			int layers = state.getValueOrElse(SnowLayerBlock.LAYERS, 1);
			BlockPos at = pos;
			BlockState snapshotState = state;
			mutate(level, at, lvl -> lvl.setBlock(at, snapshotState.setValue(SnowLayerBlock.LAYERS, layers - 1), 3));
			pos = pos.relative(step);
		}
	}

	private static boolean isSteppableSnow(ServerLevel level, BlockPos pos, BlockState state) {
		return state.getBlock() instanceof SnowLayerBlock
				&& state.getValueOrElse(SnowLayerBlock.LAYERS, 1) >= 2
				&& !level.getBlockState(pos.below()).isAir();
	}

	@Override
	protected CompoundTag saveSelf(CompoundTag tag) {
		if (start != null) {
			tag.putLong("Start", start.asLong());
			tag.putString("Step", step.name());
			tag.putInt("Count", count);
		}
		return tag;
	}

	@Override
	protected void restoreSelf(CompoundTag tag, HolderGetter.Provider registries) {
		long pos = tag.getLongOr("Start", 0L);
		start = pos == 0 ? null : BlockPos.of(pos);
		try {
			step = Direction.valueOf(tag.getStringOr("Step", "NORTH"));
		} catch (IllegalArgumentException e) {
			step = Direction.NORTH;
		}
		count = tag.getIntOr("Count", 2);
	}
}
