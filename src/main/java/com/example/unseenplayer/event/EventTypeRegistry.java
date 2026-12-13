package com.example.unseenplayer.event;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;

import com.example.unseenplayer.TheUnseenPlayer;

/**
 * Static registry of concrete event kinds. Event types register themselves
 * here as phases add them (Phase 3+); the scheduler only ever sees entries
 * from this registry, so an empty registry means a fully inert presence.
 */
public final class EventTypeRegistry {
	private static final Map<Identifier, EventType<?>> BY_ID = new HashMap<>();
	private static final List<EventType<?>> ALL = new ArrayList<>();

	private EventTypeRegistry() {
	}

	public static synchronized void register(EventType<?> type) {
		if (BY_ID.putIfAbsent(type.id(), type) != null) {
			throw new IllegalArgumentException("Duplicate event type: " + type.id());
		}
		ALL.add(type);
	}

	public static synchronized List<EventType<?>> all() {
		return List.copyOf(ALL);
	}

	public static synchronized Optional<EventType<?>> byId(Identifier id) {
		return Optional.ofNullable(BY_ID.get(id));
	}

	// -- (de)serialization of whole event objects through the registry ------

	public static CompoundTag saveEvent(PresenceEvent event) {
		return event.save();
	}

	public static Optional<PresenceEvent> loadEvent(
			CompoundTag tag, HolderGetter.Provider registries) {
		Identifier typeId = Identifier.tryParse(tag.getStringOr("Type", ""));
		if (typeId == null) {
			TheUnseenPlayer.LOGGER.warn("[The Unseen Player] Journal entry with invalid type id; dropped.");
			return Optional.empty();
		}
		Optional<EventType<?>> type = byId(typeId);
		if (type.isEmpty()) {
			// Unknown event kind (e.g. downgrade): drop silently, never crash.
			TheUnseenPlayer.LOGGER.warn("[The Unseen Player] Unknown event type {} in journal; dropped.", typeId);
			return Optional.empty();
		}
		return reconstruct(type.get(), tag, registries);
	}

	private static <T extends PresenceEvent> Optional<PresenceEvent> reconstruct(
			EventType<T> type, CompoundTag tag, HolderGetter.Provider registries) {
		T event = type.create(tag.getLongOr("EventId", -1L), tag.getLongOr("Created", 0L));
		event.restoreBase(tag, registries);
		type.restore(event, tag, registries);
		return Optional.of(event);
	}

	public static ListTag saveEvents(List<PresenceEvent> events) {
		ListTag list = new ListTag();
		for (PresenceEvent event : events) {
			list.add(saveEvent(event));
		}
		return list;
	}

	public static List<PresenceEvent> loadEvents(ListTag list, HolderGetter.Provider registries) {
		List<PresenceEvent> events = new ArrayList<>();
		for (Tag tag : list) {
			loadEvent((CompoundTag) tag, registries).ifPresent(events::add);
		}
		return events;
	}
}
