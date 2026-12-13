# theunseenplayer

The Unseen Player is a subtle psychological horror mod that simulates another player secretly surviving in your Minecraft world. Discover abandoned shelters, altered chests, mysterious tunnels, and distant footsteps. Its presence is never visible, its intentions remain unknown, and every unexplained detail leaves you questioning what happened.

Fabric mod for Minecraft (vanilla API only, no mixins - maximally compatible with other mods).

## How it works

The presence is never an entity. It exists only as simulated state: an abstract inventory, a travel simulation, memory of places it has been and projects it started. Events are proposed from that state, validated against the live world, and committed only if they are safe. Everything is event-sourced into an append-only journal so a crash or reload never loses what happened.

Event types: small cairns, tiny shelters, harvested crops, vanished animals, door state changes, extinguished campfires, missing water sources, snow footprints, block property toggles, altered chest contents, mining shaft stubs, one abandoned project per location.

## Configuration

`config/theunseenplayer.properties` (created with defaults on first launch):

- `intensity` - 0-100, scales quiet gaps between events and sounds (0.5x-1.5x), never rhythmic
- `debugMode` - enables decision logging and an end-of-session diagnostics report (log-only)
- Activity category toggles - ordinary, storage, construction, mining, animal, audio, offline, travel, dimension crossings. A disabled activity simply never happens.
- `personalAreaDistance` - can only raise the 64-block guarantee around players, never lower it

## Hard guarantees (by design, not by config)

- Never touches player inventory, armor, hotbar, offhand, or ender chests
- Never interferes with redstone or automated machinery
- Never destroys substantial player structures (owned/recent structures are skipped; legacy-abandoned ones get graceful, respectful decay)
- The presence is never visible: no fake player, silhouette, username, or join/leave messages
- No detection or investigation mechanics; no fixed schedules

## Safety

All world modifications go through `EventEngine` -> `EventValidator` -> `PresenceEvent.mutate()`: chunk-load checks, 64-block player-distance guarantee, snapshot/rollback on failure, bounded scope per event, and configurable category gating. Event IDs are monotonic through unclean shutdowns; the journal recovers on reload.

## Development

```
./gradlew build        # build + verify
./gradlew runServer    # disposable-world boot test
```

Full design and the 10-phase roadmap live in `THE_UNSEEN_PLAYER_DESIGN.md`; implementation status per phase in `IMPLEMENTATION_NOTES.md`.
