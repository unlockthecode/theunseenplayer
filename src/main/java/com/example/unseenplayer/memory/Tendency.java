package com.example.unseenplayer.memory;

/**
 * Behavioral tendencies (design doc §5-6). Chosen once per world, seeded
 * from the world's identity — never a fixed sequence. Tendencies bias
 * weights later; they must never make activity predictable on their own.
 */
public enum Tendency {
	TIDY,
	CARELESS,
	NOCTURNAL,
	CURIOUS,
	CAUTIOUS,
	GATHERER,
	LONER
}
