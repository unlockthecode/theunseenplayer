# **The Unseen Player — Minecraft Mod Design Reference**

**Purpose:** A complete design specification for vibe-coding the mod with an AI coding assistant. This document defines the intended experience, behavior, constraints, technical architecture, and development priorities.

**Target platform:** Minecraft Java Edition, Fabric, latest stable version available when development begins.

## **1. Project vision**

Create a subtle psychological horror mod that makes the player suspect that another ordinary Minecraft player is independently living in their world.

That presence is never physically visible. It is suggested only through environmental changes, realistic Minecraft sounds, abandoned projects, altered storage, and unexplained activity.

The experience should feel like discovering evidence of another survival player—not being hunted by a monster.

**Core principle: Create believable evidence, not a visible explanation.**

## **2. Non-negotiable rules**

The following restrictions override all other design ideas:

- The presence must never be visible.
- Never create a fake player entity, NPC, silhouette, shadow, reflection, or visible model.
- Never add a fake username, player-list entry, or join/leave notification.
- Never directly access or manipulate the player's inventory, armor, hotbar, offhand, or ender chest.
- Never deliberately interfere with redstone or automated machinery.
- Never manipulate maps, compasses, or navigation items.
- Never lure hostile mobs toward the player.
- Never endanger the player except as bounded terrain play under §23's damage budget: the presence never attacks, never uses mobs, fire, explosions, or liquids against the player, and never kills.
- Never explain the presence's identity, origin, or intentions.
- Never add detection or investigation mechanics.
- Never make activity predictable through a fixed schedule.
- Never destroy substantial player structures without safeguards.

The mod must work through ordinary Minecraft world interactions and believable evidence.

Owner amendment, 2026-12-21: the "never create danger" clause above is revised by §23 (playing with the player). Every other rule in this list remains absolute.

## **3. Confirmed creative direction**

| Element          | Design                                                            |
| ---------------- | ----------------------------------------------------------------- |
| Identity         | Ambiguous hybrid                                                  |
| Personality      | Unclear, inconsistent                                             |
| Intelligence     | Simulated player behavior plus contextual reactions               |
| Activity         | Independent, but it notices the player and sometimes plays with them (§23) |
| Engagement       | Reacts to the player: interactions, pranks, deniable traps (§23)   |
| Memory           | Persistent but imperfect                                          |
| Projects         | One major active project at a time                                |
| Construction     | Small structures and modest infrastructure                        |
| Progression      | Loosely follows world progression                                 |
| Pacing           | Unpredictable, with long quiet periods                            |
| Horror intensity | Customizable                                                      |
| World support    | New and existing worlds                                           |
| Multiplayer      | Single-player first, architecture prepared for future multiplayer |

The presence should sometimes behave like an ordinary player and sometimes do things that seem strange in retrospect. Neither interpretation should be confirmed.

## **4. Experience and pacing**

The mod has three layers of activity (the third added by the 2026-12-21 philosophy revision, §23):

**Ordinary disturbances**

- A door left open.
- A missing torch.
- A partially mined block.
- A chest with altered contents.
- Footsteps heard at a distance.
- An unfinished tunnel.
- A small shelter in an unexpected location.

**Rare major disturbances**

- A new tunnel connecting to an existing basement.
- An incomplete copy of a room somewhere underground.
- A small structure appearing near an established route.
- Mining activity beneath a player's house.
- A trail of torches that ends without explanation.

**Direct play (uncommon, §23)**

The presence notices the player and sometimes engages them directly:

- A door opens itself as the player approaches, or swings shut right after they pass through.
- A chest the player walks toward is rummaged before they reach it.
- A torch near the player's route is snuffed just as they arrive, leaving them in the dark.
- Footsteps echo the player's own pace right behind them and stop one beat after they stop.
- Mining sounds answer the player's own mining, a few blocks further in.

Major disturbances should not happen because a timer expires or because the player reaches a particular progression stage. They should emerge from accumulated world history, opportunities, and unpredictable event selection.

Long periods of nothing happening are essential.

## **5. Presence simulation model**

Do not implement a continuously running invisible player.

Instead, simulate a persistent independent player through scheduled and contextual world events.

The presence maintains:

- A simulated location.
- An abstract inventory.
- Known locations.
- Current and abandoned projects.
- Resource requirements.
- Behavioral tendencies.
- Travel state.
- Historical actions.
- Imperfect memories.

Its actions should be plausible for a survival player but need not always be useful.

