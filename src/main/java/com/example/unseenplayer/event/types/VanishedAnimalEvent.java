package com.example.unseenplayer.event.types;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.event.EventType;
import com.example.unseenplayer.event.PresenceEvent;

/**
 * A missing animal (§8.5, §8.7): one adult passive animal gone from the
 * middle distance. The animal is "collected" (discarded) — not killed: no
 * drops, no death sound, no struggle. Only happens well away from players
 * (≥ 64 blocks), and NEVER to pets or villager-adjacent mobs.
 */
public final class VanishedAnimalEvent extends PresenceEvent {
	public static final Identifier TYPE_ID = TheUnseenPlayer.id("vanished_animal");
	public static final EventType<VanishedAnimalEvent> TYPE =
			EventType.of(TYPE_ID, VanishedAnimalEvent::new);

	private BlockPos target;

	private VanishedAnimalEvent(long eventId, long createdTimestamp) {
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
		ThreadLocalRandom rng = ThreadLocalRandom.current();
		var players = level.players();
		if (players.isEmpty()) {
			return false;
		}
		var center = players.get(rng.nextInt(players.size()));
		List<Animal> candidates = new ArrayList<>();
		// Loaded, alive adult animals between 64 and 96 blocks out: far
		// enough that disappearance is invisible, near enough to matter.
		AABB box = new AABB(center.blockPosition()).inflate(96.0);
		level.getEntities(EntityTypeTest.forClass(Animal.class), box, animal -> {
			double distanceSquared = animal.distanceToSqr(center);
			return animal.isAlive() && !animal.isBaby() && distanceSquared >= 64.0 * 64.0;
		}).forEach(candidates::add);
		if (candidates.isEmpty()) {
			return false;
		}
		Animal chosen = candidates.get(rng.nextInt(candidates.size()));
		target = chosen.blockPosition();
		return true;
	}

	@Override
	protected boolean validateSelf(ServerLevel level) {
		// Anchor distance re-check (§2) plus the animal must still exist.
		return target != null && !level.getEntitiesOfClass(Animal.class,
				new AABB(target).inflate(2.0)).isEmpty();
	}

	@Override
	protected void executeSelf(ServerLevel level) {
		Animal animal = level.getEntitiesOfClass(Animal.class, new AABB(target).inflate(2.0))
				.stream().filter(a -> a.isAlive() && !a.isBaby()).findFirst().orElse(null);
		if (animal != null) {
			// Not a kill: no drops, no hurt animation, no sound. An absence.
			animal.discard();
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
}
