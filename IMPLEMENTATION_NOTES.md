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

## Balance pass: tension curve (post-Phase 9)

Playtesting showed uniform long gaps read as "nothing happens", not as dread.
The scheduler now runs a randomized tension curve instead of a flat sprinkle —
all §2 rules (never visible, never predictable, silence necessary) still hold:

- **Clusters**: after a committed world event (40% chance, chain length 1-3)
  or sound scene (45%), the next one follows 20-150 s later instead of the
  long quiet gap. Quiet watches (minutes) remain the norm; activity arrives
  in unsettling bursts. Never a timer guaranteeing activity.
- **Behind-bias**: ~65% of sound scenes spawn in an arc BEHIND a listener,
  just outside view; the bearing wobbles randomly.
- **Look-abort**: a scene cuts to silence the instant a player walks close
  (existing, 7.5 blocks) OR turns and looks straight at its origin (30° gaze
  cone, clear line of sight, within 28 blocks) — you never catch anything,
  because there is nothing there to catch.
- **Closer scenes**: origins at 9-22 blocks (was 12-30); still vanilla audio
  at a world position, nothing rendered.
- **Baseline gaps tightened**: events 5-25 min (was 10-50), scenes 2.5-9 min
  (was 4-18). The intensity slider still scales every gap via `gapFactor()`
  (0 = 1.5x quieter, 100 = 0.5x more active), so the slider now visibly
  controls dread.

## First-hour pass: settling-in warm-up (§16)

YouTube-style sessions run an hour or less, so the mod's first hour must be
its busiest — while long-established worlds keep the slower dread curve.
Both the event engine and the audio director now open every session with a
randomized **settling-in warm-up** (40-60 min, chosen at world load):

- **Arrival hook**: the first sound scene lands 20-60 s after load-in and
  the first world trace 20-90 s — something happens almost immediately,
  before the curve takes over.
- **Hot gaps**: inside the window, gaps run at a fraction of the normal band
  (events ×0.4, scenes ×0.45, on top of the intensity `gapFactor()`), no
  forced long silences yet, clusters start more often (scenes +0.25), and
  warm-up sessions avoid repeating the same trace type back to back.
- **Homebody phase**: the presence does not begin simulated journeys while
  settling in — it stays near the player's world.

The window length and every gap stay randomized (§2); after the window the
normal tension curve (long silences, occasional clusters) takes over (§9).

## Safety audit (Phase 9)

- No mixins, no fake players, no redstone/machinery touchpoints, no player-inventory access anywhere in the codebase (verified by grep audit).
- All 12 event types gated: instanceof checks on vanilla blocks, air/fluid checks, crop age checks, bounded scope, snapshot/rollback via `PresenceEvent.mutate()`.
- `EventValidator` enforces chunk-loaded anchors and the 64-block player-distance guarantee on every proposal.