Examples:

- Gathering wood and never using it.
- Smelting ore and leaving the ingots behind.
- Crafting tools and abandoning them.
- Building a shelter that is never used again.
- Returning to an unfinished tunnel much later.
- Repeating a familiar route for no obvious reason.

It should not deliberately copy the player's current behavior.

## **6. Memory and world history**

The presence needs persistent memory, but not perfect knowledge.

It should remember meaningful locations and projects, occasionally forget details, revisit old areas, repeat mistakes, and fail to recognize some modifications.

Memory imperfections must never corrupt actual saved data.

Maintain separate records for:

- Known locations.
- Projects.
- Resource stockpiles.
- Travel routes.
- Previous actions.
- Abandoned activities.
- Behavioral tendencies.

The world seed should influence initial tendencies, but should not determine a fixed sequence of events.

## **7. Location, travel, and exploration**

The presence can travel anywhere in the world. There should be no arbitrary maximum travel distance.

Use two levels of location simulation:

1. Approximate regions for general activity.
2. Exact coordinates when interacting with actual blocks and containers.

Travel time should account for distance, terrain, and plausible transportation.

Offline travel must continue using elapsed real-world time while the world is closed.

Important technical restriction: unlimited travel distance does not mean loading every chunk along the route.

For unloaded terrain, use abstract travel simulation. Generate new chunks only occasionally and under strict limits.

The presence may:

- Establish remote shelters.
- Use existing paths and player-built portals.
- Build its own alternative routes.
- Explore caves, oceans, and other dimensions.
- Travel by boat or minecart when appropriate.

Dimension-specific activity should feel contextual rather than uniform.

## **8. World interaction rules**

### **8.1 Storage**

The presence may use ordinary chests and barrels.

Possible evidence:

- Small quantities of materials disappearing.
- Supplies being left behind.
- Temporary stashes.
- Containers being relocated.
- Previously used storage being abandoned.

It must never systematically empty valuable storage.

If the player discovers a stash, the presence may eventually abandon it and establish another. It should not react instantly as though it has perfect awareness of the discovery.

### **8.2 Mining and caves**

Mining should resemble imperfect human activity.

Examples:

- Partially mined tunnels.
- Unusual dead ends.
- Exposed ores.
- Torches placed inconsistently.
- Parallel tunnels.
- Unexpected cave entrances.
- Abandoned mining supplies.

Some mining should be completely ordinary. Not every tunnel needs to be strange.

### **8.3 Construction**

Construction scale is deliberately small.

Allowed examples:

- Tiny shelters.
- Simple rooms.
- Workstations.
- Short tunnels.
- Small bridges.
- Modest farms.
- Small infrastructure projects.

Avoid enormous bases, castles, or large automated facilities.

Over time, some structures may become unusual:

- Odd room proportions.
- Unnecessary rooms.
- Incomplete walls.
- Strange block combinations.
- Unfinished details.

Do not use obvious horror symbols or scripted ritual structures.

The presence should develop recognizable construction preferences, but those preferences should not be predictable.

### **8.4 Farming and animals**

Possible activities:

- Harvesting and replanting crops.
- Leaving harvested produce.
- Establishing small farms.
- Feeding animals.
- Opening or closing gates.
- Building small animal pens.
- Leaving occasional traces around pets.

Protect tamed pets. Do not routinely kill, despawn, or permanently lose them.

### **8.5 Generated structures**

The presence may explore and loot generated structures.

Evidence can include:

- Partially emptied containers.
- Torches.
- Abandoned equipment.
- Broken or altered access.
- Supplies left near entrances.

It should not systematically empty every generated structure.

### **8.6 Water and underwater activity**

Possible evidence includes:

- Abandoned boats.
- Supplies near shorelines.
- Small coastal shelters.
- Partially explored shipwrecks.
- Abandoned underwater equipment.
- Unusual access paths to underwater locations.

Fishing itself does not need to be simulated.

### **8.7 Villagers and hostile mobs**

Villagers may be indirectly affected by the presence's activities, but must not acknowledge or communicate with it.

Hostile mob interactions should be represented through environmental evidence of its own encounters. It must never deliberately bring danger to the player.

### **8.8 Security and player structures**

The player's base is not a safe zone.

The presence may enter through ordinary doors or alternative routes. Gates may occasionally be left open.

However, protect important structures:

- Avoid serious structural damage.
- Prefer minor changes.
- Track every modification.
- Support rollback or restoration for accidental damage.
- Never interfere with redstone systems or automated machinery.

