package com.example.unseenplayer.event.types;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.event.EventTargetFinder;
import com.example.unseenplayer.event.EventType;
import com.example.unseenplayer.event.PresenceEvent;

/**
 * A fire that went out on its own (§8.8 ambient hostile feel): an open
 * campfire or furnace found unlit — the presence borrowed the warmth, or
 * smothered it. Vanilla rules only; the block itself is untouched.
 */
public final class ExtinguishedFireEvent extends PresenceEvent {
	public static final Identifier TYPE_ID = TheUnseenPlayer.id("extinguished_fire");
	public static final EventType<ExtinguishedFireEvent> TYPE =
			EventType.of(TYPE_ID, ExtinguishedFireEvent::new);

	private BlockPos target;

	private ExtinguishedFireEvent(long eventId, long createdTimestamp) {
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
				isFlameSource(state) && state.hasProperty(BlockStateProperties.LIT)
						&& state.getValue(BlockStateProperties.LIT)).orElse(null);
		return target != null;
	}

	@Override
	protected boolean validateSelf(ServerLevel level) {
		BlockState state = level.getBlockState(target);
		return isFlameSource(state) && state.getValueOrElse(BlockStateProperties.LIT, false);
	}

	@Override
	protected void executeSelf(ServerLevel level) {
		BlockState state = level.getBlockState(target);
		mutate(level, target, lvl -> lvl.setBlock(target, state.setValue(BlockStateProperties.LIT, false), 3));
	}

	private static boolean isFlameSource(BlockState state) {
		return state.getBlock() instanceof CampfireBlock || state.getBlock() instanceof AbstractFurnaceBlock;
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
