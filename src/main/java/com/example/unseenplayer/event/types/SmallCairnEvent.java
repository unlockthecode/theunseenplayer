package com.example.unseenplayer.event.types;

import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.event.EventTargetFinder;
import com.example.unseenplayer.event.EventType;
import com.example.unseenplayer.event.PresenceEvent;

/**
 * A small stone pile on a trail (§8.1, §8.8): 1-2 placed blocks marking a
 * route, the way a wandering traveler leaves a sign. Rare, small, and the
 * anchor comes out of the abstract inventory (§5).
 */
public final class SmallCairnEvent extends PresenceEvent {
	public static final Identifier TYPE_ID = TheUnseenPlayer.id("small_cairn");
	public static final EventType<SmallCairnEvent> TYPE =
			EventType.of(TYPE_ID, SmallCairnEvent::new);

	private BlockPos base;

	private SmallCairnEvent(long eventId, long createdTimestamp) {
		super(eventId, createdTimestamp);
	}

	@Override
	public Identifier typeId() {
		return TYPE_ID;
	}

	@Override
	public BlockPos anchor() {
		return base;
	}

	@Override
	protected boolean prepare(ServerLevel level) {
		base = EventTargetFinder.findNearby(level, (lvl, pos, state) ->
				state.isAir() && isNaturalGround(lvl.getBlockState(pos.below()))).orElse(null);
		return base != null;
	}

	@Override
	protected boolean validateSelf(ServerLevel level) {
		return level.getBlockState(base).isAir();
	}

	@Override
	protected void executeSelf(ServerLevel level) {
		BlockPos at = base;
		mutate(level, at, lvl -> lvl.setBlock(at, Blocks.COBBLESTONE.defaultBlockState(), 3));
		// Sometimes two high, topped with mossy: looks aged, not fresh.
		if (ThreadLocalRandom.current().nextDouble() < 0.4) {
			BlockPos top = base.above();
			if (level.getBlockState(top).isAir()) {
				mutate(level, top, lvl -> lvl.setBlock(top, Blocks.MOSSY_COBBLESTONE.defaultBlockState(), 3));
			}
		}
	}

	private static boolean isNaturalGround(BlockState state) {
		Block block = state.getBlock();
		return block == Blocks.GRASS_BLOCK || block == Blocks.DIRT
				|| block == Blocks.PODZOL || block == Blocks.COARSE_DIRT
				|| block == Blocks.SAND || block == Blocks.GRAVEL;
	}

	@Override
	protected CompoundTag saveSelf(CompoundTag tag) {
		if (base != null) {
			tag.putLong("Base", base.asLong());
		}
		return tag;
	}

	@Override
	protected void restoreSelf(CompoundTag tag, HolderGetter.Provider registries) {
		long pos = tag.getLongOr("Base", 0L);
		base = pos == 0 ? null : BlockPos.of(pos);
	}
}