The presence must not deliberately finish or modify the player's builds.

## **9. Audio design**

Audio is one of the most important parts of the mod.

Use mostly recognizable vanilla Minecraft sounds.

Potential sounds:

- Walking and sprinting.
- Jumping and landing.
- Mining.
- Block placement.
- Doors.
- Chests.
- Furnaces and workstations.
- Water movement.

### **Audio behavior**

Sounds should have:

- Three-dimensional positioning.
- Distance attenuation.
- Wall and terrain occlusion.
- Appropriate surface-dependent footsteps.
- Realistic timing.
- Occasional abrupt silence.

Unsettling examples:

- Footsteps continuing after the player stops moving.
- Mining sounds stopping when approached.
- Sounds appearing unusually close through walls.
- A familiar walking rhythm heard at a distance.
- Block placement occurring at an unusual time.

Avoid distorted horror sounds, loud stingers, and exaggerated effects.

The presence should not constantly react to the player. Long periods of silence are necessary.

## **10. Sleep, death, and major transitions**

### **Sleep**

Sleeping must work normally.

Do not routinely prevent the player from skipping the night.

Occasionally, activity may occur off-screen or nearby while the player sleeps. Most nights should remain quiet.

### **Player death**

Rare evidence may appear near a death or respawn location.

Never imply that the presence caused the player's death.

### **Boss progression**

The presence may independently prepare for major world progression.

Possible evidence:

- Supplies.
- Abandoned equipment.
- Small shelters.
- Routes and tunnels.
- Unfinished preparation areas.

Do not create a second combatant or interfere with boss encounters.

## **11. Offline simulation and persistence**

The simulation must continue logically while the world is closed.

When a world opens:

1. Read the last simulation timestamp.
2. Calculate elapsed real-world time.
3. Advance travel and abstract activity.
4. Select eligible offline events.
5. Validate world interactions.
6. Execute only safe, bounded actions.
7. Persist the updated state.

Do not replay the same event after a crash or reload.

Every event should have a unique ID and a persistent lifecycle:

`PLANNED → VALIDATED → APPLYING → COMMITTED`

If execution fails, recover safely. Do not duplicate block changes or resource consumption.

## **12. Configuration design**

Provide extensive configuration rather than a few fixed difficulty presets.

Potential settings:

| Setting                    | Purpose                                  |
| -------------------------- | ---------------------------------------- |
| Overall intensity          | Controls general activity                |
| Ordinary events            | Enables or disables small disturbances   |
| Major events               | Controls rare significant changes        |
| Audio activity             | Controls simulated sounds                |
| Offline simulation         | Enables or disables offline progression  |
| Personal area interference | Controls activity near player structures |
| Construction activity      | Controls small construction              |
| Mining activity            | Controls mining evidence                 |
| Storage activity           | Controls container interactions          |
| Play with player           | Controls interactions and pranks (§23)   |
| Play traps                 | Controls §23 traps                       |
| Animal activity            | Controls animal-related evidence         |
| Travel activity            | Controls exploration and travel          |
| Dimension activity         | Controls other dimensions                |
| Destruction limits         | Restricts world modification             |
| Debug mode                 | Enables developer diagnostics            |

Individual event categories should be configurable.

Do not expose detection tools or an in-game history that explains the presence to the player.

## **13. Developer debugging**

Developer debugging must be separate from gameplay.

It should report:

- Candidate events.
- Selected events.
- Executed events.
- Skipped events and reasons.
- Current travel state.
- Current project.
- Memory state.
- Resource accounting.
- Chunk loading decisions.
- Event execution errors.
- Persistence failures.

Debug tools must never become player-facing detection mechanics.

## **14. Recommended technical architecture**

Separate simulation logic from actual Minecraft world operations.

Suggested Java package structure:

```
com.example.unseenplayer
├── config
│   ├── ModConfig
│   └── ConfigManager
├── state
│   ├── PresenceState
│   ├── WorldState
│   └── PersistentStateManager
├── memory
│   ├── BehaviorMemory
│   ├── KnownLocation
│   └── WorldHistory
├── simulation
│   ├── SimulationEngine
│   ├── OfflineSimulator
│   └── SimulationClock
├── behavior
│   ├── BehaviorPlanner
│   ├── ProjectManager
│   └── InventoryModel
├── travel
│   ├── TravelSimulator
│   ├── RoutePlanner
│   └── DimensionTravel
├── events
│   ├── EventPlanner
│   ├── EventValidator
│   ├── WorldEvent
│   └── EventExecutor
├── world
│   ├── WorldInteraction
│   ├── StorageInteraction
│   ├── MiningInteraction
│   └── ConstructionInteraction
├── audio
│   ├── AudioDirector
│   └── PositionalSoundManager
├── client
│   └── ClientConfigScreen
└── debug
    ├── DebugLogger
    └── SimulationDiagnostics
```

