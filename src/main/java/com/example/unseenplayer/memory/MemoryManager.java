package com.example.unseenplayer.memory;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.state.PersistentStateManager;
import com.example.unseenplayer.state.PresenceStateData;
import com.example.unseenplayer.memory.ProjectRecord.Status;
import com.example.unseenplayer.travel.TravelState;

/**
 * Facade for the presence's memory (design doc §5-6). Owns the in-memory
 * copy of {@link PresenceMemoryData}, loads it at server start, persists it
 * on server stop and after notable changes.
 *
 * Imperfect memory is a design requirement: locations are forgotten when the
 * list is full, projects are sometimes abandoned, and nothing here is ever
 * exposed to the player.
 */
public final class MemoryManager {
	private static final int LOCATION_MERGE_RADIUS_SQR = 32 * 32;
	private static final double FORGET_CHANCE = 0.10;
	private static final double ABANDON_CHANCE = 0.15;
	private static final double NEW_PROJECT_CHANCE = 0.20;

	private static MinecraftServer server;
	private static PresenceMemoryData memory;

	private MemoryManager() {
	}

	public static void onServerStarted(MinecraftServer startedServer) {
		server = startedServer;
		long now = System.currentTimeMillis();
		Optional<PresenceMemoryData> loaded = PresenceMemoryStorage.read(server);
		if (loaded.isEmpty()) {
			// Fresh (or installed-late) world: tendencies come from world
			// identity; no introductory event is generated (§15).
			UUID worldId = PersistentStateManager.current()
					.map(PresenceStateData::worldId)
					.orElse(UUID.nameUUIDFromBytes(new byte[0]));
			memory = PresenceMemoryData.createNew(worldId, now);
		} else {
			memory = loaded.get();
		}
		persist();
		TheUnseenPlayer.LOGGER.info("[The Unseen Player] Memory loaded: {} locations, {} projects, tendencies {}.",
				memory.knownLocations().size(), memory.projects().size(), memory.tendencies());
	}

	public static void onServerStopping(MinecraftServer stoppingServer) {
		if (memory != null) {
			persist();
			server = null;
			memory = null;
		}
	}

	public static Optional<PresenceMemoryData> current() {
		return memory == null ? Optional.empty() : Optional.of(memory);
	}

	/**
	 * Records that the presence was active near {@code anchor}. Merges into
	 * a nearby known location or creates one; occasionally forgets something
	 * old (imperfect memory, §6).
	 */
	public static void recordActivity(BlockPos anchor, LocationKind kind) {
		if (memory == null) {
			return;
		}
		long now = System.currentTimeMillis();
		PresenceMemoryData m = memory;

		KnownLocation nearest = null;
		double bestDist = Double.MAX_VALUE;
		for (KnownLocation location : m.knownLocations()) {
			double dist = location.pos().distSqr(anchor);
			if (dist < bestDist) {
				bestDist = dist;
				nearest = location;
			}
		}
		if (nearest != null && bestDist <= LOCATION_MERGE_RADIUS_SQR) {
			m = m.withLocation(nearest.withVisit(now));
		} else {
			long id = m.nextLocationId();
			m = m.withLocation(new KnownLocation(id, kind, anchor, "minecraft:overworld", now, now, 1));
			m = m.withIds(id + 1, m.nextProjectId());
		}

		if (m.knownLocations().size() > PresenceMemoryData.MAX_KNOWN_LOCATIONS
				|| (m.knownLocations().size() > 3 && ThreadLocalRandom.current().nextDouble() < FORGET_CHANCE)) {
			// Forget an old, rarely-visited location.
			KnownLocation victim = null;
			for (KnownLocation location : m.knownLocations()) {
				if (victim == null || location.visits() < victim.visits()) {
					victim = location;
				}
			}
			if (victim != null) {
				m = m.withoutLocation(victim.id());
			}
		}

		memory = m;
		persist();
	}

	/**
	 * Called after a committed event. Progresses the active project when the
	 * event happened near it; occasionally starts a new project.
	 */
	public static void onEventCommitted(BlockPos anchor, LocationKind kind) {
		if (memory == null) {
			return;
		}
		recordActivity(anchor, kind);
		PresenceMemoryData m = memory;
		long now = System.currentTimeMillis();

		Optional<ProjectRecord> active = activeProject(m);
		if (active.isPresent()) {
			ProjectRecord project = active.get();
			if (project.anchor().distSqr(anchor) <= LOCATION_MERGE_RADIUS_SQR) {
				int progress = project.progress() + 1;
				if (progress >= project.goal()) {
					// Some projects are completed; some are simply abandoned
					// partway — both are believable history (§5).
					Status status = ThreadLocalRandom.current().nextDouble() < ABANDON_CHANCE
							? Status.ABANDONED : Status.COMPLETED;
					project = project.withProgress(progress, now).withStatus(status, now);
					m = m.withProject(project, false);
				} else {
					m = m.withProject(project.withProgress(progress, now), true);
				}
			}
		} else if (m.knownLocations().size() >= 2
				&& ThreadLocalRandom.current().nextDouble() < NEW_PROJECT_CHANCE) {
			m = startProject(m, now);
		}
		memory = m;
	}

