package com.example.unseenplayer.event.types;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.event.EventTargetFinder;
import com.example.unseenplayer.event.EventType;
import com.example.unseenplayer.event.PresenceEvent;

/**
 * A harvested patch (§8.4): one fully grown crop reset to seedling stage —
 * someone took the produce and replanted. The farm is never expanded or
 * destroyed, only quietly "maintained", so a player who checks their crops
 * sees evidence, not damage.
 */
public final class HarvestedCropEvent extends PresenceEvent {
	public static final Identifier TYPE_ID = TheUnseenPlayer.id("harvested_crop");
	public static final EventType<HarvestedCropEvent> TYPE =
			EventType.of(TYPE_ID, HarvestedCropEvent::new);

	private BlockPos target;

	private HarvestedCropEvent(long eventId, long createdTimestamp) {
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
				state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state)).orElse(null);
		return target != null;
	}

	@Override
	protected boolean validateSelf(ServerLevel level) {
		BlockState state = level.getBlockState(target);
		return state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state);
	}

	@Override
	protected void executeSelf(ServerLevel level) {
		BlockState state = level.getBlockState(target);
		mutate(level, target, lvl -> lvl.setBlock(target, state.setValue(CropBlock.AGE, 0), 3));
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