### **Event execution pipeline**

All world modifications should pass through one controlled pipeline:

1. Consider possible actions.
2. Select an action.
3. Plan its required resources and location.
4. Simulate travel.
5. Validate the target world state.
6. Execute the action.
7. Record the result.
8. Apply cooldowns.

Never allow behavior code to directly modify arbitrary world blocks without validation and event recording.

## **15. Safety, compatibility, and failure handling**

The mod should prioritize world integrity over simulation activity.

### **Required safeguards**

- Never modify protected blocks or unsupported modded blocks without explicit compatibility logic.
- Never load large numbers of chunks to simulate travel.
- Never consume resources without updating the simulated inventory.
- Never apply an event twice.
- Never leave partially applied world changes without recovery handling.
- Never modify player-owned storage in ways that violate the storage rules.
- Never overwrite player-written books or signs.
- Never interfere with redstone or automated machinery.
- Never perform large-scale terrain edits.
- Never assume a chunk is safe to modify simply because it is loaded.

If an event cannot be safely executed, skip it. The simulation should prefer doing nothing over damaging a world.

### **Existing-world installation**

Existing worlds must be supported.

The mod cannot reconstruct activity from before installation. It should quietly initialize its state and begin creating its own history from that point onward.

Do not generate an immediate introductory event just because the mod was installed.

### **Multiplayer preparation**

Single-player is the initial target.

However, keep persistent simulation state server-authoritative so that future multiplayer support does not require rebuilding the entire architecture.

## **16. Suggested default event balancing**

These are starting principles, not fixed probabilities.

| Event category                  | Intended frequency             |
| ------------------------------- | ------------------------------ |
| Minor environmental changes     | Occasional                     |
| Storage disturbances            | Rare                           |
| Distant audio                   | Occasional, with long silences |
| Mining evidence                 | Occasional                     |
| Small constructions             | Rare                           |
| Farming and animal activity     | Occasional                     |
| Generated structure exploration | Rare                           |
| Major disturbances              | Very rare                      |
| Written evidence                | Extremely rare                 |
| Direct play reactions (§23)     | Uncommon, reactive             |
| Play pranks (§23)               | Rare clusters, rare acts       |
| Play traps (§23)                | Very rare, damage-budgeted     |

Do not implement a simple timer that guarantees an event every few minutes.

Instead, use contextual eligibility, weighted selection, cooldowns, world history, and randomness. The system should be capable of producing extended periods with no activity.

## **17. Testing and acceptance criteria**

Test the mod in both new and existing worlds.

### **Simulation tests**

- The presence can maintain persistent state across reloads.
- Travel progresses while the world is closed.
- Long-distance travel does not force-load every chunk.
- Memory remains imperfect without corrupting persistent records.
- Abandoned projects remain part of the world history.
- The same event cannot execute twice after a crash or reload.

### **World integrity tests**

- Player structures are not substantially damaged.
- Redstone systems remain untouched.
- Player inventory and ender chest remain untouched.
- Tamed pets are protected.
- Unsupported modded blocks are handled safely.
- Failed actions do not leave corrupted or duplicated changes.

### **Experience tests**

- The presence is never visible.
- No event explicitly explains what the presence is.
- Audio is positional and appropriately muffled.
- Events do not follow an obvious schedule.
- Quiet periods occur naturally.
- Ordinary disturbances remain believable.
- Major events are rare and contextual.
- The experience remains ambiguous even after extended play.

### **Play and trap tests (§23)**

- No trap ever kills the player: the deepest legal trap on a full-health player always leaves at least half a heart.
- Traps never fire in creative or spectator, on players at or below two hearts, or when the player is fighting, building, or sleeping.
- Trap terrain is always natural, survivable, and escapable: no lava, water, cactus, or void inside or below the pit.
- No trap or play act is ever observed mid-act by the player.
- Disabling `playTraps` or `playWithPlayer` removes the behavior entirely; §2 rules still hold with them enabled.

## **18. Development roadmap**

