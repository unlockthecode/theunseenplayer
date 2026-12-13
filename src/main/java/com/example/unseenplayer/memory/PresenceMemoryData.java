package com.example.unseenplayer.memory;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import com.example.unseenplayer.travel.TravelState;

/**
 * Everything the presence "remembers" (design doc §5-6): behavioral
 * tendencies (seeded from world identity), known locations, projects, and an
 * abstract inventory. Memory is persistent but imperfect — the manager may
 * forget locations and abandon projects, but never corrupts world data.
 *
 * Immutable: updates produce new records, mirroring {@code PresenceStateData}.
 */
public record PresenceMemoryData(
		int dataVersion,
		Set<Tendency> tendencies,
		List<KnownLocation> knownLocations,
		List<ProjectRecord> projects,
		long activeProjectId,
		Map<String, Integer> inventory,
		long nextLocationId,
		long nextProjectId,
		TravelState travel) {

	public static final int CURRENT_DATA_VERSION = 2;

	/** Cap on remembered locations — memory is finite (§6). */
	public static final int MAX_KNOWN_LOCATIONS = 24;

	public static PresenceMemoryData createNew(UUID worldId, long now) {
		// §6: the world seed should influence initial tendencies.
		Random random = new Random(worldId.getMostSignificantBits() ^ worldId.getLeastSignificantBits());
		Set<Tendency> picked = EnumSet.noneOf(Tendency.class);
		List<Tendency> all = List.of(Tendency.values());
		int count = 2 + random.nextInt(2); // 2-3 tendencies
		while (picked.size() < count) {
			picked.add(all.get(random.nextInt(all.size())));
		}
		return new PresenceMemoryData(CURRENT_DATA_VERSION, picked,
				new ArrayList<>(), new ArrayList<>(), 0L, new HashMap<>(), 1L, 1L,
				TravelState.IDLE_OVERWORLD_SPAWN);
	}

	public PresenceMemoryData withTendency(Tendency tendency) {
		Set<Tendency> updated = EnumSet.copyOf(tendencies);
		updated.add(tendency);
		return new PresenceMemoryData(dataVersion, updated, knownLocations, projects,
				activeProjectId, inventory, nextLocationId, nextProjectId, travel);
	}

	public PresenceMemoryData withLocation(KnownLocation location) {
		List<KnownLocation> updated = new ArrayList<>(knownLocations);
		updated.removeIf(existing -> existing.id() == location.id());
		updated.add(location);
		return new PresenceMemoryData(dataVersion, tendencies, updated, projects,
				activeProjectId, inventory, nextLocationId, nextProjectId, travel);
	}

	public PresenceMemoryData withoutLocation(long locationId) {
		List<KnownLocation> updated = new ArrayList<>(knownLocations);
		updated.removeIf(existing -> existing.id() == locationId);
		return new PresenceMemoryData(dataVersion, tendencies, updated, projects,
				activeProjectId, inventory, nextLocationId, nextProjectId, travel);
	}

	public PresenceMemoryData withProject(ProjectRecord project, boolean active) {
		List<ProjectRecord> updated = new ArrayList<>(projects);
		updated.removeIf(existing -> existing.id() == project.id());
		updated.add(project);
		return new PresenceMemoryData(dataVersion, tendencies, knownLocations, updated,
				active ? project.id() : activeProjectId, inventory, nextLocationId, nextProjectId, travel);
	}

	public PresenceMemoryData withActiveProjectId(long projectId) {
		return new PresenceMemoryData(dataVersion, tendencies, knownLocations, projects,
				projectId, inventory, nextLocationId, nextProjectId, travel);
	}

	public PresenceMemoryData withInventory(Map<String, Integer> newInventory) {
		return new PresenceMemoryData(dataVersion, tendencies, knownLocations, projects,
				activeProjectId, newInventory, nextLocationId, nextProjectId, travel);
	}

	public PresenceMemoryData withIds(long nextLocationId, long nextProjectId) {
		return new PresenceMemoryData(dataVersion, tendencies, knownLocations, projects,
				activeProjectId, inventory, nextLocationId, nextProjectId, travel);
	}

	public PresenceMemoryData withTravel(TravelState newTravel) {
		return new PresenceMemoryData(dataVersion, tendencies, knownLocations, projects,
				activeProjectId, inventory, nextLocationId, nextProjectId, newTravel);
	}

	public CompoundTag toNbt() {
		CompoundTag tag = new CompoundTag();
		tag.putInt("DataVersion", dataVersion);
		ListTag tendencyList = new ListTag();
		for (Tendency tendency : tendencies) {
			tendencyList.add(net.minecraft.nbt.StringTag.valueOf(tendency.name()));
		}
		tag.put("Tendencies", tendencyList);
		ListTag locationList = new ListTag();
		for (KnownLocation location : knownLocations) {
			locationList.add(location.toNbt());
		}
		tag.put("KnownLocations", locationList);
		ListTag projectList = new ListTag();
		for (ProjectRecord project : projects) {
			projectList.add(project.toNbt());
		}
		tag.put("Projects", projectList);
		tag.putLong("ActiveProjectId", activeProjectId);
		CompoundTag invTag = new CompoundTag();
		for (Map.Entry<String, Integer> entry : inventory.entrySet()) {
			invTag.putInt(entry.getKey(), entry.getValue());
		}
		tag.put("Inventory", invTag);
		tag.putLong("NextLocationId", nextLocationId);
		tag.putLong("NextProjectId", nextProjectId);
		tag.put("Travel", travel.toNbt());
		return tag;
	}

	public static PresenceMemoryData fromNbt(CompoundTag tag) {
		int version = tag.getIntOr("DataVersion", 0);
		if (version > CURRENT_DATA_VERSION) {
			return null;
		}
		Set<Tendency> tendencies = EnumSet.noneOf(Tendency.class);
		for (Tag t : tag.getListOrEmpty("Tendencies")) {
			try {
				tendencies.add(Tendency.valueOf(((net.minecraft.nbt.StringTag) t).value()));
			} catch (IllegalArgumentException ignored) {
			}
		}
		List<KnownLocation> locations = new ArrayList<>();
		for (Tag t : tag.getListOrEmpty("KnownLocations")) {
			locations.add(KnownLocation.fromNbt((CompoundTag) t));
		}
		List<ProjectRecord> projects = new ArrayList<>();
		for (Tag t : tag.getListOrEmpty("Projects")) {
			projects.add(ProjectRecord.fromNbt((CompoundTag) t));
		}
		Map<String, Integer> inventory = new HashMap<>();
		CompoundTag invTag = tag.getCompoundOrEmpty("Inventory");
		for (String key : invTag.keySet()) {
			inventory.put(key, invTag.getIntOr(key, 0));
		}
		TravelState travel = tag.getCompoundOrEmpty("Travel").isEmpty()
				? TravelState.IDLE_OVERWORLD_SPAWN
				: TravelState.fromNbt(tag.getCompoundOrEmpty("Travel"));
		return new PresenceMemoryData(
				version,
				tendencies,
				locations,
				projects,
				tag.getLongOr("ActiveProjectId", 0L),
				inventory,
				tag.getLongOr("NextLocationId", 1L),
				tag.getLongOr("NextProjectId", 1L),
				travel);
	}
}
