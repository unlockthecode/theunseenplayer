package com.example.unseenplayer.event;

import java.util.function.BiFunction;

import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;

/**
 * Registry entry for a concrete event kind. Knows how to create fresh events
 * and rebuild them from the journal after a restart.
 *
 * @param <T> the concrete event class
 */
public interface EventType<T extends PresenceEvent> {
	Identifier id();

	/** Creates a new event with a freshly allocated ID. */
	T create(long eventId, long createdTimestamp);

	/**
	 * Rebuilds an event from journal NBT (dynamic subclass state);
	 * base fields were already restored via {@code event.restoreBase}.
	 */
	default void restore(T event, CompoundTag tag, HolderGetter.Provider registries) {
	}

	/** Weights nothing yet; Phase 3+ uses scheduling hints from the memory system. */
	default int weight() {
		return 1;
	}

	static <T extends PresenceEvent> EventType<T> of(
			Identifier id,
			BiFunction<Long, Long, T> factory) {
		return new EventType<>() {
			@Override
			public Identifier id() {
				return id;
			}

			@Override
			public T create(long eventId, long createdTimestamp) {
				return factory.apply(eventId, createdTimestamp);
			}
		};
	}
}