	private static PresenceMemoryData startProject(PresenceMemoryData m, long now) {
		ProjectKind[] kinds = ProjectKind.values();
		ProjectKind kind = kinds[ThreadLocalRandom.current().nextInt(kinds.length)];
		// Anchor near a known location — projects emerge from history, not
		// from timers (§4).
		KnownLocation base = m.knownLocations()
				.get(ThreadLocalRandom.current().nextInt(m.knownLocations().size()));
		BlockPos anchor = base.pos().offset(
				ThreadLocalRandom.current().nextInt(-16, 17),
				0,
				ThreadLocalRandom.current().nextInt(-16, 17));
		long id = m.nextProjectId();
		ProjectRecord project = new ProjectRecord(id, kind, anchor, base.dimension(),
				Status.ACTIVE, 0, 3 + ThreadLocalRandom.current().nextInt(6), now, 0L);
		return m.withProject(project, true).withIds(m.nextLocationId(), id + 1);
	}

	public static Optional<ProjectRecord> activeProject() {
		return memory == null ? Optional.empty() : activeProject(memory);
	}

	private static Optional<ProjectRecord> activeProject(PresenceMemoryData m) {
		if (m.activeProjectId() == 0) {
			return Optional.empty();
		}
		return m.projects().stream()
				.filter(p -> p.id() == m.activeProjectId() && p.status() == Status.ACTIVE)
				.findFirst();
	}

	/** Simulated location / journey (§7); never loads chunks. */
	public static java.util.Optional<TravelState> travel() {
		return memory == null ? java.util.Optional.empty() : java.util.Optional.of(memory.travel());
	}

	public static void updateTravel(TravelState travel) {
		if (memory == null) {
			return;
		}
		memory = memory.withTravel(travel);
		persist();
	}

	/** Generic guarded mutation for cross-cutting simulators (travel etc.). */
	public static void update(java.util.function.UnaryOperator<PresenceMemoryData> fn) {
		if (memory == null) {
			return;
		}
		memory = fn.apply(memory);
		persist();
	}

	/**
	 * Offline/abstract project progress: the presence works on its project
	 * while the world is closed or while "off screen", without touching
	 * blocks (concrete construction is a Phase 6 event).
	 */
	public static void abstractProjectProgress(long now, double workChance, java.util.function.DoubleSupplier rng) {
		if (memory == null) {
			return;
		}
		Optional<ProjectRecord> active = activeProject(memory);
		if (active.isEmpty() || rng.getAsDouble() >= workChance) {
			return;
		}
		ProjectRecord project = active.get();
		int progress = project.progress() + 1;
		if (progress >= project.goal()) {
			Status status = ThreadLocalRandom.current().nextDouble() < ABANDON_CHANCE
					? Status.ABANDONED : Status.COMPLETED;
			memory = memory.withProject(project.withProgress(progress, now).withStatus(status, now), false);
		} else {
			memory = memory.withProject(project.withProgress(progress, now), true);
		}
	}

	/** Abstract inventory accounting (§5 resource requirements). */
	public static void inventoryAdd(String resource, int amount) {
		if (memory == null || amount == 0) {
			return;
		}
		java.util.Map<String, Integer> inventory = new java.util.HashMap<>(memory.inventory());
		inventory.merge(resource, amount, Integer::sum);
		memory = memory.withInventory(inventory);
	}

	public static boolean inventoryRemove(String resource, int amount) {
		if (memory == null) {
			return false;
		}
		int held = memory.inventory().getOrDefault(resource, 0);
		if (held < amount) {
			return false;
		}
		java.util.Map<String, Integer> inventory = new java.util.HashMap<>(memory.inventory());
		inventory.put(resource, held - amount);
		memory = memory.withInventory(inventory);
		return true;
	}

	public static void persist() {
		if (server == null || memory == null) {
			return;
		}
		try {
			PresenceMemoryStorage.write(server, memory);
		} catch (Exception e) {
			TheUnseenPlayer.LOGGER.error("[The Unseen Player] Failed to persist memory.", e);
		}
	}
}