Build the mod incrementally. Do not attempt the entire simulation in one coding session.

1. **Phase 0 — Repository and version baseline**

   Create the Fabric project, establish the exact Minecraft and Java versions, confirm the development environment, and build a working empty mod.
2. **Phase 1 — Persistent world state**

   Implement world-specific persistent data, timestamps, unique event IDs, and save/load handling.
3. **Phase 2 — Event framework and safety**

   Implement the event lifecycle, validation, execution limits, and recovery handling.
4. **Phase 3 — Minimal world interactions**

   Add a few safe interactions: doors, small block changes, containers, and simple traces.
5. **Phase 4 — Memory and projects**

   Add known locations, abstract inventory, behavioral tendencies, and unfinished projects.
6. **Phase 5 — Travel and offline simulation**

   Implement abstract travel, elapsed-time simulation, and bounded offline events.
7. **Phase 6 — Expanded world interactions**

   Add mining, small construction, farming, generated structures, animals, water, and dimensions.
8. **Phase 7 — Audio**

   Implement positional player-like sounds, surface-dependent footsteps, occlusion, and audio timing.
9. **Phase 8 — Configuration and diagnostics**

   Add user configuration, category controls, intensity settings, and developer diagnostics.
10. **Phase 9 — Balance and compatibility**

    Test extended play sessions, existing worlds, reloads, crashes, mod compatibility, and event pacing.

## **19. Vibe-coding workflow**

Use an AI coding assistant as an implementation partner, not as an autonomous developer that rewrites the entire project.

### **Working rules**

1. Implement one small feature at a time.
2. Read the existing code before modifying it.
3. Preserve working architecture.
4. Do not invent Minecraft APIs; verify version-specific methods.
5. Build after meaningful changes.
6. Test in a disposable world before testing in an important save.
7. Review every world-modification path for safety.
8. Keep documentation updated.
9. Do not implement future phases prematurely.
10. Never remove a design restriction just to make an implementation easier.

### **Initial coding prompt**

You are the lead Java/Fabric developer for a Minecraft psychological horror mod called **The Unseen Player**.

Read the complete project design specification before implementing anything.

Your first task is to inspect the repository and establish the development baseline.

1. Identify the current Minecraft version, Fabric Loader version, Fabric API version, and Java version.
2. Inspect the existing project structure and build configuration.
3. Identify the current implementation state.
4. Report compatibility problems or missing dependencies.
5. Propose the smallest next implementation step.

Do not implement the entire mod at once. Do not make large architectural changes without explaining why.

Critical design restrictions:

- The presence must never be visible.
- Never create a fake player entity or NPC.
- Never manipulate the player's inventory or ender chest.
- Never interfere with redstone or automated machinery.
- Never deliberately create danger for the player.
- Never add detection mechanics or explicit explanations.
- Protect player structures and world data.
- Prefer skipping an unsafe event over modifying the world incorrectly.

Use version-appropriate Fabric APIs. Build and test each implementation step. Report changed files, design decisions, test results, and remaining limitations.

### **Feature implementation prompt**

Implement only the following feature: **[FEATURE NAME]**.

Before writing code:

1. Inspect the relevant existing classes.
2. Explain how this feature fits the current architecture.
3. Identify the Minecraft/Fabric APIs required.
4. Identify possible world-integrity risks.

Implementation requirements:

- Keep the change as small as possible.
- Preserve existing behavior.
- Follow the project design specification.
- Do not add unrelated features.
- Add appropriate persistence and error handling.
- Do not duplicate existing functionality.

After implementation:

1. Build the project.
2. Run relevant tests.
3. Explain the changed files.
4. Report any untested behavior or limitations.
5. Identify the smallest sensible next task.

Do not claim that something works unless it has been verified.

### **Code review prompt**

Review the current implementation of The Unseen Player against the project design specification.

Look specifically for:

- Any possibility of the presence becoming visible.
- Any fake player, NPC, or player-list manipulation.
- Direct access to the player's inventory or ender chest.
- Redstone or automated machinery interference.
- Unbounded chunk loading.
- Unsafe world modifications.
- Duplicate offline events.
- Incorrect resource accounting.
- Persistence or crash-recovery problems.
- Predictable event scheduling.
- Excessive event frequency.
- Behavior that deliberately creates danger for the player.

Do not rewrite the project immediately. First report each issue, its severity, the affected files, and a minimal correction plan. Preserve all working functionality.

## **20. Technical decisions to make during implementation**

