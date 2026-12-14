# Playtesting guide

The event engine is player-gated by design — nothing happens on an empty
server, so the final pacing check needs a human in the world. This guide is
the §21 checklist for that session.

## Setup

1. Copy the mod jar from `build/libs/theunseenplayer-0.1.0.jar` into a test
   instance's `mods/` folder (or run `./gradlew runClient` in a second terminal).
2. In `config/theunseenplayer.properties`, set `debugMode=true`. This only
   adds log lines — the player never sees anything in-game.
3. Launch and join the world. First launch of a fresh world also seeds the
   abstract inventory and tendencies (check the log).

## What to watch (server log, filter `The Unseen Player`)

- On join: `Offline simulation: Xh elapsed, Y events eligible.` — a fresh
  world shows 0h; leaving the world open overnight then rejoining tests the
  bounded catch-up (max 2 events, spaced 30s–8min apart).
- Every ~10–50 real minutes (intensity 50): a proposal line like
  `proposed small_cairn event=7` followed by either `committed ...` or
  `skipped ... (reason)`. Skips are normal and intentional — failed
  validation is absorbed as "decided not to".
- On stop: the end-of-session diagnostics report (travel state, memory,
  inventory, projects, effective config). Compare against what you observed
  in the world.

## Pacing sanity (§21)

- Quiet periods must dominate: expect minutes of nothing between proposals.
- No rhythm: proposals must not land at regular intervals. If two sessions
  feel predictable, that is a bug — report the log.
- Nothing ever appears within 64 blocks of a player; if you see an event
  appear in view, check the log's distance and report it.
- Disabled categories (config) must never propose anything.

## In-world checks

- Doors you left open may be closed (and vice versa), a campfire out, a
  crop harvested, a chest subtly altered, snow footprints, a small cairn,
  a stub of a mining shaft, one abandoned half-project per location.
- Structures you built recently must never be damaged. Legacy-abandoned
  structures decay only gracefully, never destructively.

## After the session

Set `debugMode=false` for real play. The debug report in the log is the
fastest way to confirm the simulation's internal story matches the world.
