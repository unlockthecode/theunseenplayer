package com.example.unseenplayer.event.types;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.event.EventTargetFinder;
import com.example.unseenplayer.event.EventType;
import com.example.unseenplayer.event.PresenceEvent;

/**
 * "Was that chest always like that?" Adds a single modest survival item to
 * an otherwise reachable chest with a free slot. Vanilla chests only — the
 * player's own inventory, ender chest, and modded containers are never
 * touched (§2). The player's own chests gain one foreign, ordinary item.
 */
public final class AlteredChestEvent extends PresenceEvent {
	public static final Identifier TYPE_ID = TheUnseenPlayer.id("altered_chest");
	public static final EventType<AlteredChestEvent> TYPE = EventType.of(TYPE_ID, AlteredChestEvent::new);

	/** Modest items another survival player would carry. */
	private static final ItemLike[] GIFTS = {
			net.minecraft.world.level.block.Blocks.COBBLESTONE.asItem(),
			net.minecraft.world.level.block.Blocks.DIRT.asItem(),
			net.minecraft.world.item.Items.STICK,
			net.minecraft.world.item.Items.WHEAT_SEEDS,
			net.minecraft.world.item.Items.TORCH,
			net.minecraft.world.item.Items.STRING
	};

	private BlockPos target;

	private AlteredChestEvent(long eventId, long createdTimestamp) {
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
		target = EventTargetFinder.findChest(level).orElse(null);
		return target != null;
	}

	@Override
	protected boolean validateSelf(ServerLevel level) {
		if (!(level.getBlockState(target).getBlock() instanceof ChestBlock)) {
			return false;
		}
		if (!(level.getBlockEntity(target) instanceof ChestBlockEntity chest)) {
			return false;
		}
		// Only chests with a genuinely free slot are eligible.
		for (int i = 0; i < chest.getContainerSize(); i++) {
			if (chest.getItem(i).isEmpty()) {
				return true;
			}
		}
		return false;
	}

	@Override
	protected void executeSelf(ServerLevel level) {
		ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(target);
		int size = chest.getContainerSize();
		int slot = java.util.concurrent.ThreadLocalRandom.current().nextInt(size);
		// First empty slot at or after the random start keeps placement
		// spread out without scanning the whole container repeatedly.
		for (int i = 0; i < size; i++) {
			int s = (slot + i) % size;
			if (chest.getItem(s).isEmpty()) {
				chest.setItem(s, new ItemStack(GIFTS[java.util.concurrent.ThreadLocalRandom.current().nextInt(GIFTS.length)]));
				chest.setChanged();
				return;
			}
		}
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
		return "AlteredChestEvent{" + eventId() + " -> " + target + "}";
	}
}