These are implementation details, not unresolved creative preferences. The coding assistant should investigate and choose appropriate solutions based on the actual Minecraft/Fabric version.

- Exact Minecraft and Fabric versions.
- Persistent state implementation.
- Configuration library and optional configuration screen.
- Positional sound implementation.
- Supported vanilla container types.
- Protected block and structure detection.
- World modification rollback strategy.
- Route and terrain cost estimation.
- Handling system-clock changes.
- Handling copied worlds and duplicated save data.
- Compatibility with other world-generation and gameplay mods.
- Limits on offline event execution.

Do not delay the entire project trying to solve every technical detail upfront. Resolve each when its development phase arrives.

## **22. Anchored audio scenes (implemented)**

Every sound scene the presence produces is anchored to a real, existing object in the world — a door, a chest, a torch, a live mining face, a walkable surface. A scene anchors only to something the player could plausibly hear being used by another player, and the anchor's own state gates the scene (a closed door can creak, a lit torch can be snuffed, a chest can be rummaged). Implemented in `AudioDirector` (see its class documentation); this section records the doctrine that earlier code cites as "§22".

## **23. Playing with the player (philosophy revision, 2026-12-21)**

Owner direction: the presence is not only an unexplained neighbor. Sometimes it plays with the player — interacting with them, messing with them, and setting up traps that can genuinely hurt. This section revises §2 ("never deliberately create danger") and is itself governed by the safety floor below; where older sections read as forbidding engagement, this section wins.

### Doctrine

The presence treats the world — and the player inside it — as its playground. It does not hunt, and it is never a monster (§1, §21): it behaves like a bored, curious, occasionally cruel player who is playing the same world and has noticed you. It messes with you the way a sibling messes with you: doors that move as you walk up, torches that go dark around you, footsteps that echo yours and stop one beat after you stop, your own mining answered from a few blocks further in — and, rarely, traps.

### The three layers of direct play

1. **Interaction (uncommon, reactive)** — triggered by what the player just did, at moderate proximity:
   - A door the player opens swings shut again right behind them.
   - A chest the player closes is rummaged seconds later, contents untouched.
   - The player's mining is answered by mining sounds a few blocks further in, which stop when approached.
   - Footsteps pick up the player's own walking rhythm right behind them and stop one beat after they stop.
2. **Messing (rare, unprompted)** — small pranks near the player:
   - A torch on the player's route is snuffed just as they arrive, leaving darkness.
   - A door ahead of a walking player opens itself before they touch it.
   - A single plain block (cobblestone, dirt) is placed directly behind a walking player.
   - A single cheap item is dropped on the ground right behind the player.
3. **Traps (very rare)** — deniable terrain hazards on the player's predicted route:
   - A covered-shaft pit: a 1×1 column of plain natural ground ahead of a walking player is dug out with an audible mining rhythm and left open; the fall does bounded, non-lethal damage. Shaft depth is derived from the player's current health, never more than 7 blocks (see the damage budget).
   - A narrow cactus pinch was planned (a cactus in a dark natural corridor the player is about to walk through) and is **not implemented**: repeated cactus contact repeats its hit, so no health floor at placement time can bound it. The "never lethal" rule below forbids unbounded harm.

### The damage budget (hard safety floor)

Every trap obeys ALL of the following; if any single check fails, the act is skipped — never forced:

- **Never lethal.** A trap may never reduce the player below 1 HP (half a heart). Planned damage is capped at `min(4 HP, health − 1 HP)`; traps are skipped entirely for players at or below 2 hearts (4 HP). Repeated traps across a session may accumulate — driving a careless player toward half a heart is allowed; killing them is not, ever.
- **Overshoot reserve.** Vanilla fall damage is `floor(fallDistance − 3)`, and a player can enter a shaft from a step above it or mid-jump, which adds up to 2 more HP. The plan therefore reserves that much: planned damage is `min(4 HP, floor(health) − 1 HP − 2 HP)` and the shaft depth is `planned + 3`, so even the worst realistic entry leaves at least half a heart. The depth is re-derived from the player's health at the moment the ground is actually removed, not only when the trap is planned: if they have been hurt in between, the shaft is shallower or skipped.
- **Terrain only.** Harm may only come from ordinary terrain consequences: falling into a pit the presence dug, touching a cactus it planted. The presence never attacks, never spawns or commands entities, never uses fire, explosions, drowning, or lava, never floods, and never destroys the block a player stands on.
- **Survivable and escapable.** Pits are at most 8 blocks deep, end on solid natural ground, and cannot contain or sit above lava, water, cactus, or a void drop. The player can always pillar or dig out.
- **Deniable and unseen.** Traps only occur on plain natural terrain away from player builds (§8.8 protections still apply), only where the player is actually walking (predicted from their own movement), and only when no player can see the act happen (gaze and proximity guards as in §2 "never visible"). The player may notice the prepared ground, never the act.
- **Never creative or spectator.** Players in creative or spectator modes never receive traps.
- **All other §2 rules hold at any distance** — the play band only re-anchors proximity for the acts above; containers, redstone, maps, mobs, and identity stay untouched.

