package com.example.unseenplayer.event.types;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.core.HolderGetter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.event.EventTargetFinder;
import com.example.unseenplayer.event.EventType;
import com.example.unseenplayer.event.PresenceEvent;

/**
 * "A partially mined block." A small cluster of natural blocks (1-2) has
 * been removed, as if another player dug here briefly and moved on. No
 * drops, no debris — just the hole, and the question of when it happened.
 */
public final class MinedSpotEvent extends PresenceEvent {
	public static final Identifier TYPE_ID = TheUnseenPlayer.id("mined_spot");
	public static final EventType<MinedSpotEvent> TYPE = EventType.of(TYPE_ID, MinedSpotEvent::new);

	private List<BlockPos> targets = new ArrayList<>();

	private MinedSpotEvent(long eventId, long createdTimestamp) {
		super(eventId, createdTimestamp);
	}

	@Override
	public Identifier typeId() {
		return TYPE_ID;
	}

	@Override
	public BlockPos anchor() {
		return targets.isEmpty() ? BlockPos.ZERO : targets.get(0);
	}

	@Override
	protected boolean prepare(ServerLevel level) {
		targets = new ArrayList<>();
		EventTargetFinder.findMineable(level).ifPresent(first -> {
			targets.add(first);
			// A second adjacent natural block, half the time — hand-dug, not
			// carved.
			if (java.util.concurrent.ThreadLocalRandom.current().nextBoolean()) {
				BlockPos second = first.above();
				if (EventTargetFinder.isMineablePublic(second, level.getBlockState(second))) {
					targets.add(second);
				}
			}
		});
		return !targets.isEmpty();
	}

	@Override
	protected boolean validateSelf(ServerLevel level) {
		// Every target must still be the mineable block it was when prepared.
		for (BlockPos pos : targets) {
			if (!EventTargetFinder.isMineablePublic(pos, level.getBlockState(pos))) {
				return false;
			}
		}
		return true;
	}

	@Override
	protected void executeSelf(ServerLevel level) {
		for (BlockPos pos : targets) {
			mutate(level, pos, lvl -> lvl.removeBlock(pos, true));
		}
	}

	@Override
	protected CompoundTag saveSelf(CompoundTag tag) {
		ListTag list = new ListTag();
		for (BlockPos pos : targets) {
			list.add(net.minecraft.nbt.LongTag.valueOf(pos.asLong()));
		}
		tag.put("Targets", list);
		return tag;
	}

	@Override
	protected void restoreSelf(CompoundTag tag, HolderGetter.Provider registries) {
		targets = new ArrayList<>();
		for (Tag t : tag.getListOrEmpty("Targets")) {
			targets.add(BlockPos.of(((net.minecraft.nbt.LongTag) t).value()));
		}
	}

	@Override
	public String toString() {
		return "MinedSpotEvent{" + eventId() + " -> " + targets + "}";
	}
}
