package com.example.unseenplayer.event;

/**
 * Lifecycle states of a presence event.
 *
 * Only non-terminal states (PROPOSED, EXECUTING) are journaled. A crash
 * during EXECUTING means the world may contain a partial mutation, which is
 * exactly what startup recovery rolls back (design doc §16).
 */
public enum EventState {
	/** Created, not yet validated or executed. */
	PROPOSED,
	/** Validation passed and world mutation has begun. */
	EXECUTING,
	/** Fully applied and recorded; safe to drop from the journal. */
	COMMITTED,
	/** Aborted before any mutation; safe to drop from the journal. */
	FAILED
}