### Pacing

Direct play is the loudest layer of the experience and therefore the rarest. Interactions are reactive and capped by per-player cooldowns; messing comes in rare clusters with long gaps; traps are rare even inside a cluster and carry their own long per-player cooldown. Long silences still dominate (§4, §9). The presence never plays with a player who is fighting, building, or sleeping, and never plays with the same player twice in quick succession.

### Config (§12)

- `playWithPlayer` (default true) — enables interaction reactions and messing.
- `playTraps` (default true) — enables the trap layer; requires `playWithPlayer`.

### Implementation status (v0.1.0)

`com.example.unseenplayer.play.PlayDirector` implements all three layers and is the only place §23 acts.

- **Interaction:** `PlayerBlockBreakEvents.AFTER` answers the player's mining with mining or footsteps a distance away; `UseBlockCallback` schedules a door the player closed to swing shut behind them, and a chest or barrel they closed to open and close again a few seconds later (contents never touched, and the callback always returns `PASS`).
- **Messing:** on the scheduled beat, one of four pranks on the player's own walking route — snuff a torch/lantern ahead of them (never a redstone torch), open a hand door ahead, place a single cobblestone or dirt block behind them, or drop a single cobblestone/dirt item behind them with a 3-second pickup delay so it stays where it was left.
- **Traps:** a 1×1 shaft dug into plain natural ground 10–20 blocks ahead of a walking player, preceded by an audible 3–5-hit mining rhythm at the spot. Column legality requires natural solid blocks with no fluid in or beside them, a solid non-air floor under the pit, and a 5×5 patch of air-or-natural terrain only (no player structures).
- **Guards, shared by every act:** nothing fires for creative or spectator players, sleeping players, players in damage recovery, or players with recent combat history or hostiles within 12 blocks; nothing fires within 8 blocks of a player-placed block entity (their base); no act runs while the act spot is witnessed — any player within 6 blocks, or looking at it with clear line of sight and light level 7+, cancels it. Darkness only hides an act from beyond 12 blocks.
- **Play cadence:** first beat 2–5 minutes after the world loads, then 8–22 minutes between beats; reactive interactions have their own 3–8 minute per-player cooldowns; traps carry their own 20–50 minute per-player cooldown and fire on only 22% of beats. All gaps scale by `intensity` through `gapFactor()`.
- **Debug (§13):** `/unseen play [interact|mess|trap]` forces one act on the executing player with every safety check still applied (a refused trap is reported as scheduled-but-may-be-skipped, and the reason appears as a `[TUP Debug]` line); `/unseen silence` clears pending play acts; `/unseen status` reports the next play beat, pending acts, tracked players, and whether traps are armed.

## **24. The Stalker's Path (owner amendment, 2026-12-21)**

Owner direction: an immortal unseen entity paces behind the player, leaving a dark trail of black concrete, deepslate, and blackstone wherever it walks. Touching it kills. This section is governed by its own safety floor below; where §23 "never lethal" reads as forbidding this, §24 wins — but only for this specific contact mechanic, and only under the conditions listed.

### Doctrine

The stalker is a singular presence — not a mob, not a player, not killable. It walks the world at a slow, patient pace, always behind or beside the player, never ahead where it could be seen approaching. Each block it steps on is converted into a dark variant (deepslate, polished deepslate, blackstone, polished blackstone, basalt, polished basalt, or black concrete) creating a visible trail of "wrong" terrain that the player can find and follow. The act of conversion obeys the same deniability rules as all presence acts: it only happens when no player can see the block (gaze + light guards). You never see the stalker move; you only find the trail it left.

### The stalker's movement

