# Implementation notes

Status of the 10-phase roadmap from `THE_UNSEEN_PLAYER_DESIGN.md`, all on `main`.

| Phase | Scope | Status |
|---|---|---|
| 0 | Project skeleton (Fabric, package layout, design doc) | done |
| 1 | Event journal + event IDs (append-only, atomic, recovery) | done |
| 2 | Abstract simulated presence (state, inventory, memory, tendencies, NBT persistence) | done |
| 3 | Event engine (propose -> validate -> execute -> commit, quiet-gap pacing) | done |
| 4 | Ordinary-life events (doors, campfires, water, crops, snow, chest alteration, block toggles) | done |
| 5 | Travel + offline simulation (abstract travel across dimensions, bounded catch-up on join) | done |
| 6 | Construction projects (cairns, shelters, shaft stubs, per-location projects) | done |
| 7 | Audio director (footsteps, mining rhythms, ambient one-shots; player-like, non-rhythmic) | done |
| 8 | Configuration + diagnostics (properties file, category toggles, intensity, debug log) | done |
| 9 | Balance + compatibility audit, disposable-world boot/crash tests | done |

## Verified behaviors

- Fresh world: server boots, config written, world state + memory created, offline simulation runs, both NBT files present.
- Unclean shutdown (hard kill): reload recovers the same worldId, journal intact, event IDs monotonic, no errors.
- `./gradlew build` green; jar contains config + debug packages.
- Disposable-world boot test via `./gradlew runServer` is part of the Phase 9 workflow.

## Phase 9 fixes

- `PersistentStateManager`: fresh-world creation no longer calls the static
  `persist()` from inside the constructor (the static instance is not yet
  assigned); initial state is written directly via `PresenceStateStorage`.
  Caught by the Phase 9 disposable-world boot test - every fresh world
  previously crashed at `SERVER_STARTING`.

## Safety audit (Phase 9)

- No mixins, no fake players, no redstone/machinery touchpoints, no player-inventory access anywhere in the codebase (verified by grep audit).
- All 12 event types gated: instanceof checks on vanilla blocks, air/fluid checks, crop age checks, bounded scope, snapshot/rollback via `PresenceEvent.mutate()`.
- `EventValidator` enforces chunk-loaded anchors and the 64-block player-distance guarantee on every proposal.
