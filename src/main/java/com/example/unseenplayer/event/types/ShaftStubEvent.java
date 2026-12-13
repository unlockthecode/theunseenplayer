package com.example.unseenplayer.event.types;

import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.event.EventTargetFinder;
import com.example.unseenplayer.event.EventType;
import com.example.unseenplayer.event.PresenceEvent;

/**
 * A short dead-end scratch mine (§8.2): a 2-4 block-deep shaft stub, the
 * mark of a prospector who gave up. Depth is capped low; stops at any
 * fluid or unmineable block. Each removed block is snapshotted for rollback.
 */
public final class ShaftStubEvent extends PresenceEvent {
	public static final Identifier TYPE_ID = TheUnseenPlayer.id("shaft_stub");
	public static final EventType<ShaftStubEvent> TYPE =
			EventType.of(TYPE_ID, ShaftStubEvent::new);

	private BlockPos top;
	private int depth;

	private ShaftStubEvent(long eventId, long createdTimestamp) {
		super(eventId, createdTimestamp);
	}

	@Override
	public Identifier typeId() {
		return TYPE_ID;
	}

	@Override
	public BlockPos anchor() {
		return top;
	}

	@Override
	protected boolean prepare(ServerLevel level) {
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		BlockPos found = EventTargetFinder.findMineable(level).orElse(null);
		if (found == null) {
			return false;
		}
		// Measure how deep a plausible stub could go (2-4, hard-capped by
		// terrain: we never breach bedrock or liquids).
		int planned = 2 + rng.nextInt(3);
		int reachable = 0;
		BlockPos cursor = found;
		while (reachable < planned && cursor.getY() > level.getMinY() + 1) {
			BlockPos below = cursor.below();
			BlockState state = level.getBlockState(below);
			if (!EventTargetFinder.isMineablePublic(below, state) || !state.getFluidState().isEmpty()) {
				break;
			}
			reachable++;
			cursor = below;
		}
		if (reachable < 2) {
			return false; // Not worth an event.
		}
		top = found;
		depth = reachable;
		return true;
	}

	@Override
	protected boolean validateSelf(ServerLevel level) {
		return EventTargetFinder.isMineablePublic(top, level.getBlockState(top));
	}

	@Override
	protected void executeSelf(ServerLevel level) {
		BlockPos cursor = top;
		for (int i = 0; i < depth; i++) {
			BlockState state = level.getBlockState(cursor);
			if (!EventTargetFinder.isMineablePublic(cursor, state) || !state.getFluidState().isEmpty()) {
				break;
			}
			BlockPos at = cursor;
			mutate(level, at, lvl -> lvl.removeBlock(at, false));
			cursor = cursor.below();
		}
	}

	@Override
	protected CompoundTag saveSelf(CompoundTag tag) {
		if (top != null) {
			tag.putLong("Top", top.asLong());
			tag.putInt("Depth", depth);
		}
		return tag;
	}

	@Override
	protected void restoreSelf(CompoundTag tag, HolderGetter.Provider registries) {
		long pos = tag.getLongOr("Top", 0L);
		top = pos == 0 ? null : BlockPos.of(pos);
		depth = tag.getIntOr("Depth", 2);
	}
}
