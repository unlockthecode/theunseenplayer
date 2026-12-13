package com.example.unseenplayer.event;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Complete, restorable snapshot of a single block position: block state plus
 * the block entity's NBT when one exists. Events capture snapshots before
 * their first mutation so an interrupted simulation can be rolled back
 * (design doc §16 — interrupted simulation recovery).
 */
public record BlockSnapshot(BlockPos pos, BlockState state, CompoundTag blockEntityNbt) {

	/** @param registries {@code server.registryAccess()} (a HolderGetter.Provider) */
	public static BlockSnapshot capture(ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		BlockEntity be = level.getBlockEntity(pos);
		CompoundTag beNbt = be == null ? null : be.saveWithFullMetadata(level.registryAccess());
		return new BlockSnapshot(pos.immutable(), state, beNbt);
	}

	/**
	 * Restores this snapshot. Called from startup recovery and rollback paths;
	 * never during normal play while players are nearby (callers enforce the
	 * validation rules before executing an event, and recovery restores the
	 * pre-event state the player last saw).
	 */
	public void restore(ServerLevel level) {
		level.setBlock(pos, state, 3);
		if (blockEntityNbt == null) {
			level.removeBlockEntity(pos);
		} else {
			HolderGetter<net.minecraft.world.level.block.Block> blocks =
					level.registryAccess().lookupOrThrow(Registries.BLOCK);
			BlockState loadedState = NbtUtils.readBlockState(blocks, blockEntityNbt);
			BlockEntity be = BlockEntity.loadStatic(pos, loadedState, blockEntityNbt, level.registryAccess());
			if (be != null) {
				level.setBlockEntity(be);
			}
		}
	}

	public CompoundTag save() {
		CompoundTag tag = new CompoundTag();
		tag.putLong("Pos", pos.asLong());
		tag.put("State", NbtUtils.writeBlockState(state));
		if (blockEntityNbt != null) {
			tag.put("BlockEntity", blockEntityNbt);
		}
		return tag;
	}

	/**
	 * @param registries {@code server.registryAccess()} for block-state lookup
	 */
	public static BlockSnapshot load(CompoundTag tag, HolderGetter.Provider registries) {
		BlockPos pos = BlockPos.of(tag.getLongOr("Pos", 0L));
		HolderGetter<net.minecraft.world.level.block.Block> blocks =
				registries.lookupOrThrow(Registries.BLOCK);
		BlockState state = NbtUtils.readBlockState(blocks, tag.getCompound("State").orElseThrow());
		CompoundTag beNbt = tag.getCompound("BlockEntity").orElse(null);
		return new BlockSnapshot(pos, state, beNbt);
	}
}
