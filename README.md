# theunseenplayer

[![build](https://github.com/unlockthecode/theunseenplayer/actions/workflows/build.yml/badge.svg)](https://github.com/unlockthecode/theunseenplayer/actions/workflows/build.yml)

<p align="center">
  <img src="https://img.shields.io/badge/Fabric%20Loader-0.20.1%2B-DB6136?style=flat-square" alt="Fabric Loader 0.20.1+">
  <img src="https://img.shields.io/badge/Minecraft-~26.4-62BF9C?style=flat-square&logo=minecraft&logoColor=white" alt="Minecraft ~26.4">
  <img src="https://img.shields.io/badge/Java-25%2B-E76F00?style=flat-square" alt="Java 25+">
  <img src="https://img.shields.io/badge/License-CC0--1.0-blue?style=flat-square" alt="License: CC0-1.0">
</p>

The Unseen Player is a subtle psychological horror mod that simulates another player secretly surviving in your Minecraft world. Discover abandoned shelters, altered chests, mysterious tunnels, and distant footsteps. Its presence is never visible, its intentions remain unknown, and every unexplained detail leaves you questioning what happened.

Fabric mod for Minecraft (vanilla API only, no mixins - maximally compatible with other mods).

## How it works

The presence is never an entity. It exists only as simulated state: an abstract inventory, a travel simulation, memory of places it has been and projects it started. Events are proposed from that state, validated against the live world, and committed only if they are safe. Everything is event-sourced into an append-only journal so a crash or reload never loses what happened.

Event types: small cairns, tiny shelters, harvested crops, vanished animals, door state changes, extinguished campfires, missing water sources, snow footprints, block property toggles, altered chest contents, mining shaft stubs, one abandoned project per location.

## Configuration

In-game: press `\` (backslash — rebindable under Options → Controls), or use the
Configure button for the mod in the Mod Menu. The config screen groups the
settings into three tabs (Events / World & Time / Audio & Debug); `Done` writes
the file, `Escape` cancels.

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

## Version support

The mod targets Minecraft `~26.4` (set in `gradle.properties`, mirrored into the mod's `fabric.mod.json` depends block).
No Fabric mod can run on every version from a single jar: the code is compiled
against one version's mapped classes, so a different Minecraft version needs a
recompile at minimum. This mod is structured to make that porting cheap:

- **Zero mixins** — nothing injected into Minecraft's code, so the most common
  source of cross-version breakage (changed method bodies/ signatures) does not apply.
- **Stable API surface only** — Fabric API lifecycle events, standard registry
  access, and vanilla block/state APIs. No reflection, no access wideners.
- **Version-sensitive calls are isolated** — event types touch the world
  exclusively through `PresenceEvent.mutate()`/`BlockSnapshot` and the vanilla
  `BlockState` API.

Porting to a newer Minecraft is therefore usually: bump the version in
`gradle.properties`, fix any renamed API calls the compiler flags, rebuild.
True simultaneous multi-version builds (one jar per Minecraft version) can be
added later with the Stonecutter Gradle plugin if there is demand; it is a
build-setup change, not a code rewrite.

## Development

```
./gradlew build        # build + verify
./gradlew runServer    # disposable-world boot test
```

Full design and the 10-phase roadmap live in `THE_UNSEEN_PLAYER_DESIGN.md`; implementation status per phase in `IMPLEMENTATION_NOTES.md`.

## License

CC0 1.0 Universal — see [LICENSE](LICENSE). The mod's `fabric.mod.json` metadata declares the same license.