- A single position per player, tracked per world. Starts 16–24 blocks directly behind the player's back on world load or first join.
- Moves at ≤ 1.2 m/s (sneak speed) toward a point 8–12 blocks behind the player's current position, recalculated each tick. It never overtakes the player; it paces them.
- Movement is gated by the unified `unobservedSpot` guard (same as §23): the stalker may only convert the block it steps onto when that block is not witnessed — no player within 6 blocks, and no player looking at it with line of sight and light level 7+. Darkness counts as unseen beyond 12 blocks. If the block is watched, the stalker waits (does not advance that tick). This makes the stalker advance when you look away — a weeping-angel rhythm.
- The stalker follows terrain height: it steps onto the highest solid block at its target x/z (using `MOTION_BLOCKING_NO_LEAVES` heightmap). It never steps into fluid, lava, or void; if the path is blocked it circles around.
- The stalker is dimension-aware: if the player changes dimension, the stalker re-anchors behind them after a short delay.

### The trail

- Each tick the stalker successfully moves, the block at its new position is converted to a dark block chosen by weighted palette: deepslate (30%), polished deepslate (20%), blackstone (15%), polished blackstone (10%), basalt (10%), polished basalt (5%), black concrete (10%). The result is a mixed, geologically incoherent trail — obviously wrong.
- Conversion rules: never overwrite a block with a block entity (chests, barrels, etc.); never overwrite within 8 blocks of any block entity (player base protection, §8.8); never convert the block the player is standing on or within 2 blocks of their feet; never convert fluid, air, or non-solid blocks; only convert natural or player-placed solid blocks. The conversion is a simple `setBlock` with flag 3 (notify neighbors + physics).

### Lethal contact (hard safety floor)

If `stalkerLethal` is enabled (default true), physical contact with the stalker kills the player instantly — but only under ALL of the following conditions; if any check fails, contact does nothing:

- **Grace period:** never lethal within the first 20 minutes of a player's session (since first join or world load).
- **Mode guard:** never lethal to players in creative, spectator, or peaceful mode.
- **Speed ceiling:** the stalker never moves faster than sneak speed (1.2 m/s); the player can always outrun it by walking (4.3 m/s) or sprinting.
- **Contact definition:** death occurs only when the player's bounding box intersects the stalker's 1×2×1 volume at its feet position — i.e., the player must physically step into the same block the stalker occupies. No proximity aura, no ranged attack.
- **Reset on death:** when a player dies to the stalker (or any cause), the stalker re-anchors 20 blocks behind their new spawn point and the grace period restarts.
- **No kill on spawn:** a player who just joined or respawned cannot be killed for 30 seconds.
- **Audio escalation:** as the stalker closes distance, ambient cues intensify (warden heartbeat, sculk sensor clicks, faint footsteps) so the player has fair warning before contact becomes possible.
- **Never an attack:** the stalker does not deal damage; it sets the player's health to 0 via `setHealth(0)`. The death message is generic ("player died") — no custom death message reveals the stalker.

### Config (§12)

- `stalkerEnabled` (default true) — enables the stalker and its trail.
- `stalkerLethal` (default true) — enables lethal contact; if false, the stalker still walks and leaves a trail but contact is harmless.

### Pacing

The stalker ticks every server tick (20 Hz) but only attempts movement every 2 ticks (10 Hz) for performance. Its maximum advance per attempt is `1.2 / 10 = 0.12` blocks, so it covers ~2.4 blocks/second — slow enough to track, fast enough to feel relentless over minutes. The trail appears gradually; a full 100-block trail takes ~40+ seconds of unwatched movement.

### Implementation status (v0.1.0)

`com.example.unseenplayer.play.StalkerDirector` implements §24. It registers on `SERVER_STARTED` after `PlayDirector`, shares the `unobservedSpot` and `walkDirection` logic from `PlayDirector`, and uses the same per-player `PlayState` for cooldowns (extended with stalker fields). Debug: `/unseen stalker [status|clear|reset|force]` forces the stalker to spawn/advance for testing with all safety checks applied.

## **21. Final product definition**

The finished mod should create the impression that another player has been independently surviving in the same Minecraft world.

Sometimes the evidence should be ordinary and easily dismissed. Sometimes it should be difficult to explain. Occasionally, several discoveries should make earlier events seem connected.

But there must never be definitive proof.

The player should be left wondering:

- Was that chest always like that?
- Who mined this tunnel?
- Why are there torches underground?
- Was someone walking outside?
- Why does this room look familiar?
- Has something been living here longer than I thought?

**The Unseen Player is not a monster mod. It is a simulation of another player's unexplained presence.**
