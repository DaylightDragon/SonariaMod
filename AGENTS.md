# Agent notes for SonariaMod

Read this before working in the repository. It is written for future coding-agent sessions so context does not
need to be rediscovered. Reply to the user in **Russian**; code, comments, commit messages and docs are English.

## Workflow rules

- Work only on branch `stonecutter`; the project has a single Stonecutter node `26.4-neoforge`.
- Second local dev client (different nickname, separate game dir `run2/`): `.\gradlew.bat :26.4-neoforge:runClient2`
  (default nick `Player2`, override with `-Pclient2Name=Nick`); first client nick can be overridden with `-PclientName=Nick`
  (default `Dev`). `.\gradlew.bat :26.4-neoforge:runBothClients` launches both at once via ModDev's generated launch
  scripts (`createClientLaunchScript`/`createClient2LaunchScript`); close running clients first because artifact jars
  are locked. Dev LAN/direct connections to a singleplayer-hosted world work because client-only
  `IntegratedServerDevAuthMixin` disables integrated-server online authentication outside production (dev access
  token is `0`); production behaviour is unchanged. Dedicated dev server already uses `online-mode=false`.
- `/sonaria` currently has no permission gate: all players (not only ops) can run it and all subcommands
  (`SonariaCommands.register` root literal has no `.requires(...)`).
- Creature attacks work without an animation clip if the species has an ATTACK hitbox: `CreatureRuntime.startAttack()`
  uses fallback duration `0.5s` and active window `0.15..0.45s` (`FALLBACK_ATTACK_*` constants; ATTACK hitboxes with
  missing `active_from/to` default to those values), keeps idle/walk playing, and skips `TriggerAnimationPayload` when
  the resolved clip is null. Species with a valid clip (Olatua `attack.bite`) still use it normally.
- Abstract sprint direction for morphed TANK/HYBRID players: `client/mixin/ClientInputMixin` overrides
  `ClientInput.hasForwardImpulse()` while morphed in a mode with independent body yaw. In TANK any WASD input counts
  (so Ctrl+S / strafing / double-tap can sprint from any direction); in HYBRID only forward W movement counts
  (`forward && !backward`, so W / W+A / W+D sprint but S and pure strafing do not). Other vanilla conditions
  (crouch, item use, collision, food, water) still apply; FALLBACK/UNCHANGED keep normal camera-forward impulse.
- Creature walk/run speeds are separate numbers: `creatures/<id>.json` uses `walk_speed` and `run_speed`
  (`movement_speed` remains a legacy fallback: walk = movement_speed, run = 1.3x); `CreatureMovementStats(walkSpeed,
  runSpeed, turnSpeedDegreesPerTick)` syncs both via `MovementStatsPayload`. `PlayerSpeedMixin` uses `walkSpeed`
  normally and `runSpeed` while `player.isSprinting()`, dividing the vanilla `minecraft:sprinting` +30%
  ADD_MULTIPLIED_TOTAL modifier out of the attribute multiplier so `run_speed` is authoritative (potion/slowness
  modifiers still scale it). Profile command keys: `walk_speed`, `run_speed` (legacy `speed` sets walk and 1.3x run).
- HYBRID body turn speed is scaled by the global asset JSON config `assets/sonariaworld/config.json`
  (`hybrid_turn_speed_multiplier`, default `0.65`, range `0.05..2.0`; `1.0` = old HYBRID speed). Loaded by
  `common/config/SonariaConfig` via classpath resources (no NeoForge config TOML); applied in
  `HybridMovementController` to `context.turnSpeedDegreesPerTick()`. TANK keeps its tanh-eased curve.
- Creatures step up one full block: `CreatureMovementStats.CREATURE_STEP_HEIGHT = 1.0` is applied to morphed players
  in `PlayerMovementService.apply` (restored to the vanilla `Attributes.STEP_HEIGHT` default `0.6` on unmorph) and
  registered for `OlatuaEntity`/`LissiceousEntity` in `EntityRegistry.registerAttributes`.
- Key bind `key.sonaria.toggle_movement_mode` defaults to the `ё`/grave physical key (`InputConstants.KEY_GRAVE`, SDL
  scancode 53 in 26.4; `ClientSetup`/`ClientEvents`). It sends `ToggleMovementModePayload`; server handler toggles
  TANK<->HYBRID only if the player's authoritative mode is currently TANK or HYBRID (UNCHANGED/FALLBACK ignored).
- `/sonaria morph` sets TANK after morphing if the previous movement mode was neither TANK nor HYBRID; `/sonaria
  unmorph` resets mode to UNCHANGED if it was TANK or HYBRID. This policy lives only in `SonariaCommands`, not inside
  `PlayerMorphService`.
- Remote morphed players' dummy render entities mirror `player.walkAnimation.speed()` (`ClientMorphManager.tickClient`)
  instead of recomputing from remote `deltaMovement` (which can stay stale/nonzero); fixes other players always
  showing the walk animation.
- Procedural creature animation (TANK steering body bend + camera-driven head look-at) is automatic and needs no
  baked Blockbench clips or per-species numbers: `common/creature/pose/ProceduralRig` derives torso anchor, head
  assembly, longitudinal samples and per-bone global-rotation fields from rest cube AABBs + pivots; global tuning
  lives in `ProceduralPoseController` (`MAX_STEER_BEND_DEGREES=30`, `STEER_FULL_TURN_SPEED_DEG_PER_SEC=120`,
  `MAX_STEER_INPUT=4.0` so high turn speeds bend up to 120° (20 deg/tick ≈ 100°), `STEER_IN_RATE=12`,
  `STEER_RETURN_RATE=5`, editable `STEER_WEIGHT_CURVE` control
  points from tail tip s=-1 through torso anchor s=0 to head s=+1, `MAX_LOOK_YAW_DEGREES=65`,
  `MAX_LOOK_PITCH_DEGREES=40`, `LOOK_START=0.30`, `STEER_LOOK_YAW_SUPPRESSION=1` hiding camera yaw look-at while
  steering, in/return rates). Optional `"head_bone"` in `creatures/<id>.json` explicitly overrides the automatic
  head assembly root (current species set `head` / `Head`; missing/invalid value falls back to auto). Optional
  `"head_neck_roots": [...]` lists explicit roots of head/neck subtrees (current: `lissiceous` `["Neck"]`, `olatua`
  `["neck_start"]`; future models should get this from naming and the list can be removed). Meshless chain joints
  beneath the torso anchor with sane pivots (e.g. `lissiceous` `Neck`) are animated in topological order with
  automatic pivot-based longitudinal weights so neck/head pivots are carried smoothly (`NeckLower` keeps its old
  broken pivot, is excluded, and inherits `Neck`'s partial field). Limb branches (below anchor + laterally offset,
  e.g. legs) are detected automatically
  and kept rigid: the top limb bone follows the nearest trunk bone's full bend transform via additive rotation +
  position-pixel deltas (`PoseDeltas`), descendants get no local delta. Server `CreatureRuntime` applies the same
  additive rotation/translation channels to `SkeletonPose` (hitboxes follow bend/look) and syncs the smoothed
  state via `SecondaryPosePayload` -> `ClientSecondaryPoseService` (50 ms interpolation) ->
  `CreatureEntityRenderer.adjustModelBonesForRender` (GeckoLib `BoneSnapshots` are radians with X/Y negated,
  unlike raw Bedrock channel degrees; position pixels added directly). Inputs are derived in
  `CreatureRuntimeManager.poseInputFor`: steer only in TANK = actual body angular speed
  (`bodyYawDelta/dt / STEER_FULL_TURN_SPEED_DEG_PER_SEC`, not normalised to creature turn stat), times
  speedFactor; no WASD-key lateral intent, so aligned straight movement (holding D / A / diagonal after the
  body finished turning) stays unbent; look yaw `cameraYaw-bodyYaw` in independent-body modes (suppressed while
  steering), pitch = camera X rotation. Full guide: `docs/PROCEDURAL_ANIMATION.md`.
- Commit completed work. Keep the working tree clean after commits.
- Quick compile: `.\gradlew.bat :26.4-neoforge:compileJava -x createMinecraftArtifacts --console=plain --no-daemon`.
  If a dev client is holding `versions/26.4-neoforge/build/moddev/artifacts/minecraft-patched-26.4.0.34-beta.jar`,
  full `build` can fail with AccessDenied; the command above avoids it. See section 13 of `docs/WORLDGEN.md` for
  smoke tests.
- Keep modules decoupled; the player is the morph carrier via a client-only dummy GeckoLib entity. Movement, hitbox
  and HUD work must stay intact.
- Do not add custom sand/sandstone blocks without original textures; never copy AP/third-party textures. Current
  world palette is vanilla blocks only and deliberately **terracotta-free**.

## Player identity (abstract ID)

Server-side player-scoped data and future persistence must be keyed by `common/player/PlayerId` (`PlayerId.of(player)`), never raw UUID/name. It resolves automatically from `MinecraftServer.usesAuthentication()`: online-mode=true -> canonical account UUID string; online-mode=false -> lowercased player name (Minecraft names are case-insensitive). `Map<PlayerId, ...>` is used by profile/morph/session/spawn/debug services; network entity-ID maps (`player.getId()`) stay `int`. See `README.md`.

## Sync foundation (`common/sync`)

Data-agnostic symmetric replication skeleton, intentionally not tied to profile/creature payload formats: `ReplicaId` (random UUID v4 + persisted store metadata), `VersionVector` (`ReplicaId -> long` per record, causal relations), `SyncRecord`/`RecordKey`/`SyncManifest` (opaque payload + hash + version + tombstone), `SyncStorage` (`FileSyncStorage` local durable JSON-envelope store with lock/meta/backups/conflicts/quarantine; `InMemorySyncStorage`), `SyncEngine` (local writes/dirty/ack, `planSync` manifest diff, `applyRemote` causal apply, pluggable `RecordValidator` and `ConflictResolver`, default deterministic `lastUpdatedWins` with archived both-branch conflict copies). Not yet wired to Minecraft network/20s scheduler/graceful logout UI; future feature code supplies payload bytes and validators. See `README.md` and `common/sync`.

## Front-end lobby flow (latest)

Every join enters a front-end flow handled by `common/player/SessionFlowService`: `PlayerListMixin` (HEAD of `PlayerList.placeNewPlayer`) stages the `ServerPlayer` high above spawn (flying/invulnerable, original pos/abilities captured) before login packets; client `ClientSessionFlowManager` keeps an opaque custom screen (`client/menu/SetupPlaceholderScreen` / `MainMenuScreen`) and suppresses world/music audio each tick. Setup placeholder shows on first join to singleplayer world or unconfigured server for operator (`WorldSetupState` file `<world>/sonariaworld/setup.json`), main menu shows on every join. Real creature storage: `CreatureInstanceStore` uses `common/sync` `SyncEngine` + `FileSyncStorage` at `<world>/sonariaworld/sync/`, JSON record `creature_core/<uuid>` (`CreatureRecordCodec` schema v1, species `lissiceous`, `PlayerId` owner, placeholder vitals/appearance, per-dimension locations) validated by `CreatureRecordValidator`. Menu actions via `SessionActionPayload` (COMPLETE_SETUP, CREATE_CREATURE, DELETE_CREATURE, START); `OpenMenuRequestPayload` via `M` keybind (`ClientSetup.OPEN_MENU`) or `/sonaria menu` returns active players to lobby, saving current location into slot 01 first. START restores abilities and teleports to slot-01 stored location in current dimension, or random safe point within 100 blocks of overworld spawn fallback; updates creature location; sets morph to stored species and switches client camera to `THIRD_PERSON_BACK` on frontend->PLAYING transition. Logout restores original staging pos/abilities before save (or saves live location when playing); server stopping restores front-end players before save; store closed on server stop. UI background in `MenuBackdrop`: smooth two-color diagonal gradient slowly drifting between blue/cyan and violet/pink palettes plus sparse flying light streaks and pixel sparkles (no visible anchor/grid bands). UI is free-floating reference-style cards: no covering main window (backdrop always visible); top-left `SONARIA / LOBBY` wordmark, top-right `MC 26.4` chip + `x`, left translucent slate sidebar (`CREATURES 0/1`, green Create / Slot Full, selected slot row), center showcase card (species title, gold STARTER badge, ID/created/status rows, VITAL/STAMINA bars, green Play + red Remove with Confirm armed state) or empty card, detached bottom status chip; Setup uses top bar, compact centered card (FIRST-RUN SETUP, title, wrapped note, metadata strip) and detached green Continue button. Slate cards have 2px dark outlines, chamfered corners, single top highlight; buttons use muted green/red/slate gradients; `PixelCreatureSprite` removed (no model/image preview yet). Not yet configurable/disable-able per server; multiple slots/skins/palettes/settings pages future.

## Movement modes (recent fix)

`UNCHANGED` is the default mode at game launch and after client reset (vanilla input untouched until the player
runs `/sonaria mode tank|hybrid|fallback`). `MovementMode.DEFAULT = UNCHANGED` is used by
`ClientMovementState`, `PlayerMorphService.movementMode` and packet sync. `PlayerMovementService.apply` sends
`MovementModePayload` along with stats on login/respawn/morph so a fresh client stays authoritative/default.
The other modes are TANK, HYBRID, FALLBACK; UNCHANGED must remain the launch default.

## World generation (Arch Desert)

Full engineering reference: **`docs/WORLDGEN.md`** - read it before touching worldgen. Quick orientation:

- `common/worldgen/ArchDesertField.java` is pure Java (no Minecraft imports): deterministic analytic height,
  mountain potential waves, oases, palette, formation sites (main 152-block grid, hills 66, knobs 30), cup
  envelopes, aprons, inverted anisotropic rock-scaffold (`NetworkLayers`), solid-fraction tuning and connectivity
  keep-mask. Offline preview tools live in `C:\Users\Ivan\AppData\Local\Temp\opencode\archpreview` (uncommitted).
- `neoforge/worldgen/ArchDesertChunkGenerator.java` fills chunks in order terrain -> aprons -> formation rock,
  maps material IDs to vanilla blocks, disables vanilla structures/carvers for the preset, provides calm spawn origin.
- `neoforge/worldgen/PalmTreeFeature.java`, `WorldgenRegistry.java`; datapack JSON under
  `src/main/resources/data/sonariaworld/worldgen/` and `data/minecraft/tags/worldgen/world_preset/normal.json`.
- Current visual/structural invariants: air > land in main envelopes (solid 30-48%, target 39%); no terracotta;
  tall formations use richer sandstone strata above a potential-dependent plain-sandstone base cut; repeated
  secondary-component check with temp `ConnDiag`; no tiny random noise holes/fragments. Medium additive and fine
  noise layers were removed to keep shapes broad; legacy fields in `NetworkLayers` are unused.
- Main formations appear only at mountain potential `p >= 0.28`; `p < 0.52` sites become plain-sandstone
  proto-mountain hills; potential also scales formation size/height, hill/knob chance/height, aprons and foothills.

## Layered Plateau Desert variation (added recently)

Separate isolated test preset/biome/generator for layered sand-stone plateaus, independent from Arch Desert:

- `common/worldgen/LayeredPlateauField.java` (pure Java): smooth dunes; plateau complexes on a 170-block grid
  (chance 0.68) with 0-2 satellite lobes and arbitrary sizes R=30..108; continuous noisy terrace potential
  (`outerLevel`, `innerValue`, `P = min`) whose nested level sets guarantee lower tiers contain upper tiers while
  each contour has a different organic shape; 3-5 main levels with unequal risers 6-16 blocks. Main riser corners
  are beveled via TERRACE_BEVEL=0.32 + TERRACE_BEVEL_STEPS=3 in Lobe.beveledTerraceY (small rounded
  micro-steps instead of sheer 90-degree jumps).
- Partial intermediate shelves between floors exist on selected risers at random heights, gated by a separate
  fixed-scale noise with density control (`SHELF_DENSITY=0.16`, `SHELF_CORE_DENSITY=0.04`, quantile thresholds).
- Flat terrace benches have small dry erosion from a clamped [0,1] noise (`erosionNoise01`), density-controlled
  (`EROSION_DENSITY=0.08`, `EROSION_CORE_DENSITY=0.02`, max depth 2): patch edges are 1 block deep, cores 2 blocks.
- Near-top 3D erosion (`LayeredPlateauField.carvesAt` + `CarveGrid`, mirrored in `PlateauTurntable`): vertically
  elongated, density-gated (`TOP_EROSION_DENSITY=0.10`) noise only on the top two terrace levels (`inTopZone`),
  carving shallow 1-3 block interior top pits + edge grooves up to 8 blocks deep with a 4-block wall margin via
  height-grid checks. Earlier subtle wall-recess/central-undercut erosion was removed because it did not read clearly.
  Carved blocks are AIR; heightmap plans stay unchanged.
- Worm-like rim-to-basin tunnels (no chance gate): `createRimTunnels` samples main-lobe analytic terrain on a
  3-block grid over inner basin (`0.95*innerRadius`) and collects flat points for each actually present inner floor
  `levelY[k]` (`k=innerLevel..levels-1`). One tunnel per present inner level + a second attempt for the lowest floor
  (origin angular separation >0.55 rad). Each starts exactly at a floor point (`centerY = targetFloor + 0.8 + radiusV`)
  and runs outward with worm path: lateral wiggle (latAmp 2.2-4.8, two harmonics, ramp over first 8 blocks), vertical
  slope ±(0.06..0.20) blocks/block plus vert wiggle 1.2-3.0 amplitude period 14-30. Radii 2.2-2.7 H / 2.1-2.5 V, noise
  modulated; `RimTunnel.contains` now uses a flat floor across the tunnel width at `centerYAt(s)-radiusV` with an
  arched ceiling (instead of U-shaped elliptical bottom) so tunnel interiors are walkable without sideways climbing.
  Rim tunnels also get sparse glowstone ceiling lights in generator. Validation samples centerline every 2 blocks against analytic terrain: open inner start, contiguous roofed
  rock band >=4 samples (`top >= centerY(s)+rvMax*1.22+roof3+dryErosion2`), open outer end; tries up to 12 points per
  level and 2 angle jitters. Average ~3.4 tunnels/plateau, never zero in test area.
  Carving (`LayeredPlateauChunkGenerator.applyRimTunnels` / `PlateauTurntable`) removes the full tube including
  surface/bevel blocks at mouths (no top-skip on normal terraces) so entrances cannot be capped; only pond/pondShore
  columns keep `y >= topSolid-1`, lowland oasis water columns skipped, lowland non-water approach carved.
  `getBaseColumn` ignores tunnels. `RimTunnel` exposes bounds + `outerMouthX/Z`; `rimTunnelsNear`, `PlateauPreview`
  `rimTunnels=N`, `/sonaria worldgen tunnel [cellRadius]` teleports to nearest tunneled plateau's outer mouth.
- In open mountain-free lowlands, ordinary Arch Desert terrain is reused: `ArchDesertField` base dunes/plan
  (including oases + water/materials) for non-plateau columns, plus Arch's `simpleReliefNear` sandstone hills/knobs
  and aprons overlaid only where `plan.archPlan()!=null`; none of Arch's large `ARCH` formations are used.
  `ArchDesertField.oasisAt` is cached. Generator/previews apply lowland aprons+rock after base terrain fill and
  `getBaseColumn` mirrors relief via `lowlandReliefTop`.
- Bench-pond waterfalls: `LayeredPlateauField.computeWaterfall` pairs an upper bench pond with a nearby lower pond
  (±2 pond cells, center dist <=42, drop >=3, sorted by distance). It builds a 4-connected DDA path between pond
  edges, trims cells inside ponds, rejects third-pond crossings, and validates upper flat -> lip -> lower flat height
  profile (`firstDrop>0`, lower `benchY` reached, transition <=24 cells, path <=60 cells). Cells are `STREAM_UPPER`
  (trench 1 deep, water=upper.benchY), `STREAM_FALL` (lip column full drop low..upper), `STREAM_LOWER` (trench at
  lower.benchY), each with two perpendicular bank coords. `LayeredPlateauChunkGenerator.applyWaterfalls` (mirrored in
  `PlateauTurntable`) clears channel cells up to upperLevel, ensures solid floors, places WATER source blocks marked
  for postprocessing, fills fall column with water low..upper, and fills bank blocks with sandstone (`isOpen` only)
  at the water level (full height for fall) so water is contained and falls into the lower channel/pond; pond cells
  are untouched. Cached per pond cell; `waterfallsNear`, `nearestWaterfall`; `/sonaria worldgen waterfall [cellRadius]`
  teleports to a side view. Seed 12345 768x768 test area has 5 waterfalls.
- Periodic flush small ponds on flat benches: grid 28, chance 0.70; validated/shrunk to fit flat patches; water
  level = bench top Y, basin 2-4 blocks deep, sand shore + clay deepest bottom; palms can ring them.
- Organic lowland oasis ponds shared by both deserts (`ArchDesertField.Oasis`, also used in Layered lowlands):
  `OASIS_CHANCE=0.42`, jitter +-20, size tiers 46% radius 7..10, 28% 10..15, 13% 15..21, 13% large lakes 22..28
  (~40-50 blocks across); aspect 0.62..1.08, noise-warped `shapeDistance` shoreline (`0.15*n(0.08)+0.07*n(0.19)`),
  water level from min rim at 32 points *1.48, bank profile clamped to `water+1..water+2.6` with safe no-leak shore
  blend up to `OASIS_HEIGHT_INFLUENCE=2.0`; `OASIS_INFLUENCE=1.6` still controls water/material.
- Oasis rockwork (`OasisArch`, all oases, only placed into air/water, both Arch and Layered lowland generators):
  `Kind.ARCH` (`OASIS_ARCH_CHANCE=0.55`) full bank-to-bank low parabolic sandstone bridge; `Kind.NOISE_SPUR`
  (`OASIS_NOISE_SPUR_CHANCE=0.33`) one-sided curved anchor rib plus flattened anisotropic 3D noise sheets (two
  crossing families, y frequency 1.9..2.6x, broad horizontal/vertically thin plates, tapering over the water).
  Remaining ~12% plain. `/sonaria worldgen oasis` views across rockwork when present and reports arch vs spur.
- Biome borders in combined `all_biomes` world are seamless: delegates get `borderGrid=512`; low-frequency terrain
  blend uses 4 octaves while full biome/surface contour adds stronger 17/8/4/2.2/1.3-block octaves (weights
  0.030/0.024/0.018/0.010/0.004; see boundaries below). Arch drops
  `!Formation.ordinaryRelief` within 12 blocks of a region border. Layered Plateau combined acceptance no longer
  rejects bbox border overlaps (that left only 3 of 738 raw plateau cells in ±16 cells): `computeSite` accepts a site
  when its centre is in the low-frequency OR full jagged Layered Plateau biome (`BiomeBorderField.layeredIndex`), and
  `CombinedSonariaChunkGenerator` routes every chunk intersecting an accepted site's lobe footprint circles or rim
  tunnel bounds (`LayeredPlateauField.intersectsFootprint`) to the layered delegate so plateaus/tunnels are never cut
  at chunk walls (priority volcano site core > tundra ridge > plateau footprint > volcano ridge core > plains
  feature footprint > low-biome route; `delegatePath` is `layered_plateau_desert` for routed chunks). Plateau acceptance also rejects a site when
  its own footprint chunks touch a higher-priority volcano site core or Tundra ridge (`overlapsCombinedStructures`),
  so those rare overlaps never slice a plateau; seed16 ±16 cells then accepts 144/738 raw sites (19.5%; nearest
  `(83,248)` r56 in the 6-biome layout, `(256,-249)` r31 in the current 7-biome layout). Border surface override skips repainting columns that are plateau
  terraces (`fields.layered().planColumn(...).terrace()`) so straddling mesas keep sandstone; other lowland columns
  still follow the smooth local palette. `LayeredPlateauChunkGenerator` caches its `LayeredPlateauField` per seed
  (also in `getBaseColumn`) instead of rebuilding all site caches per chunk; `SonariaCommands` plateau/tunnel/
  waterfall commands build the field with borderGrid 512 in combined worlds so they teleport to real accepted sites.
  Standalone presets use `borderGrid=0` (all raw sites).
  Tall thin formations were verified not to be chunk-border clipping (`FormationBoundsProbe` margins ample 58<132 etc.).
- `neoforge/worldgen/LayeredPlateauChunkGenerator.java` (codec `sonariaworld:layered_plateau_desert`), biome
  `layered_plateau_desert.json`, preset `layered_plateau_desert.json`, lang entries, normal preset tag, and commands
  `/sonaria worldgen plateau [cellRadius]` and `/sonaria worldgen tunnel [cellRadius]` (jumps to nearest tunneled
  plateau). Both `arch_desert` and `layered_plateau_desert` appear in Create World.
- Combined all-mod-biomes world preset `sonariaworld:all_biomes` ("All Sonaria Biomes"): `AllModBiomesBiomeSource`
  (`sonariaworld:all_mod_biomes`) uses `RegistryOps.retrieveGetter(Registries.BIOME)` and lazily enumerates/sorts every
  `sonariaworld:*` biome from the frozen lookup or the active server registry (preset decode uses a concurrent getter,
  so resolving in the constructor breaks integrated-server world creation). Biome layout is the climate-space
  `BiomeBorderField` layout (see below); `AllModBiomesBiomeSource` also stores indices for redwoods/tundra/swamp/
  volcano/layered/plains. `CombinedSonariaChunkGenerator` (`sonariaworld:all_biomes`) routes each chunk / `getBaseColumn`:
  accepted volcano cone/site core > tundra ridge > accepted plateau footprint > volcano mini-ridge core > Plains
  feature footprint (formations/ponds/springs) >
  low-frequency biome (`tundra`/`extinct_volcano`/`layered_plateau_desert`/`plains`/`redwoods`/`swamp`), with `arch_desert` and
  unknown future biomes falling back to Arch generator; `WorldgenRegistry` registers `BIOME_SOURCES`; both existing generators expose
  package-private static `buildChunk`.
  `normal.json` replaces the tag with order `all_biomes`, `plains`, `extinct_volcano`, `swamp`, `tundra`, `redwoods`,
  `layered_plateau_desert`, `arch_desert`,
  then vanilla normal presets; future presets go after `all_biomes` in reverse creation-date order. Smoke-tested via dedicated server
  with `level-type=sonariaworld\:all_biomes` (spawn area prepared, `Done`, no errors).
- Temp offline preview/debug tools (uncommitted, under `C:\Users\Ivan\AppData\Local\Temp\opencode\archpreview`;
  compile with `javac -cp D:\Stuff\Development\Mods\General\SonariaMod\versions\26.4-neoforge\build\classes\java\main;<tempdir>\classes -d <tempdir>\classes <Tool>.java`,
  run with `java -cp <same classpath> <Tool> [args]`; static last-case blockers jar may be stale, run `gradlew :26.4-neoforge:compileJava -x createMinecraftArtifacts` first):
  - **Camera / voxel inspection (preferred for Tundra):**
    `TundraVoxelRender.java <seed> <centerX> <centerZ> <halfBlocks> <step> <borderGrid> <yawDeg> <pitchDeg> <scale> <outName> [width] [height] [centerY]`
    renders one specific area as an orthographic voxel image (real per-block solid/air cells, so overhanging arc
    balconies, flat gaps underneath, strata bands and side ramps are visible), with adjustable camera yaw (degrees
    around Y), pitch (elevation; 5-16 low profile for overhangs, 25-35 top oblique), zoom (`scale`), image size
    (default 1400x860), optional forced vertical focus `centerY`; output goes to `archpreview/<outName>`. Use
    `TundraRidgeList.java <seed> <cx> <cz> <radius>` to print ridge centers/layer counts/bboxes. **Multi-angle
    protocol:** a single isometric render is misleading because ridge arcs/ramps/asymmetry are one-sided; always
    render at least four yaws (~25, 115, 205, 295) at low-mid pitch (8-16) and one wider context view (half 300,
    step 3); for block detail use half 105-170, step 1-2, scale 2-4. `TundraIsoPreview.java <seed> <centerX>
    <centerZ> <halfSpan> <borderGrid> <outName>` is a legacy heightmap-only renderer (no overhang gaps; earlier
    yScale=5 made ridges look like spires) - prefer `TundraVoxelRender`.
  - **Plains renderer (use before/after visual changes):** `PlainsVoxelRender.java <seed> <centerX> <centerZ>
    <halfBlocks> <step> <borderGrid> <yawDeg> <pitchDeg> <scale> <outName> [width] [height] [centerY]` renders a
    Plains field region as an orthographic voxel image (terrain, normal + mega rock formations, ponds, springs and
    water; trees/flowers are not simulated). Use several yaws (~35/125/215/305) at pitch 15-25 for side views and
    yaw 0 pitch 80-85 for top-down layout checks; output goes to `archpreview/<outName>`. Approximate voxel
    renderers exist for other fields too (`TundraVoxelRender`, `CombinedTundraRender`, `VolcanoVoxelRender`,
    `SwampSceneRender`, plateau/redwoods previews) - render instead of guessing geometry/scale from screenshots.
  - **Combined-world / biome-border inspection (must-use for cuts):**
    `CombinedTundraRender.java <seed> <centerX> <centerZ> <halfBlocks> <step> <borderGrid> <yawDeg> <pitchDeg> <scale> <outName> [width] [height] [mode old|new]`
    simulates the real `CombinedSonariaChunkGenerator` 16x16-chunk delegate routing (Tundra delegate renders full
    voxels; foreign delegates render simple base-height ground) so missing mountain wedges / chunk-wall cuts are
    obvious. `mode old` reproduces the historical bug (redwoods chunks skip ridge routing); `mode new` verifies the
    current unified `useTundraDelegate` rule. Zoom by lowering `halfBlocks`/raising `scale` (e.g. half 200-230, step
    2, scale 1.9-2.2) or use `TundraVoxelRender` for pure Tundra geometry. `TundraBorderRidgeProbe.java` finds seed16
    border ridge center `(1402.3,-2214.5)` (`bbox 1092..1713, -2484..-1945`) with foreign mountain chunks
    `arch=64 layered=0 redwoods=92 tundra=108`; `TundraBorderChunkDump.java` lists the foreign chunks. Old/new test
    renders: `combined_border_old_y25.png` vs `combined_border_new_y25.png`, `border_old_zoom.png` vs
    `border_new_zoom.png`, `border_fixed_zoom_a/b.png`. `TundraFadeProbe.java` prints
    `lowSpecialWeights` Tundra fade/full-vs-faded top per ridge; smooth fade test renders `smoothfade_deep.png`,
    `smoothfade_partial.png` show full mountain vs broad lowered hill, never spike towers.
  - **Reference images:** legacy Tundra reference screenshots downloaded for local comparison are cached
    (uncommitted) at `archpreview/ref_tundra1.png`, `ref_tundra2.png`, `ref_tundra3.png` (plus crops
    `ref_tundra1_crop.png`, `ref_tundra3_cliff.png`; source: Creatures of Sonaria wiki legacy Main World page).
    They show the target look: a massive rounded snow-capped mountain with thick curved snow/moss shelves, dark
    overhanging lips and gaps below, asymmetrical sweeping arcs. Latest user sketches (Minecraft screenshot with red
    diagonals + Roblox Studio terrain screenshots with wavy red contour lines) clarify the desired descents: broad,
    smooth ~20° slope bands that follow/wrap along the mountain flanks as wavy terraces between flat-ish shelves -
    not narrow radial ribs from the centre and not sheer vertical risers everywhere. User-attached chat images
    (including `RobloxScreenShot20220825_173541065.jpg`, `RobloxScreenShot20220904_224024950.jpg` and closeups) live only in
    chat context and are **not** saved to disk; after context compaction use the cached refs or ask the user to
    reattach. Latest original-game refs (pink/white blossom and green seasons) show rounded snowy terraced hills
    with irregular rock strata bands, snow on upper slopes, natural mixed stepped/smooth descents and no flat
    cantilevered slab canopies; target recreated with dual-profile blended terraces + tapered irregular overhangs.
    Never commit third-party reference images into the repo.
  - **Other tools:** `SwampMapPreview.java`, `SwampSceneRender.java`, `SwampProbe.java`, `SwampCaveSlice.java`,
    `SwampRampProbe.java`, `SwampRampBlocksProbe.java`, `CombinedSwampProbe.java`, `FindSwamp.java`,
    `SwampSlopeProbe.java`, `CrystalProbe.java`, `ShoreExitProbe.java`, `CrystalPaletteProbe.java` (Swamp
    terrain/scene previews, cave seal validation, spiral ramp step checks, combined leak probe,
    water-level shore exit coverage and crystal palette counts); `PlateauPreview.java`, `PlateauTurntable.java`, `ErosionStat.java`,
    `RedwoodsPreview.java`, `TundraPreview.java` (top-down Tundra map + stats), `TundraRidgeProbe.java` (raw vs
    combined ridge counts), `TundraRegionProbe.java`, `RiverPreview2.java <seed>` (river/lake map),
    `RiverDetailProbe.java`, `RiverStepProbe.java`, `SmoothBorderPreview.java`, `BorderBlendProbe.java`,
    `BorderHeightProbe.java`, `MixedChunkProbe.java`, `SlopeCompare.java` (height-churn guard),
    `BiomeJagLab.java`/`BiomeFractalLab.java`/`BorderTransitionLab.java` (border noise tuning maps).
- Redwoods forest biome `sonariaworld:redwoods` (preset `sonariaworld:redwoods`, generator codec `redwoods`,
  `RedwoodsField`/`RedwoodsChunkGenerator`): rolling brown-green hills (grass/podzol/moss/coarse/rooted dirt surfaces;
  ordinary rolling hills are always soil-covered — slope-based `exposedRock` on ordinary hills was removed because it
  made large treeless banded dirt/rock patches; rocky strata appear only on explicit Mountain features and pond
  beds), larger organic ponds/lakes (`POND_CELL=144`, chance 0.26; radius mostly
  9..20, some 20..27; 3-lobe noise shoreline) with seagrass/lily pads placed by generator, and rocky massifs
  (`MOUNTAIN_CELL=220`, chance 0.46) built from 1-3 tilted rounded vertical
  cylinders + 2-3 tilted horizontal rounded box slab layers, smooth-unioned (k~5-7) with soft 3D-noise edges. Caves
  are free-form 3D noise, not fixed tunnels: `MOUNTAIN_CAVE_SCALE=26.0` horizontal wavelength, vertical 0.82x,
  `MOUNTAIN_CAVE_DENSITY=0.46` upper-tail carve (`0.5+0.85*(0.72*n1+0.28*n2)`, second octave 2.1x), giving arbitrary
  numbers/placements of openings. Above `poolY=baseY+5.5` carved noise is AIR; below it only noise pockets inside 2D
  pool-mask patches and at least `CAVE_WALL_MARGIN=4` inside the hull become WATER (contained cave pools). Features:
  vanilla-block `RedwoodTreeFeature` (mangrove wood + persistent spruce foliage; crowns are radial drooping boughs
  around a shaped core, 4-8 boughs/tier with random length/angle/width/droop, stepped leaf thickness and visible
  branch logs in lower/middle tiers (`frac<0.66`); upper tiers shrink; giant 2x2 uses true `origin+1.0` centre,
  radius 8.6..10.2, height 27..38, and an irregular multi-peaked fork of 2-3 extra leaf spires instead of one flat
  cap; leaf Y uses `origin.getY()+y`) and `RedwoodBushFeature` (persistent plain/flowering azalea domes);
  biome JSON additionally uses vanilla tall grass/fern/flowers/berries/sugar cane/firefly bush and fixed brown-green
  grass/foliage effects. Seasonal tint is a future layer.
- Tundra biome `sonariaworld:tundra` (preset `sonariaworld:tundra`, generator codec `tundra`,
  `TundraField`/`TundraChunkGenerator`): cold olive rolling hills (`76 + 11*macro + 4.2*medium + 1.4*detail`), dense
  broad elongated layered mountains on `RIDGE_CELL=320` chance 0.84 (center jitter ±18, half-length 110..155,
  half-width = clamp(max profile width, 58..98), `MAX_Y=240`; ~45-50 combined ridges per 4096², ~10 within 700 of the
  seed16 deep-tundra point (1788,-1732), ~50% more than before). Each ridge is a **dual-profile blended terraced dome**:
  wavy outline from bent spine `spine=bend*(1-(u/halfLen)^2)` (`bend=±0.18*halfLen`), lobe contour
  `edge=1+a2 cos(2(theta+twist*rad)+p2)+a3 cos(3(...)+p3)+a4 cos(4(...)+p4)` (amps ~0.06-0.13/0.035-0.085/0.012-0.042,
  `twist=±0.65`). Two profiles `A`/`B` share `6..7` layers, `step=8.5..10.7`, `summitExtra=11..20` and total height,
  but have independently shuffled ramp/cliff orders (A `2..3` ramps; B `A±1`, clamped `1..layers-1`): ramp bands
  ~17-22° (`width=step/tan(angle)`, eased `t-0.04sin(2πt)`), narrow smoothstep cliff risers (2.2..4.0), benches
  2.0..4.8, top rounded summit dome (`1-(d/topD)^1.8`). Height blends `(1-mix)*A(d)+mix*B(d)` with
  `mix=clamp(0.50+0.30cos(2θ+φ2)+0.12cos(3θ+φ3)+0.08cos(2πu/halfLen+φu),0,1)`, so a cliff on one flank becomes a
  smooth ramp/merged terrace on another; scaled by `skyline=0.86+0.09cos(2.3πu+φ1)+0.05cos(4.4πu+φ2)` and
  `heightFactor=0.90+0.06cos(2θ+h2)+0.04cos(3θ+h3)`, small tilt ±0.045/±0.030, plus smooth undulation
  `warpAmp=0.8..1.6` (`sin(u*0.025..0.045+φ)*cos(v*0.03..0.06+φ)+0.4sin(...)`) so terraces/shelves are not flat copies.
  **Redesigned arc balconies:** only on cliff transitions (72% each) and only when that profile owns the sector
  (`shelfGate=smoothstep(0.46,0.72,profileWeight)`); arc mask `cos(freq*theta+phase)>threshold` (freq 1/2, threshold
  -0.18..0.27); `protrude 8..16` and thickness both taper smoothly to zero at arc/dominance ends (no abrupt slab cut),
  top anchored to blended bench height at `innerD` and rounded down up to 1.8 blocks toward the lip, underside
  thickness `5.5..8.0*(0.30+0.70*gate)*(1-0.28*outward)+bumpAmp(1.1..2.3)*gate*(0.35+0.65*wave)` (min 2) with
  bumpFreq 3..6 -> uneven hanging ceiling instead of flat plates; gaps still get sparse GLOWSTONE 1.6%. Combined-mode
  ridges exist when center is low-frequency Tundra and **fade smoothly to zero approaching any foreign biome**: in
  combined mode each column gets `ridgeFade = lowSpecialWeights(...)[1]` (the smooth low-frequency Tundra weight:
  0 outside/near borders and in foreign biomes, smoothly rising to 1 deep inside; probe confirms weight>0 always
  lies inside smooth Tundra because the flat margin covers fine jitter). IMPORTANT: use ONLY this smooth weight for
  fade - do NOT multiply by noisy `borderDistanceWarped` or binary `biomeIndexAt` per column (that caused 1-block
  spiky towers/checkerboard holes at borders). Ridge top/dome/shelves are blended toward local ground height with
  `ridgeFade` in `planColumn`/`containsBlock`/`topBlockY` (`ground + (raw-ground)*fade`, shelf thickness scaled by
  fade), so mountains sink naturally into ground before the border; foreign biomes have no Tundra mountain/decor.
  Unified `useTundraDelegate` routes chunks with low-biome Tundra or chunks whose ridge bbox intersects AND whose
  5x5 sample has Tundra low weight >0; other foreign chunks stay local (preserving their own vegetation, rivers,
  ponds, mountains, decor). `applyBorderSurfaceOverride` skips ridge rock (shift>3), `RIDGE_QUERY_MARGIN=310`. Gray-green strata stone/tuff/andesite/deepslate/mossy-cobble; ponds
  `POND_CELL=176` chance 0.26 radius 9..27 flat water min-rim-1 with gravel/clay banks (no mud); snow mask
  `0.018/0.045/0.12 noise + 1.0*altitude > 0.50`, `altitude=clamp((topSolid-80)/50,0,1)` -> sparse lowland patches +
  heavy snow on upper benches/slopes/summit. Multi-angle check with `TundraVoxelRender` (and `CombinedTundraRender`
  at borders). Feature `TundraTreeFeature` codec `tundra_tree` (placed count 4) + reused `redwood_bush`: 52%
  snow-dusted layered spruce 8..14, 34% birch/aspen with rounded birch/oak crown 6..10, 14% low wind-bent spruce
  4..6. New biome JSON (olive `grass_color` #6d7a46, cold fog/sky/water, temp 0.25, taiga/fern/flower/berry/firefly/
  sugar-cane features), preset `tundra`, lang entries, `/sonaria worldgen tundra [cellRadius]` teleports above
  nearest layered ridge. Combined world includes tundra automatically (dynamic biome list), routes `tundra` to
  `TundraChunkGenerator`, uses `CombinedTerrainHeight` global height with Redwoods/Tundra low-frequency weights,
  `BankStyle.TUNDRA` river edges (gravel/stone/coarse/moss/podzol/snow, no sand/mud) and river terrain/density 0.65.
  Summer look is current; winter-heavy snow overlay/seasonal tint remains future.
- Swamp biome `sonariaworld:swamp` (preset `sonariaworld:swamp`, generator codec `swamp`,
  `SwampField`/`SwampChunkGenerator`): slightly raised bog basin (`83.25 + 0.95*macro + 0.55*medium + 0.20*detail`,
  fixed `WATER_Y=80`, dry islands ~81-85 with +1.25 crown, shallow channels clamp depth 1..4) cut by a tangled
  shallow water network: two warped zero-contour channel families (primary + secondary) + broad pools; a slow
  district `wetGate` grows secondary channels/pools only in wet districts so dry districts keep large solid island
  land (no grid, no fractal speckle; standalone ~40.7% water, combined swamp chunks ~18-23% water). Materials:
  grass/moss/podzol/rooted dirt/coarse dirt/mud islands, mud/clay/gravel/tuff/stone shore band near water, strata
  stone/tuff/deepslate/mud/mossy cobble. **Water-level landing shelves:** dry wet-capable columns that have a direct
  4-neighbour water column (`adjacentToWater`, neighbor must satisfy the same wet-capable rules) and pass the slow
  shoreline access selector (`shoreAccessSelected`: `noise(x*0.031+57.3, z*0.031-19.7) + 0.45*noise(x*0.085-14.2,
  z*0.085+8.6) > -0.02`) are lowered to `groundTop = WATER_Y = 80` (solid block at Y=80, air at Y=81) and get
  non-soil pad materials GRAVEL/CLAY/TUFF/STONE/MOSSY_COBBLE (so trees/mushrooms/bushes cannot block the exit and
  crystals are suppressed there). This gives flush resting blocks at the water surface along selected shoreline
  stretches for calmly climbing out of water: standalone ~46% of shoreline columns are exits (6281/13554), combined
  swamp chunks ~32% (808/2504), `badExits=0`, seal/leak counters 0; `ShoreExitProbe` seed16 512x512: all water
  cells have an exit within avg Manhattan 14 blocks (77% within 20). Surface glowing crystal clusters on dry
  islands: cell 72, chance 0.55, up to 6 candidate spots requiring dry area radius 4.8 (`wf<0.38`) + border clearance
  3 + swamp weight>0.35; 2-4 tilted faceted shards (normal 5.5..9.5, 22% giant 12..16.5) use a mixed palette:
  CRYSTAL_CORE=SHROOMLIGHT, CRYSTAL_TIP=OCHRE_FROGLIGHT, CRYSTAL_BAND=MAGMA_BLOCK, CRYSTAL_RESIN=RESIN_BLOCK,
  CRYSTAL_GLASS=orange stained glass, CRYSTAL_GLASS_PALE=yellow stained glass (`Blocks.STAINED_GLASS.orange()/
  yellow()` in 26.4 ColorCollection; MATERIAL_COUNT=24). Facet styles per column: ~44% resin prism with glowing core
  seam/occasional glass, ~22% shroomlight prism with resin seam, ~16% stained-glass facet with pale crown streaks,
  ~18% resin-dominant ridge with core/glass glints; spiral magma bands `(y+(x>>1)+(z>>1)) % 5 == 0` and pale
  OCHRE_FROGLIGHT tips wrap every style (`CrystalPaletteProbe` sample: core=105 tip=114 band=82 resin=126 glassO=36
  glassY=39). Cave floor crystal clusters and colossal tree root crystals also mix resin and glass. Crystals are
  never placed over water or an open cave mouth. Caves: cell 96 nodes (78%, chamber 64%,
  `floorY` clamp 58..65, radius 2.1..6.5, edges 72% curved tunnels, 38% mid-edge rooms), global cap
  `CAVE_TOP_CAP=WATER_Y-9=71` and per-column `safeMax=min(71, groundTop-4)` keep every ordinary cave/room sealed
  (>=5 solid layers below water beds); lit chambers (78% chamber, 20% junction, 74% edge room) get floor crystal
  clusters + ceiling GLOWSTONE (generator validation scans upward to the actual merged ceiling). **Entrance ramps
  (no vertical shaft):** chamber 62% with dry area radius 7.0 (`wf<0.36`) creates a spiral ramp from the dry island
  surface down to `floorY`: 2.75..3.15 turns, centre radius ~3.95..4.25 with wobble, 57 samples, tunnel radius
  ~1.5, height ~3.05, slope ~0.28-0.32, path length ~69-78 blocks. Columns are carved per precomputed coil layer
  (`EntranceRamp.layerMinF/layerMaxCeil`, nearest-segment projection) and half-step floor cells receive bottom
  slabs (`SwampField.rampSlabsNear` -> `STONE_SLAB`/`MOSSY_COBBLESTONE_SLAB`/`TUFF_SLAB`, `SlabType.BOTTOM`) placed
  by `SwampChunkGenerator.placeRampSlabs`; walking surfaces descend in 0.5-block steps (probe: 0 neighbor pairs
  >0.5, max step 0.5) so it is auto-steppable up/down without jumps. Ramp cells require `wf<0.40` and dry ring, so
  never water-adjacent; ramp lights (GLOWSTONE candidates every 9 samples) light the way.
  `SwampChunkGenerator` flow: terrain fill + water post-processing -> own/shared `RiverCarver` `BankStyle.SWAMP`
  (mud/clay/gravel/rooted dirt/mossy banks, no sand) -> cave lights -> ramp slabs -> lily pads 8.5% + submerged
  seagrass in depth>=2 (after rivers). Standalone river density 0.45; spawn origin scans for dry island.
  Features: `SwampTreeFeature` (codec `swamp_tree`, placed count 3, heightmap OCEAN_FLOOR_WG): young 14% /
  umbrella 67% / giant 2x2 17% / colossal 2%; dark oak logs with optional one-block crooked step, lumpy rounded
  umbrella canopy from persistent dark oak leaves (main lobe + 1-4 overlapping lobes), hanging IRON_CHAIN with
  OCHRE_FROGLIGHT (68%) / SHROOMLIGHT (22%) / PEARLESCENT_FROGLIGHT (10%) bulbs, buttress roots on thick trunks,
  root crystals on the colossal variant. `SwampMushroomFeature` (codec `swamp_mushroom`, placed count 2): 64%
  teal WARPED_STEM + WARPED_WART_BLOCK cap with glowing SEA_LANTERN spots, else MUSHROOM_STEM +
  RED_MUSHROOM_BLOCK cap; stem height 3..5, cap radius 2.1..3.5, caps only fill air. `SwampBushFeature` (codec
  `swamp_bush`, placed count 4): persistent azalea/flowering-azalea dome + sparse MOSS_CARPET skirt. Biome
  `biome/swamp.json`: `minecraft:music.overworld.swamp`, frog/bogged/slime spawns, teal `water_color` #2a9db5,
  fog #93b6a8, sky #9ec3d4, grass #4a7d5e, foliage #3d7a5c, no carvers, ores + glow_lichen + swamp features +
  vanilla flower_swamp / patch_tall_grass_2 / patch_large_fern / brown_mushroom_swamp / red_mushroom_swamp /
  patch_firefly_bush_near_water. IMPORTANT: shared vanilla placed features must keep the same relative order across
  all biomes or chunk feature sorting throws "Feature order cycle found" (swamp had large_fern before tall_grass
  vs tundra; fixed to flower -> patch_tall_grass_2 -> patch_large_fern -> mushrooms -> firefly bush).
  Preset `world_preset/swamp.json`, lang `generator/biome.sonariaworld.swamp`, `normal.json` order `all_biomes`,
  `plains`, `extinct_volcano`, `swamp`, `tundra`, `redwoods`, `layered_plateau_desert`, `arch_desert`, then vanilla. Command
  `/sonaria worldgen swamp [cellRadius]` teleports above nearest valid crystal landmark (`nearestCrystal`, default
  12 crystal cells) else nearest dry swamp island (`nearestDrySpot`, combined requires weight>0.3).
  Combined: `SwampChunkGenerator(..., borderGrid=512, applyRivers=false)` routed by `CombinedSonariaChunkGenerator`
  before layered/arch fallback; `CombinedTerrainHeight` uses third weight `w[2]` (Redwoods/Tundra remain linear)
  with boosted `ws = 1 - (1 - w[2])^8` to lift the swamp plateau to water-ready height across most of the
  low-frequency swamp region; `SwampField.planColumn` sets `wetCapable = sw > 0.35 && base >= WATER_Y + 2.15`,
  water when `wetCapable && wf >= 0.43`; dry wet-capable land clamps >=81 so water stays contained; border rim is a
  smooth hill slope (max slope ~2.0, 99% <0.5 blocks/block). Combined river field uses swamp terrain and density
  0.45 with `BankStyle.SWAMP`; surface override includes swamp; crystals/nodes/ramps gated by swamp weight and
  `withinBorderClearance`. Probe `CombinedSwampProbe` across seeds: border/normal leaks 0; combined swamp chunks
  ~18-23% water. Preview tools in archpreview: `SwampMapPreview`, `SwampSceneRender` (terrain + simulated
  trees/mushrooms/bushes + voxel render), `SwampProbe` (water/cave seal validation), `SwampCaveSlice`,
  `SwampRampProbe`, `SwampRampBlocksProbe` (block-column ramp steps), `CombinedSwampProbe`, `FindSwamp`,
  `SwampSlopeProbe`, `CrystalProbe`, `ShoreExitProbe` (water-level exits/dist-to-exit stats), `CrystalPaletteProbe`
  (crystal material mix counts). Combined swamp test centre for the 7-biome climate layout: `(-896,912)`
  (`CombinedSwampProbe 16 -896 912 320`: 0 leaks, swampChunks=1108, water 8.7% inside swamp chunks); older
  `(-180,600)`/`(-180,204)` results were the 6/5-biome layouts. Current sorted indices:
  `arch_desert=0, extinct_volcano=1, layered_plateau_desert=2, plains=3, redwoods=4, swamp=5, tundra=6`.
- Extinct Volcano biome `sonariaworld:extinct_volcano` (preset `sonariaworld:extinct_volcano`, generator codec
  `extinct_volcano`, `VolcanoField`/`VolcanoChunkGenerator`, biome JSON + `normal.json` after `all_biomes`): inactive
  volcano, vanilla blocks only, no terracotta; dark lowland (base `73.4 + 5.6 macro + 2.8 medium + 1.1 detail`) with
  varied spires (3 kinds `SPIRE_NEEDLE` sharp jagged, `SPIRE_PILLAR` smooth thick rounded 2-5 radius, `SPIRE_BLADE`
  narrow tilted fin, 4 per-site family distributions picked by `spireFamily = rng.nextInt(4)`: dense rim needle crown,
  sparse giants, two-sector clusters, mixed spread; flank/rim groups 11..29 spires; lowland `SPIRE_CELL=30` chance
  .68 also mixes all 3 kinds), small elongated narrow 4-6-peak `RidgeSite`s (`RIDGE_CELL=124`, chance .66, halfLen
  20..46, halfWid 2.3..4.5, height 20..40; connected wall `0.26+0.74*crest`, `pow(1-d,1.45)` towers, 1.58
  cross-section, jag noise), cooled-magma `FlowSite` ribbons (`FLOW_CELL=96`, chance .42, length 32..68, 17 samples,
  width 1.7..2.9, height 1.3..2.6, crust crests patchy MAGMA), small ponds (`POND_CELL=56`, chance .50) and large
  terraced blackstone/basalt cones (`VOLCANO_CELL=380`, chance .86 standalone / **0.46 combined** to avoid a
  continuous cone field, radius 84..110, height 64..92, 6 terraces, craterR .19-.24, rimW .05-.08, closed crater lava
  lake at `lavaY = baseY+height-craterDepth*0.55`). No surface lava; MAGMA only as embedded crack/flow blocks.
  Each cone is hollow under the crater seal: `hollowR .62-.70`, roofShellNoise 8..9 blocks, single continuous base
  floor `interiorBase = baseY+floor(height*.09)` (old 1-block tiers removed). Interior terrain = 2 curved `InteriorArc`
  terraces per site (one or two 3-4 block steps, organic radial/angular boundaries, 2-stage radial ramp: floor ->
  lower shelf height over `[rampTStart, innerT]`, stays flush across the inner shelf to `tMid`, then climbs to top
  height inside the outer shelf and lands flat; ramp angles keep clear of entrances) + 3-4 single-terrace
  `InteriorMound`s per site (organic elliptical, step **3 or 4 blocks**; two-tier mounds removed because their lower
  shelf had no room for a gentle separate ramp) each with a 2-3 block wide half-slab ramp (`rampHalfWidth .85..1.15`,
  `plateauU` solved so corridor fits top terrace, `rampStartU = plateauU + max(4, 2.2*(rise)+2)`, foot base = min
  floor). Ramp heights are absolute/interpolated half-blocks (`ColumnPlan.rampSlab`; generator places bottom
  blackstone/polished/tuff slabs). Mounds/arcs avoid entrances, pools, other structures and keep inside
  `hollowR*0.90`; interior spires/trees/stalactites skip ramp corridors
  (`inInteriorRampCorridor`/`nearInteriorRampCorridor`; tree validation still skips a spot if its bent trunk hits
  higher terrace terrain). `VolcanoRampWalkProbe` seed16 6 sites: 61..96 slab columns, 83..131 corridor adjacent
  pairs, **0 bad pairs maxStep 0.50**; `VolcanoWalkReachProbe` flood-fill: 99.9%+ elevated terrace columns reachable
  from base (at most 1-2 isolated single-cell edge quantization bumps on some sites, none blocking a ramp). Shallow
  pools (poolNoise>=.27, depth 1-2) suppressed under crater, near tunnels and on terraces/ramps; 8-13 interior spires
  (3..10, off ramp corridors, clamped below ceiling); calcite (0-2) + pointed_dripstone (1-3) stalactites off ramps;
  34-49 `GlowSpot`s/site + tunnel samples placed as 3x3 glowstone ceiling vents; 4-6 dark interior trees on real soil
  (tries 170, off ramps); 1-2 entrance tunnels (25 samples, gentle slab-stepped floor). `decorateSurface` scatters
  deterministic dark rock piles/boulders (1-3 high, paired neighbor rocks), basalt stubs 2-4, magma outcrops 1-2,
  obsidian shards 1-2, pebbles and dead bushes (7.5% of columns in volcano chunks; 5.5% in border-mode foreign chunks
  near volcano hints; never blocks tunnels/hollow openings). Biome JSON uses basalt deltas music, white ash particles,
  dark colors, identical ore sequence + only `glow_lichen` in stage 9 (cycle-safe). Command
  `/sonaria worldgen volcano [cellRadius]` (default 8, borderGrid chosen from generator type) picks `nearestVolcano`
  and teleports to entrance mouth. Combined: 4th weight `out[3]`, 6 sorted indices (volcano=1, layered=2), and
  `BiomeBorderField` places the volcano climate centre at radius `0.66` (others 0.58) so its biome share drops to
  ~10.2% globally (~14.7% near origin; plateau gains to ~18-20%) instead of 15.85% (~20.5% near origin). In 33x33
  volcano cells around origin seed16: 64 accepted combined sites (5.9%) vs 180 before (old 0.86 chance / old biome
  share; stronger jagged full-biome noise shifts a few border cell centres into the union). `CombinedTerrainHeight`
  uses `eff=max(wv, coreMask)` with `wv=1-(1-w[3])^6`; **smaller organic core mask** (2026-12-29): `coreMaskAt` is 1
  only inside the actual polar cone footprint `localD<=1.0` plus narrow entrance-tunnel strips, then fades over only
  `CORE_FADE_BLOCKS=14` real blocks outside the outline (no 1.30r+8 full circle / 1.65r+16 ring). Seed16 site
  `(-929,-917)` r98: fullMask columns 37202 vs old circle 57311 (0.65x), any-mask 49408 vs old outer 98645 (0.50x).
  `RidgeSite.maskAt` shrunk to ellipse `halfLen+3`/`halfWid+3` fade to q=1.35 (was +6/+7, q=1.45). Chunk routing
  uses real features: `siteCoreIntersects` checks cone outline (coarse 5x5 + exact refine near edge), actual tunnel
  floorAir cells, flow grids and flank-spire footprint circles; `ridgeCoreIntersects` tests actual rotated ridge
  rectangle (`ridgeAt`) with coarse/exact refine. Public static helpers: `combinedSiteCoreIntersects`,
  `combinedRidgeCoreIntersects`, `combinedCoreIntersects` (OR). Chunk priority: volcano site core > Tundra ridge >
  plateau footprint > volcano ridge core > low-biome. Sites accepted when centre in low-frequency OR full jagged
  `extinct_volcano`; `VolcanoChunkGenerator.decorateSurface` on core-routed foreign low-biome chunks restricts decor
  to `coreMask>0.02` columns (`volcanoHint` mask in non-border mode) so no volcanic boulders scatter across neighbor
  terrain. Surface override skips core columns (mask>=.99) and non-volcano mixed chunks near volcano patches get
  `volcanoHint` borderMode decor. **Stronger border noise:** `BiomeBorderField` full-climate octaves 5..9 weights
  raised from .016/.009/.006/.0024/.0010 to **.030/.024/.018/.010/.004** (FREQ 1/17,1/8,1/4,1/2.2,1/1.3; low
  4-octave weights and `lowSpecialWeights` terrain blending unchanged); seed16 smooth-vs-quart mismatch rises from
  ~0.67% to **1.40%**; with 7 biomes (Plains added) shares are arch 18.91%, extinct_volcano 7.83%, layered 16.98%,
  plains 13.00%, redwoods 14.78%, swamp 14.02%, tundra 14.47%; border map visibly ragged with bays/fingers. Lowland spires un-gated; ridges accepted by
  low/full biome and masked/routed; flows/ponds need volcano low-biome centre; site flank spires/flows stay in routed
  core. Seed16 combined nearest site `(-929,-917)` (r98): `VolcanoHollowProbe` all hull samples intact missing=0,
  `VolcanoEntranceProbe` 1/1 open blocked=0 maxStep 0.5, `VolcanoProbe` centered there half170: lava=258, water=1219
  (interior=1113), hollow=11.2%, spires=1.0%, all leaks 0, extras slabs=167 stalactites=40 glowSpots=42; standalone
  site `(176,176)` half170: lava=311, water=1413 (interior=1089), hollow=11.7%, spires=1.1%, all leaks 0, slabs=24,
  stalactites=38, glowSpots=42. `CombinedSwampProbe 16 -896 912 320`: 0 leaks, swampChunks=1108, water 8.7%.
  Temp tools: `VolcanoMapPreview`, `VolcanoVoxelRender`, `VolcanoSlice`, `VolcanoProbe`, `VolcanoEntranceProbe`,
  `VolcanoHollowProbe`, `VolcanoRampWalkProbe`, `VolcanoWalkReachProbe`, `VolcanoArcWalkProbe`, `VolcanoCombinedSites`,
  `VolcanoWeightStats`, `VolcanoFeatureStats`, `VolcanoCoverageStats`, `VolcanoRouteProbe`, `VolcanoBlockSamples`,
  `VolcanoTreeProbe`, `TreeSmokeFind`, `SpireVarietyProbe`, `VolcanoDecorSampleProbe`, `VolcanoInspect`,
  `VolcanoCoreShapeProbe`, `CombinedPlateauProbe`, `PlateauRouteCoverageProbe`, `PlateauConflictProbe`,
  `PlateauRejectProbe`, `BiomeDistributionProbe`, `PlateauSmokeInfo`. Smoke-tested dedicated server standalone
  `sonariaworld\:extinct_volcano` and combined `sonariaworld\:all_biomes` (seed16): combined forceloaded site
  `(-929,-917)` assertions all `PROBE_OK` for lava `(-939,145,-919)`, hollow air `(-1003,96,-925)`, interior water
  `(-1003,79,-916)`, calcite `(-895,145,-902)` / dripstone `(-895,144,-902)`, glowstone `(-933,135,-921)`, mangrove wood
  `(-963,80,-940)`, entrance slabs `tuff_slab` `(-1034,76,-940)` / `polished_blackstone_slab` `(-1034,76,-939)`,
  ramp slab `blackstone_slab` `(-950,82,-925)`, decor `basalt` `(-1009,91,-964)`; with 7 biomes combined plateau
  assertions are `red_sandstone` at `(229,84,-257)`, `smooth_sandstone` at `(228,84,-267)`, and foreign-routed
  chunk `(2,-28)` `red_sandstone` at `(32,119,-439)` (all `PROBE_OK`). Standalone site `(176,176)` assertions all `PROBE_OK`: lava `(166,129,173)`, air
  `(107,89,184)`, water `(117,77,199)`, calcite `(178,117,181)`, dripstone `(178,113,181)`, glowstone `(194,120,209)`,
  mangrove log `(196,78,170)`, entrance slabs `(254,77,190/191)`, ramp slab `(136,78,172)` `polished_blackstone_slab`,
  decor `(96,84,129)` blackstone, spire `(56,78,89)` deepslate. Worlds/eula removed, `run/server.properties` restored.
  Full details: docs/WORLDGEN.md section 19.

- Shared hydrology `RiverField`/`RiverCarver` is feature-based, not one endless contour: lakes on
  `LAKE_CELL=160` chance 0.36*density (32% medium radius 8..13, 38% elongated radius 18..32 aspect 0.32..0.52, 30% big
  radius 15..24; one flat water level per lake from median rim terrain -1; lake islands); finite meandering rivers on
  `RIVER_CELL=384` chance 0.64*density (fewer but much longer: 180..340 blocks, ~25 arc-uniform vertices;
  multi-octave sinusoidal heading meander + drift resampled evenly; width half-width base 1.7..6.0 modulated strongly
  along course by an 81-point 3-scale profile `0.38+0.58v1+0.36v2+0.24v3` (~0.38..1.56x, wavelengths ~31/12/6.5)
  + downstream trend + 0.75..1 end fade; `RIVER_BASIN_CHANCE=0.50` swell into a 30..80 block lake-like basin,
  +5.5..17 half-width up to ~50 blocks across, skewed noisy lobes, flattened water plane;
  `RIVER_BRANCH_CHANCE=0.45` Y-branches (19 samples, 48..150 blocks, 50..72% width, starts at fork water level,
  slopes to terrain over 35%; query margin 180);
  **organic center-deep beds:** river channels are shallow at the banks (`shallow=1.05+0.10*hw+0.65*riffle`) and much
  deeper in a wandering central trough (`deep=shallow+(1.8+0.42*hw+widthBonus)*(0.78+0.30*poolNoise)+0.9*riffle+
  0.75*detail+0.55*fineNoise`), weighted by `crossProfile=(1-|signedAcross-troughShift|/1.05)^1.55 *
  (1-acrossNorm^2.4)` where `troughShift` wanders ~±0.3 across the channel (16/29-block noises, pool noise 45-block,
  detail/fine 8/4-block); depth `= floor(2 + 12.5*(1-exp(-(raw-1)/8.5)))`, clamped 2..12. Lake beds use the same
  soft-capped 2..12 depth with warped radial profile `(1-clamp(sd+0.35*warp))^0.9` times pool/ripple/fine noise so
  centers are deep and irregular; river bounds `minY=minS-16`. Islands only where hw>=3.6; water surface follows
  smoothed local terrain minus 0.85..2.2 offset); lake outlets chance 0.42*density (52..110 blocks, varied width,
  start at flat lake level and blend smoothly to terrain-based river level over ~58% of outlet length (lake-river
  connections; transitions in narrow channel). `RiverField(seed, TerrainHeight, Density)` gets density 1.0 in
  Redwoods and 0.25 in desert regions of
  combined world, terrain = Redwoods base in forest / Arch base in desert; RiverField instances cached per seed in
  generators. River water profiles are slope-capped (0.85 blocks/block) so adjacent water columns differ <=1 water
  level; `RiverCarver` builds a 20x20 sample grid (margin 2) and pre-bakes height transitions without fluid updates:
  source-adjacent air at the same Y above lower water becomes flowing block `LEVEL=1` (one higher source) or a
  source block (>=2 higher sources, iterative bootstrap for corner variants); banks are raised to at least the
  highest nearby water level within 5x5 so lip water never hangs over land. `RiverCarver` cuts/fills smooth banks
  (tapered `bankExtra`), forest/desert surfaces; forest beds/shorelines are gravel/clay/dirt/coarse-dirt/moss/podzol
  dominated with no mud and only 2-8% sand/2-12% clay (Redwoods pond shores also use soil, not mud) so forest water
  edges no longer look noisy/white/dark, desert keeps sand/sandstone; sparse low natural
  land-bridge/causeway decks flush with banks (`waterY` layer, superellipse across river, only air/water replaced,
  local ground/bank mix: grass/moss/podzol/coarse dirt/gravel/dirt/some mossy cobble+stone in forest, sand/red
  sand/sandstone/smooth sandstone/gravel/stone in desert) per standalone river (chance 0.14, narrow flat stretches).
  Standalone desert presets stay river-free. `RiverCarver` is overhang/support-aware: CHANNEL/ISLAND bed columns
  scan downward from just below the bed/island for the highest real solid support and fill any gap continuously
  (never relying on highest solid far above in a shelf); BANK checks support below `targetTop-1`, lowers the bank
  surface to the grounded floor when a void gap is deep (>3), otherwise fills small gaps, and clears everything
  above before placing the top block. This prevents single floating dirt/stone/snow blocks when a lake/river cuts
  through mountain overhangs, shelves or cave columns in any biome. Darkness fix: Redwoods mountain cave ceilings embed sparse SHROOMLIGHT;
  Arch formation overhangs/cup caves and Layered rim tunnels embed sparse GLOWSTONE (hash ~1.4-1.5%, requires >=2
  solid roof blocks, only replaces ceiling rock under air).
- Combined biome layout is vanilla-like climate-space, not a grid: `BiomeBorderField` uses nine climate-noise
  octaves (`FREQ1=1/680`, `FREQ2=1/230`, `FREQ3=1/64`, `FREQ4=1/34`, `FREQ5=1/17`, `FREQ6=1/8`, `FREQ7=1/4`,
  `FREQ8=1/2.2`, `FREQ9=1/1.3`, weights 0.5962176/0.2318624/0.11292/0.028 + boosted fine octaves 0.030/0.024/0.018/0.010/0.004;
  broad 230/680 regions, 64/34-block ragged lobes and multi-scale 17/8/4/2.2/1.3-block fine
  notches/hooks/tendrils along the edge; low-frequency blend weights still use only the first four octaves);
  each loaded mod biome gets a centre on a radius-0.58 circle and the nearest
  centre wins; quart cells sample their centre while surface materials use the same climate contour continuously at
  block resolution (`biomeAtBlockSmooth`) so ground-colour borders are smooth 1-block organic edges, not 4x4 stairs.
  Border distance =
  (d2-d1)/(2|centres|) climate margin divided by analytic climate gradient, floored by the low-frequency gradient so
  high-frequency jagged jitter cannot overestimate border distance. Combined border corridors: Arch
  formations 12/oases reach+24, Layered plateaus 32, Redwoods ponds/mountains ~32, Tundra ridges/ponds clearance via
  withinBorderClearance. Terrain height is a single global combined field independent of chunk delegate:
  `BiomeBorderField.lowSpecialWeights` uses only low-frequency climate (680/230/64/34) margin with flat 0.045 and
  blend 0.12, returning Redwoods/Tundra/Swamp/Volcano/Plains weights (`out[0..4]`; `out[4]` only when the array
  length is >=5, other callers pass `double[4]` and are unaffected); `CombinedTerrainHeight.height` =
  `arch + (rawRedwoods-arch)*wRed + (rawTundra-arch)*wTun + (rawSwamp-arch)*ws + (rawVolcano-arch)*eff +
  (rawPlains-arch)*w[4]` (Plains linear) where
  `ws = 1 - (1 - wSwamp)^8` for Swamp, `wv = 1 - (1 - wVolcano)^6`, `coreMask =
  VolcanoField.combinedCoreMask(seed,x,z)` (raw-height dense core around accepted combined volcano sites + ridge
  masks, fade rings outside), `eff = max(wv, coreMask)` and `rawVolcano` comes from
  `VolcanoField.combinedRawHeight` (combined-accepted sites/ridges only); `rawPlains` from
  `PlainsField.rawCombinedHeight`. Used by
  ArchDesertField/RedwoodsField/TundraField/SwampField/VolcanoField/PlainsField
  when borderGrid>0 (cached raw samplers), and Combined chunk delegate path uses `biomePathAtLow` (low-freq biome).
  This removes jagged-border height churn/cliffs no matter which actual biomes fall in a chunk.
  **Tundra ridge delegate priority (root-cause fix for sliced mountains):** `CombinedSonariaChunkGenerator.useTundraDelegate(seed, chunkMinX, chunkMinZ, lowBiomePath)`
  returns true if chunk-center low biome is Tundra OR the chunk bbox intersects a Tundra ridge bbox AND a 5x5 sample
  of the chunk has `lowSpecialWeights` Tundra weight >0; it is checked BEFORE layered/redwoods/arch routing in both
  `buildTerrain` and `getBaseColumn` (latter resolves the same cached chunk-level decision). Previously redwoods
  chunks were excluded from the ridge check (`!tundra && !redwoods`) and `getBaseColumn` checked layered/redwoods
  before ridges, slicing mountains along chunk walls. **Border fade:** `TundraField.ridgeBorderFade(x,z)` returns the
  smooth `lowSpecialWeights(...)[1]` Tundra weight directly; `LayeredRidge.topBlockY/containsBlock(x,y,z,fade,ground)`
  blend dome and shelves toward local `ridgeGround` height and scale shelf thickness by fade. Thus mountains
  gradually sink into the ground over the smooth low-frequency border blend zone and leave zero rock/snow/decor
  outside. (Never use noisy `borderDistanceWarped`/`biomeIndexAt` per column for fade: that produced thin spike
  columns/checkerboard holes in the forest at borders.) Foreign chunks mostly stay local delegates, so Redwoods
  vegetation/flowers/ponds/rivers and desert decor remain intact. Tundra ponds in ridge-routed chunks outside smooth
  Tundra biome are suppressed. Any future border-straddling feature must follow this same helper + smooth fade rule.
  `CombinedSonariaChunkGenerator.applyBorderSurfaceOverride`
  fills mixed-chunk columns from the exact terrain-material formulas of the smooth local biome's cached field
  (`RedwoodsField`/`ArchDesertField`/`TundraField`/`SwampField`/`VolcanoField`/`PlainsField`, top 6 layers, no hash sand palette); runs after
  `RiverCarver` so banks match the local biome. There is **no** material-only border dithering: every patch is a
  real biome patch with its own vegetation/features (no bare featureless islands); border shape comes from the
  ragged climate contour, not chunk edges. Continuous quart biome lookup drives grass tint/features. Commands
  `/sonaria worldgen redwood|redwoodpond|tundra|swamp|volcano|plains [cellRadius]` teleport to mountain/pond/tundra ridge/
  swamp crystal/extinct volcano entrance/plains formation view. Water banks use `shoreY = waterY` (river/lake carver) and pond/oasis bank minima `waterLevel` so shores
  are often flush with water surface; `RiverCarver.bankFillBlock` uses scattered hash inclusions, not a periodic
  modulo checkerboard. Combined routing includes `redwoods` -> `RedwoodsChunkGenerator(..., borderGrid=512,
  applyRivers=false)`, `tundra` -> `TundraChunkGenerator(..., borderGrid=512, applyRivers=false)`, `swamp` ->
  `SwampChunkGenerator(..., borderGrid=512, applyRivers=false)`, and `extinct_volcano` ->
  `VolcanoChunkGenerator(..., borderGrid=512)`; shared `RiverCarver` now **runs on volcano chunks too** with a
  `ColumnProtector` guarding columns where `VolcanoField.combinedCoreMask > 0` (cone/hollow/ridge/tunnel): protected
  columns are never carved/water-filled, and a solid bank lip is raised only if adjacent lake/channel water would
  otherwise spill into them; height-transition states, riparian plants and bridges skip protected columns. This keeps
  shared lakes/rivers continuous across volcano-delegated chunk borders without breaching the lava seal or hollow
  cavity (combined smoke re-checked lava/hollow/interior water). `RiverCarver.protectColumn` now also skips filling
  any protected column that already holds water/lava above its solid top (`highest > solidTop`), so protected
  Plains pond/spring water is never plugged by a containment lip while land columns still get one. `Plains` chunks
  route via `CombinedSonariaChunkGenerator` to `PlainsChunkGenerator(..., borderGrid=512, applyRivers=false)`
  (delegatePath "plains"), use shared `RiverCarver` `BankStyle.FOREST` with `PlainsField.protectedColumn`, shared
  river density 0.55 inside plains, and the surface override (no random decor pass); `getBaseColumn` mirrors the
  routing. `ArchDesertField.oasesNear` now filters oases near
  combined biome borders (`borderGrid>0`, `nearBorder(reach+OASIS_BORDER_CLEARANCE)`) just like Layered lowland did,
  so both Arch and Layered fields omit the same border-crossing oases and no delegate (volcano/redwoods/tundra/swamp)
  cuts an oasis lake at a chunk edge. Volcano shared-river density stays 0 (no new lake centers inside volcano biome,
  but neighboring lakes/rivers now flow continuously into its lowland);
  Layered Plateau chunks (including chunks routed by `LayeredPlateauField.intersectsFootprint` because they
  intersect accepted plateau lobes/tunnels) use `LayeredPlateauChunkGenerator(..., borderGrid=512, cached field per
  seed)`, with priority volcano site core > tundra ridge > plateau footprint > volcano ridge core > plains feature
  footprint > low-biome route;
  `normal.json` preset order: `all_biomes`, `plains`, `extinct_volcano`, `swamp`, `tundra`, `redwoods`,
  `layered_plateau_desert`, `arch_desert`, then vanilla.
- Plains biome `sonariaworld:plains` (preset `sonariaworld:plains`, generator codec `plains`, `PlainsField`/
  `PlainsChunkGenerator`; `world_preset/plains.json`, `biome/plains.json`, `feature`+`placed_feature/plains_tree.json`,
  `PlainsTreeFeature` codec `plains_tree`, `WorldgenRegistry` `CHUNK_GENERATORS`+`FEATURE_TYPES`, lang keys,
  `normal.json` after `all_biomes`): open, easy-to-run lush meadow with internal low-frequency `ruggedness` family
  (base `69.4 + amp*(...)`, amp `1.25..8.45`, domain warp 26). Surface palette is deliberately green/soil only:
  seed16 ±700 plain-ground top ~52% grass, 21% moss, 16% podzol, 10% coarse dirt; NO bare stone/gravel/basalt
  fields on open meadow (rock surfaces only on formations; strata stone/deepslate/tuff/andesite/granite visible on
  cliffs/windows). `POND_CELL=112` chance .64, radius 4.2..16, aspect .76..1.18, lobed ellipse, water=min rim-1
  depth 2..4, sand/clay/gravel/mud bed + shallow sand shore clamped >= waterY. `SPRING_CELL=176` chance .26:
  small rounded rock-spring knoll (NOT a flat mesa): moundR 6.5..9.5, topY base+4..5 (maxFoot+2, pool+3), small top
  basin (`basinR=0.22..0.30*moundR`, floor 2 deep, water at topY), rounded dome profile
  `0.65t+0.35*smoothstep(t)` with only `ms<=0.54*moundR` cap clamped >=topY, groove channel along fall dir to
  `dropStart=0.86R`, 2-block fall slot to `dropStart+2.0`, flanking ribs from `0.28R` to dropEnd at >=topY, plunge
  pool radius 4.0..5.4 at `R+0.72*poolR`; pool water takes precedence over mound rock where they touch
  (`inPoolFoot && poolS<1.0` -> no rock); probe sideLeaks 0 and 0 surface air neighbours. Random per-column surface
  decor/boulders/basalt stubs were REMOVED (`decorateSurface` deleted): the old 4.5% scatter read as weird debris /
  rock gardens and blocked running. Basalt intent: it was meant as a dark volcanic rock accent from the reference
  images, but per-column stubs looked like random posts; since the rework basalt only exists as a rare deep stratum
  inside rock formations (`rockMaterial`), never on the open meadow. Normal formations: `FORMATION_CELL=132`
  chance .42, scale `(0.84..1.18)*(0.86+0.32*rug)`, 4 types (pillar cluster, mesa tables, twin-pillar arch cluster,
  totem fin) built from `PRIM_CYL`/`PRIM_DISC`/`PRIM_BLOB`, smooth-unioned via 2-block interval merge, domain warp
  1.4..2.3 + 3/5-lobe radius + noise deformation, ellipsoid lobed cuts for oval windows (through/side) and shallow
  cave pockets; pond/spring overlap checks are global, and normal formations reject normal/mega overlaps. Primitives
  are deliberately NOT perfectly upright: `FormBuilder.cyl` returns a `Cyl` handle with a slight random lean (total
  sideways shift `(0.35..1.10)*min(3.4, height*0.085)`, ~1-3 blocks for tall pillars, tiny for boulders/short
  stubs); `appendFormationSpans` solves the tilted elliptical cylinder cross-section as a quadratic y-interval, and
  builders place caps/windows/arches/caves using `Cyl.xAt/zAt` so ornaments follow the leaned top. Blobs get a small
  random vertical shear (`tx/tz` ±0.16) and discs are rotated/tilted as before, avoiding clean vertical extrusion
  geometry.
  **Rare large massifs:** `MEGA_CELL=416` chance .34 (`megaFormationAt`, `nearestBigFormation`,
  `FormationSite.big=true`, types 4/5/6): type 4 colossal arch group (2 massive pillars spacing 18-25*scale + thick
  blob-chain arch, giant table caps up to r13, optional third pillar + lower arch, windows/caves), type 5 giant mesa
  (2-3 thick trunks with huge tilted caps/shelves, optional second shelves), type 6 rock tower (thick 40-54*scale
  tower with stacked oval windows, satellite column + arch, shelves/caps); scale ~0.96..1.14*(0.92+0.18rug), reach
  ~22..40, tops up to ~126 (+42..56 over ground); each adds 1-3 small rounded foot boulders. Seed16 nearest big
  `(157,-145)` type5 reach 30.5 top 107 standalone / 119 combined. Mega checks ponds/springs/higher routes + border
  ring; normal formations check `overlapsMegaFormation`. `PlainsChunkGenerator` marks water; standalone own
  RiverField/RiverCarver FOREST density 0.55 with `protectedColumn`; combined builds with borderGrid 512 /
  applyRivers=false, shared FOREST river + same protector, surface override; no decor pass. Combined
  `RiverCarver.protectColumn` skips columns with water/lava above solid top (never plugs ponds/springs). Trees:
  `placed_feature/plains_tree.json` count 2 + `rarity_filter` chance 2 (average ~1 tree/chunk, down from dense
  8/chunk) and `sonariaworld:redwood_bush` removed from `plains.json` vegetation stage (feature order still
  Tundra-compatible); `PlainsTreeFeature` 50% round blob/azalea-blend, 30% tall umbrella, 20% small round (base
  trunk fixed at validated origin column); persistent leaves only into air, max reach ~12. Command
  `/sonaria worldgen plains [cellRadius]` (default 12 formation cells) uses `nearestFormation`. Combined:
  `BiomeBorderField.plainsIndex`=3; `lowSpecialWeights` writes `out[4]` only if len>=5 (other callers double[4]);
  `CombinedTerrainHeight` adds `(PlainsField.rawCombinedHeight-arch)*w[4]`; chunk routing priority volcano site >
  tundra ridge > plateau footprint > volcano ridge > Plains feature footprint (`combinedFeatureIntersects` covers
  normal + mega + ponds + springs) > low-biome route; features accept centre in low OR full jagged plains; surface
  override includes Plains. Seed16 probes: standalone +/-4 cells 29 normal sites (types 2/5/9/13); +/-900 scan rockCols
  3894 / multiSpan 846 / maxRockTop 107 (+39) / pondCols 17932 / waterCols 24250 / tallWater 52; combined origin
  formations +/-6 cells 17 / ponds +/-12 45 / springs +/-5 3. Post-redesign probes: `PlainsBigRouteProbe` (mega around
  origin: 2 mega, 44 footprint chunks, 0 higher conflicts, 0 normal overlaps; around `(-8192,6144)`: 4 mega, 86
  chunks, 0 conflicts), `PlainsCheckProbe` seeds 16/12345 1.96M samples 0 protected misses + 0 surface leaks,
  `PlainsWaterProbe`/`PlainsSpringCross` 0 side leaks, `MegaChunkCheck` chunks `(9,-10)/(9,-9)` route to plains,
  `PlainsLocate`, `PlainsNoiseStats`, `PlainsSmokeFind2`. Dedicated-server smoke standalone + combined (seed16,
  pack_format 81; runServer with `-x createMinecraftArtifacts` when the dev client holds the patched jar) all
  PROBE_OK: normal formation top podzol `(17,100,-40)` / body stone `(17,95,-40)` / top grass `(19,100,-41)` /
  window air `(19,78,-40)`, pond `(47,67,48)` water / clay bed `(50,65,48)` / sand shore `(43,67,47)`, mega cap
  moss `(150,95,-138)` + overhang air `(150,80,-137)` (combined `(150,107,-138)` + `(150,92,-137)`), spring
  standalone top `(94,73,74)` / pool `(103,68,68)` / fall `(102,70,71)` (combined top `(94,74,74)` / pool
  `(103,66,68)` / fall `(102,71,71)`), safe ground palette grass `(-16,70,-80)`, moss `(-16,70,-54)`, podzol
  `(-11,71,46)`, coarse `(-1,70,53)`, placed tree oak/birch log `(120,71,40)`; combined regression volcano
  `(-929,-917)` + plateau `(229,84,-257)` red_sandstone, `(228,84,-267)` smooth_sandstone, `(32,119,-439)`
  foreign-route red_sandstone all PROBE_OK. Full details: docs/WORLDGEN.md section 20.
- Plains latest visual/hydrology pass (supersedes stale numbers above): `FORMATION_CELL=176`, chance .36, jitter
  +/-44, normal scale `(0.78..1.22)*(0.84+0.34*rug)`; builders scatter many more random primitives per structure
  (pillar cluster 3-7 columns + stubs/plinths/caps/shelves/arches/windows/caves/foot boulders; mesa 2-5 trunks;
  arch cluster 3-6 pillars + 1-3 arches; fin 1-3 fins). Mega scale `(1.03..1.35)*(0.94+0.16*rug)`: colossal arch
  2-4 main pillars + 3-6 satellites + 2-4 arches + 2-4 caps/shelves (~50-110 primitives), giant mesa 3-6 trunks +
  2-5 satellites + 1-2 bridges (~50-100), rock tower 1+optional twin + 3-6 satellites + 1-3 arches (~45-95); all
  relative positions/sizes/heights/angles come from seeded `Random`. `FormBuilder.randomBite`/`capBite` subtract
  random lobed ellipsoid chunks from column sides/rims (normal 1-4, mega 4-9 + rim bites) through the lobed `Cut`
  subtraction; `climbSteps` adds 3-6 spiral ~1-block-rise mossy shelves around columns for theoretical climbing.
  Seed16 nearest normal `(-98.6,-82.9)` type2 reach 34.6 top 93 standalone/104 combined; nearest big `(157,-145)`
  type5 reach 39.1 top 112/124; type4 `(-688,1022)` reach 58.8 top 137; type6 `(1082,-997)` reach 44.6 top 136.
  Global hydrology smoothing: `RiverCarver` BANK low shore now blends from a 1-block lip (`shoreY+1`) down to
  natural `solidTop` by `factor` instead of raising `shoreY+factor*1.5` (which made flat dirt shelves with outer
  cliffs); `maxNearWaterY` lip fades by `1-factor`; `RiverField` adaptive bank width
  `localBank=max(base,min(30,|terrainH-waterY|*1.6+2))` for lakes and rivers, lake `outerReach` includes max bank,
  river pad `maxW*2.4+40`, lakes with rim relief >26 rejected (no pits in steep slopes). Updated probe stats:
  `PlainsProbe` +/-4 cells 19 normal sites (types 1/7/5/6); +/-900 rockCols2469/multiSpan712/maxRockTop111(+44)/
  pondCols17932/waterCols24250/tallWater52; combined origin formations +/-6 cells 7 / ponds 45 / springs 3;
  `PlainsRouteProbe` 14/257, 8/132, 26/419 footprint chunks + 449 pond chunks 0 conflicts, 19600 queries ~23ms;
  `PlainsBigRouteProbe` origin 2 mega/65 chunks, `(-8192,6144)` 2 mega/75 chunks, 0 conflicts. Smoke standalone +
  combined all PROBE_OK with new coords: standalone normal `(-114,88,-88)` podzol / body deepslate `(-114,85,-88)`
  / grass `(-111,91,-88)` / window air `(-114,74,-87)`; big cap moss `(137,108,-135)` / grass `(137,108,-136)` /
  overhang `(141,99,-127)`; combined normal `(-116,83,-85)` podzol / andesite `(-116,80,-85)` / grass
  `(-116,84,-83)` / window air `(-114,85,-87)`; combined big cap moss `(137,120,-135)` / grass `(137,120,-136)` /
  overhang `(141,111,-127)`; ponds/springs/tree/volcano/plateau regression all still PASS. Probes: `LakeBankCheck`,
  `LakeBankProbe`, `LakeDebug`.
- Plains discoverability/density pass (latest, supersedes counts above): normal formations `FORMATION_CELL=152`,
  chance 0.55, jitter `+/-40`, up to 4 centre attempts per cell (coarse pond/spring/mega/route precheck, exact
  post-build checks). Megas `MEGA_CELL=360`, chance 0.55, jitter `+/-84`, up to 14 centre attempts per cell;
  dimensions raised again (colossal arch spacing 17..28*scale, pillar r 4.0..6.6*scale, heights 36..50/30..44,
  caps r<=19; giant mesa 3-6 trunks spread 13..28*scale, r 3.2..5.8*scale, heights 27..50, caps r<=19; rock tower
  r 5.4..8.4*scale, height 42..60, twin r 4.3..6.7*scale, caps r<=17.5). Seed16 nearest normal standalone
  `(110.7,-70.7)` type0 reach 21.5 top 91 (combined `(38.7,225.3)` type2 reach 27.2 top 86); standalone nearest
  big type4 `(98.5,169.3)` reach 50.1 top 125 (type6 `(-135.6,-121.7)` reach 37.9 top 134; type5 `(468,491)`
  reach 60.5 top 129); combined nearest big type5 `(137,143)` reach 39.7 top 118 (type6 `(-135,-121)` reach 37.9
  top 136). Near-origin 17x17 mega cells: 100 standalone accepted (was 35), 10 combined; `PlainsProbe` standalone
  `+/-4` cells 37 normal sites types 7/8/14/8; scan rockCols 7363 / multiSpan 2684 / maxRockTop 141 (+73); combined
  origin formations `+/-6` 15 / ponds 45 / springs 3. `PlainsRouteProbe`: 24/454, 13/195, 45/894 footprint chunks
  + 449 pond chunks, 0 conflicts, 19600 chunks in 21 ms. `PlainsBigRouteProbe`: origin 5 mega / 184 chunks /
  0 conflicts, `(5712,-3792)` 2 mega / 86 chunks, `(-8192,6144)` 9 mega / 383 chunks, 0 conflicts/overlaps.
  Command `/sonaria worldgen plainsbig [cellRadius]` (default 10 mega cells = 3600 blocks) teleports to nearest
  large massif; `plains` still targets nearest normal formation. Smoke standalone + combined all `PROBE_OK`:
  standalone normal `(101,79,-73)` grass / window air `(103,76,-74)`, big caps `(73,121,167)` grass /
  `(74,121,165)` moss / overhang `(79,94,175)` air, pond `(47,67,48)` / `(50,65,48)` / `(43,67,47)`, spring
  `(94,73,74)` / `(103,68,68)` / `(102,70,71)`, ground palette same, tree `(120,71,40)`; combined normal
  `(23,77,218)` grass / window `(23,73,217)` air, big cap `(112,107,138)` grass / overhang `(117,93,134)` air,
  pond/spring/tree same, volcano + plateau regression unchanged and all `PROBE_OK`. Details: docs/WORLDGEN.md 20.2.
- **Mountains biome** (`sonariaworld:mountains`, `MountainsField` + `MountainsChunkGenerator`, preset/lang/biome JSON):
  alpine meadow foothills (`rawBaseHeight` ~74 + ruggedness) with primitive-sculpted massifs/crags via shared
  package-private `PrimitiveSculpt` (leaning beveled/truncated `cyl`, wide-base `cone`, tilted lobed `disc`, lobed
  `blob`, smooth-union merging, domain warp, lobed negative `Cut`s; per-span `sideTop` flag marks steep cone flanks /
  ellipsoid sides / cut floors so snow/grass only cover flat caps/ledges, not steep faces). `MASSIF_CELL=300` chance
  .74, 8 attempts, jitter +/-52; `CRAG_CELL=144` chance .52, 4 attempts, jitter +/-36; `MAX_MASSIF_REACH=150` (observed
  137), `MAX_CRAG_REACH=56` (observed 37). 4 massif archetypes: citadel (5-8 columns + cone core/side cores + skirt +
  table shoulders + arches + outward ring loops + stacked balconies + windows/caves/bites + climb spirals), ridge (6-9
  columns along curved spine + core cones + saddle blobs + arcs/rings/terraces), dome (stacked ellipsoid tiers + peak
  cone + buttresses + terraces), ringCrown (4-6 columns + cone core + 3-4 big outward ring loops). 3 crag archetypes.
  Material ids 19 (stone/deepslate/tuff/andesite/granite/cobble/mossy/gravel/clay/dirt/coarse/rooted/grass/moss/podzol/
  snow/water); snowLine ~122 + noise with patchy snow/rock/moss; top block of rock spans selects snow/grass/moss/strata
  using sideTop. Combined: weight `out[5]` added linearly in `CombinedTerrainHeight`; route priority volcano site >
  tundra ridge > plateau footprint > volcano ridge > **mountains** > floating islands > plains > low-biome; sites need
  centre in Mountains low/full biome and avoid ocean water (`overlapsOceanWater` ring samples) and higher-priority
  routes; `maxObservedTop=222`. `protectedColumn` shields shared rivers (density .22); border surface override supports
  `mountains`; `mountains_tree` placed feature (plains_tree count1 rarity4) + shared vegetation subset; standalone smoke
  all PROBE_OK (e.g. top (-164,145,-101) stone, cave (-187,92,-103) air, snow (-172,117,-104)).
- **Floating Islands ocean biome** (`sonariaworld:floating_islands`, `FloatingIslandsField` + generator, preset/lang/biome
  JSON): real ocean (sea floor ~48.5 +/- noise clamped 37..59, flooded to `WATER_Y=62`, SEA_LEVEL=63) with primitive
  floating island clusters, bridges, ponds/waterfalls, caves and rare prismarine/coral reefs. `ISLAND_CELL=176` chance
  .80, 16 attempts, jitter +/-14; `MAX_CLUSTER_REACH=76` (observed 68.4). Main top radius 12..23, topY 108..149, depth
  16..54; satellite 58% radius 7.5..14 at 30..44; 1-2 tiny islets; 78% plank bridge when gap 8..42 (spruce planks +
  dark oak accents, oak fence + lantern lamp posts; `Bridge.appendSpans` extends deck 13% into plateau); top plateau
  1 main + 1-3 lobe discs + top mounds + 2-3 inverted `cone` bodies + side blobs + 2-4 hanging spikes + 0-2 shelves +
  cave/bite `Cut`s. 52% of main islands radius >=14.5 get lobed pond (`waterY=topY-1`, depth 2-4, kept clear of cuts/
  mounds/boulders) + 1-2 waterfall columns (`SPAN_WATER` vertical shaft from `WATER_Y` to pond level). Reefs:
  `REEF_CELL=192` chance .25, 6 attempts, jitter +/-34, 1-3 cone/blob coral heads, 42% peek (`top=64..68`), material ids
  31 (vanilla: prismarine/bricks, sea_lantern, 5 coral blocks, spruce/dark oak planks, stone bricks). `ColumnPlan` spans
  sorted with `spanLow/spanHigh/spanKind` (island/reef/bridge/accent/water); generator decor: hanging roots, shroomlight
  under overhangs, sparse seagrass, bridge fence/ lantern posts; biome features `floating_tree` (plains_tree count4) +
  `floating_bush` (redwood_bush count4 rarity2) + shared vegetation in cycle-safe order; fish/dolphin spawns.
- **Ocean weight & fill**: `BiomeBorderField` floating centre radius `0.42`; group 6 uses continuous `gap=d2-d1`
  normalization `gap/0.86` with `OCEAN_FLAT_MARGIN=.012`, `OCEAN_BLEND_MARGIN=.18` (avoids Voronoi-corner jumps);
  `CombinedTerrainHeight` adds `(rawOcean-arch)*w[6]` linearly. `combinedWaterLevel` returns 62 when combined height<62
  inside ocean weight. Combined foreign chunks near coast run `FloatingIslandsChunkGenerator.applyCombinedOceanFill`
  after border override (floods air up to 62, recolors submerged top 3 soil/rock layers to sand/gravel/clay/stone,
  preserves prismarine/coral/planks); floating delegate chunks skip RiverCarver; ocean density 0 in `createRiverField`.
  Cluster acceptance in combined requires centre in ocean low/full + `clusterOverSea` ring checks (centre + 12 ring
  points per island at `min(reach*.90, topRadius*1.35+2)`, 5 points along bridges all have combined height<61 and ocean
  weight>0) + higher-route avoidance, so islands never appear over other biomes' land; footprint chunks route to
  floating delegate via `floatingRouteCache`. 9-biome sorted indices: arch_desert=0, extinct_volcano=1,
  floating_islands=2, layered_plateau_desert=3, mountains=4, plains=5, redwoods=6, swamp=7, tundra=8 (old combined
  coordinates/share numbers are stale; ocean share ~30.6% low-biome cells, water ~13.2% of all columns). Normal preset
  order: all_biomes, floating_islands, mountains, plains, extinct_volcano, swamp, tundra, redwoods,
  layered_plateau_desert, arch_desert, vanilla. Commands `/sonaria worldgen mountains [n]`, `floating [n]`, `reef [n]`.
  Temp probes/renderers: `MountainsProbe`, `IslandsProbe`, `ReachProbe`, `OceanDiag`, `OceanDiag2`, `NewSmokeFind`,
  `CoastProbe`, `MountainsVoxelRender`, `IslandsVoxelRender`. Smoke (seed16): standalone mountains
  (`smoke_packs/mountains_standalone`) and floating_islands (`islands_standalone`, includes forced tree/bush features)
  and combined all_biomes (`combined_nine`) all PROBE_OK with no errors/warnings; combined smoke coords in docs 20.3.
- **Layout/coast/reef polish pass (latest, supersedes stale numbers above):** `BiomeBorderField` now supports explicit
  layout control: `centerRadius(index)` sets biome share (floating .42 large, volcano .66 small, default .58) and
  `ringSlot(index,count)` sets angular order/neighbours. For 9 biomes ring order is
  arch - volcano - layered - plains - redwoods - swamp - tundra - mountains - floating_islands - arch (ocean borders
  Mountains + Arch; Plains no longer borders Mountains). Shares: arch 8.6%, volcano 5.3%, floating 24.4%, layered
  12.2%, mountains 7.0%, plains 11.8%, redwoods 10.9%, swamp 8.9%, tundra 10.8%. All non-ocean `lowSpecialWeights`
  groups now normalize `gap=d2-d1` by fixed `4*CENTER_RADIUS*sin(pi/count)` instead of local `2*len` (removed
  Voronoi-corner height jumps/terrace bands near triple borders); `lowGap(x,z)` public probe helper. Ocean group weight
  is now real-block coast distance: `distBlocks=(dist2-dist1)/|grad(dist2-dist1)|` from smooth low-frequency climate
  gradient, smoothstepped over `OCEAN_COAST_WIDTH=110` with boost `1-(1-s)^2`; water ~11.1% of all columns (~45% of
  ocean low-biome region). `CombinedSonariaChunkGenerator` routes **every chunk overlapping ocean region**
  (`FloatingIslandsField.chunkUsesOcean`, 5x5 samples `oceanWeight>0.002`, `oceanRegionRouteCache`) to floating delegate
  and skips border surface override for floating chunks. Dry ocean columns use `coastalGroundMaterial`: underwater
  sand/gravel/clay/sandstone, beach at `groundTop<=WATER_Y+3`, lush grass/moss/podzol/coarse meadow above; ocean-region
  chunks get biome trees/bushes/flowers on dry coast; generator seagrass density .085. Reefs: `REEF_CELL=144`,
  `REEF_CHANCE=.36`, 8 attempts jitter +/-28, `MAX_REEF_REACH=22` (observed 14.2), 230 reefs / 144 peeking in 61x61
  cells (was 79). Reef shape = 1-3 narrow spires (`topR 1.5..3.2`, `bottomScale .86..1.20`, no giant seabed cone) +
  small head cap; material ids now 33 adding `SANDSTONE=31`, `DARK_PRISMARINE=32`; `reefMaterial` uses 3D-ish x,y,z
  patch noise (no vertical stripes): mostly stone/sandstone/gravel/tuff/prismarine/dark prismarine, 2.2% sea lantern,
  coral blocks only top 1-3 layers in patches, exposed islet caps sand/sandstone/stone + sparse coral. Island density:
  `ISLAND_CHANCE=.68` base, `REEF_CELL` as above, `ISLAND_CELL=176`; `nearMountains` ring samples 180/350/540 blocks
  around cell centre -> chance 1.0, 26 attempts (16 normal + 10 smaller fallback mainR 8.5..13.5 islets), satellite .88,
  tinies 2-3 (vs far chance .68, 14 attempts, satellite .55, tinies 1-2). 61x61 scan: near 690 cells/366 sea -> 175
  clusters (47.8% sea), avg 4.16 islands/0.56 bridges; far 371/172 -> 59 clusters (34.3%), avg 3.44/0.44. Standalone
  41x41: 1155 clusters, 513 bridges, 483 ponds+falls, max cluster reach 68.4, island 42.3. Mountains polish: base
  rugged amp `3.5 + 8.0*r + 2.0*r^2` around `73.5+1.0*r`, max reach 137/top 219; `mountains.json` now same lush shared
  vegetation list as plains + `forest_rock`, `mountains_tree` count2+rarity2. Latest smoke (seed16, all PROBE_OK):
  standalone mountains coords `(-164,145,-101)` stone top, `(-185,84,-104)` stone body, cave `(-187,92,-103)`, grass
  `(-191,85,-95)`, snow `(-172,117,-104)`, ground `(-100,74,-42)`; standalone islands unchanged island/pond/fall/bridge
  coords except reef top `(82,65,70)` stone; combined mountains `(-130,174,718)` snow, `(-158,82,714)` mossy cobble,
  cave `(-159,92,721)`, grass `(-162,90,714)`, snow `(-158,90,724)`, ground `(-63,74,771)`; combined island cluster
  cell(2,-6) center `(453,-977)`: grass `(428,113,-1010)`, body solid `(437,100,-974)`, cave air `(436,104,-974)`, pond
  `(454,112,-980)` water, fall `(454,87,-981)` water, bridge `(466,119,-961)` spruce planks, fence `(462,118,-963)`,
  lantern `(462,119,-963)`, sea `(537,62,-977)`, water below island `(453,62,-977)`, coast grass `(390,72,-1075)`,
  coast sand `(390,63,-1015)`, coast water `(390,62,-1040)`, reef coral top `(193,66,-641)` horn coral, dark prismarine
  `(193,51,-642)`, sandstone `(193,56,-642)`. Details: docs/WORLDGEN.md 20.4. Temp probes: `OceanGapProbe`,
  `OceanCandidateProbe`, `OceanLineProbe`, `MountainIslandProbe`, `CoastSmokeFind`.
- **Fixed-slot layout, three narrow seas, continuous coast margin, mountains restored (latest, supersedes layout/sea
  numbers above):** `BiomeBorderField` is now built around a cached `Layout` of 16 fixed angular slots
  (`CENTER_ROTATION + slot*2π/16`), so existing biomes stay pinned when future biomes are added; unknown biomes fill
  reserved free slots {3,7,10,13,15}. Slots/radii: arch 0/.600, volcano 1/.549, layered 2/.543, plains 4/.563,
  redwoods 5/.584, seaA 6/.645, swamp 8/.670, seaB 9/.700, tundra 11/.699, mountains 12/.703, seaC 14/.739. Ring:
  arch-volcano-layered-plains-redwoods-seaA-swamp-seaB-tundra-mountains-seaC-arch. Shares: arch 10.5, volcano 10.4,
  floating 15.9 (3 seas ~5.3 each), layered 10.5, mountains 10.7, plains 10.2, redwoods 10.5, swamp 10.6, tundra 10.8.
  AllModBiomesBiomeSource sets archIndex; probes should call `BiomeBorderField.setArchIndex(0)`. `lowSpecialWeights`
  non-ocean margin uses continuous squared gap / `STANDARD_GAP_NORM=0.58`. Ocean group weight uses **min signed climate
  bisector margin over every other centre** (`min_j (dj²-d1²)/(2 len_j)`), smoothstepped over
  `OCEAN_CLIMATE_MARGIN=0.12` with boost `1-(1-s)^2`; NO local-gradient division (that caused weight spikes/vertical
  cliffs where climate gradient cancelled). Water ~7.0% of all columns; CoastStepProbe 70.5% coast steps <0.5, 89.9%
  <1, 99.0% <2, max 4.42 (mostly Arch base/land border). Dry ocean-region palette/route/skip-override from previous
  bullet unchanged. Mountains: `overlapsOceanWater` rejects only actual water columns (`combinedWaterLevel != MIN`),
  dry coastal slopes allowed; `MASSIF_CHANCE=.84` attempts 10, `CRAG_CHANCE=.60`; combined 21x21 massifCells=32 (was
  9), crags 101; max reach 137/top 219. Islands: base `ISLAND_CHANCE=.68`, 14 attempts far / 26 near mountains (16
  normal + 10 smaller fallback), near chance 1.0, satellite .88 near / .55 far, tinies 2-3 / 1-2; combined 61x61: near
  415 cells/212 sea -> 108 clusters (50.9% sea), avg 4.19 islands/.54 bridges; far 162/79 -> 28 (35.4%), 3.14/.46;
  total 136 clusters vs 234 before (fewer islands overall). Standalone 41x41 unchanged 1155 clusters/513 bridges/483
  ponds+falls. Reefs `REEF_CELL=112`, `REEF_CHANCE=.42`, max reach 14.6, compact spires; combined 61x61 178 reefs/122
  peek. Keep prior coastal palette (beach/meadow), reef palette (stone/sandstone/prismarine/dark_prismarine + coral
  caps), material ids 31 sandstone / 32 dark_prismarine. Latest smoke (seed16, all PROBE_OK): standalone mountains same
  coords; standalone islands same island coords, reef solid check `(66,65,54)` (may be ore); combined mountains
  `(-116,149,720)` mossy cobble, solid body `(-147,86,718)`, cave air `(-152,84,728)`, grass `(-157,91,724)`, snow
  `(-159,89,725)`, ground `(-60,68,791)` grass; combined island cluster cell(-4,1) center `(-613,263)`: moss
  `(-633,106,259)`, solid body `(-630,101,257)`, air `(-631,101,258)`, pond water `(-613,109,261)`, fall water
  `(-614,86,260)`, bridge `(-594,110,262)` spruce planks, fence `(-598,111,264)`, lantern `(-598,112,264)`, coast
  grass `(-690,69,200)`, sand `(-690,62,215)`, water `(-690,62,218)`, reef top `(61,67,58)` stone, dark prismarine
  `(60,56,60)`, sandstone `(61,58,57)`. Details docs/WORLDGEN.md 20.5. New probes: `LayoutTune`, `OceanMarginProbe`,
  `CoastStepProbe`, `CoastSmokeFind`.
- **Floating-islands/land border fix, dry coast palette takeover, ocean-region river continuity (latest):**
  `BiomeBorderField.OCEAN_BIOME_MIN_WEIGHT=0.35`: when nearest centre is a sea centre but low-frequency oceanWeight
  is below 0.35, both `biomeIndexAt` and `lowBiomeIndexAt` fall back to the nearest non-ocean centre
  (`nearestNonOceanOwner`); outer dry sea-cell band belongs to adjacent land biomes. Floating biome share drops to
  9.3% (water coverage unchanged ~7%); land shares seed16: arch 11.5, volcano 10.4, layered 10.5, mountains 11.5,
  plains 10.3, redwoods 11.6, swamp 13.0, tundra 12.0. `lowNearestNonOceanIndex` returns nearest land owner.
  `CombinedSonariaChunkGenerator.applyBorderSurfaceOverride` MUST NOT skip floating chunks: dry floating-coast
  columns (`floating` plan waterLevel==MIN && groundTop>=WATER_Y) are repainted with the exact `terrainMaterial`
  formula of the nearest non-ocean land biome via `applyColumnSurface(neighborPath)`; islands/reefs/sea floor keep
  floating palette (fast reject via block at `WATER_Y` air/water). Dry floating coast is ~1.5% global; probe
  `CoastRepaintProbe` 2579/2579 repaint OK across arch/mountains/redwoods/swamp/tundra; `CoastRepaintProbe` also
  confirms zero no-neighbour cells after using `lowNearestNonOceanIndex`. `FloatingIslandsField` adds fallback
  coastal strata styles (`COAST_DESERT`/`COAST_VOLCANIC`/lush) and material ids 33-38 (`RED_SAND`, `RED_SANDSTONE`,
  `SMOOTH_SANDSTONE`, `SMOOTH_RED_SANDSTONE`, `CUT_SANDSTONE`, `CUT_RED_SANDSTONE`, `MATERIAL_COUNT=39`; states in
  `FloatingIslandsChunkGenerator`). Shared lakes/rivers: `CombinedSonariaChunkGenerator` now always builds
  `RiverField` and carves floating-routed chunks too with `ColumnProtector` protecting `combinedWaterLevel != MIN`
  (sea/islands/reefs), bank style from `coastBankStyle(centerX,centerZ,biomePath)` matching nearest land neighbour
  (arch/layered/volcano DESERT, swamp SWAMP, tundra/mountains TUNDRA, redwoods/plains FOREST); `RiverOceanProbe`
  had 76 dry channel + 188 dry bank ocean-region samples, smoke river water `(-1472,69,-1616)` PROBE_OK. Combined
  Mountains acceptance changed with biome shrink: seed16 nearest massif center `(-122.7,711.4)` reach 54.0 top 181,
  21x21 massifs=31, crags=100; smoke combined coords updated: Mountains top `(-130,174,718)` snow, body
  `(-158,82,714)` solid, cave `(-159,92,721)` air, grass `(-162,90,714)`, snow `(-158,90,724)`, ground
  `(-63,75,771)`; islands cluster `(-613,263)`/reef `(62,59)` unchanged; coast grass `(-690,69,200)`, swamp-repainted
  coast moss `(-690,62,215)`, coast water `(-690,62,218)`; border smoke: screen patch `(483,79,-898)` sand,
  `(500,71,-900)` sand, swamp repaint `(-2380,66,-628)` rooted dirt, arch repaint `(-2464,65,1088)` red_sand (20.7),
  river water `(-1472,69,-1616)`. Standalone mountains/islands smoke unchanged and passing. New temp probes:
  `CoastRepaintProbe`, `CoastSamples`, `CombinedBorderMap`, `BorderDiag`, `BorderPlanDiag`, `OceanBiomeTune`,
  `RiverOceanProbe`, `RiverOceanProbe2`, `RouteDiag`, `RiverDiag2`. Full details: docs/WORLDGEN.md 20.6.
- **Desert-water border strata pattern fix (latest):** `ArchDesertField.planColumn` computes
  `coastalSmooth = borderGrid > 0 && FloatingIslandsField.combinedOceanWeight(seed,x,z) > 0.0`; when true it disables
  `exposedRock` strata banding (so ocean-ramp coasts and sea-flooded crater basin walls render as smooth sand instead
  of striped red/pale sandstone strata), raises `sandCapDepth` to max(...,6), and `paleSandMaterial(x,z,base,coastal)`
  omits the elevation bias `0.38*clamp((baseHeight-72)/10)` using noise-only `0.62*n(0.0072)+0.22*n(0.021) > 0.14`
  (removes red/pale rings following shore contours). Standalone Arch/Layered worlds (`borderGrid=0`) and inland
  combined terrain keep old strata/elevation palette. `CoastalStrataProbe` seed16 +/-2500: 13919/13919 dry coastal
  columns top SAND/RED_SAND (0 strata), inland strata-top 3640; `(-2464,65,1088)` now red_sand; combined smoke
  `border_arch_red_sand` passes. Full details docs/WORLDGEN.md 20.7.
- **Anchored circular world (`sonariaworld:anchors` "Anchor World", listed after `all_biomes` in `normal.json`)
  (latest):** separate preset `world_preset/anchors.json` with generator `sonariaworld:anchors`
  (`AnchorSonariaChunkGenerator`, subclass of Combined generator) and biome source `sonariaworld:anchor_biomes`
  (`AnchorBiomeSource`, all mod biomes + `sea` + Plains sub-biomes). Lang keys `generator.sonariaworld.anchors`,
  `biome.sonariaworld.sea`, `biome.sonariaworld.plains_grove/plains_highlands`. Codec `radius` optional default **400**
  (= diameter 800), range **200..5000** (diameter 400..10000); Create World **Customize** UI via client mixin
  `WorldCreationUiStateMixin` -> `AnchorPresetEditor` -> `AnchorCustomizeScreen` edits **diameter** (min400/default800/
  max10000, step50, quadratic slider mapping `sqrt((d-min)/(max-min))`), Done calls `updateDimensions(...withRadius)`.
  `AnchorLayout` scales all anchors/lakes/river/noise/widths by `radius/1000`; `forcedForCell` assigns unique feature
  cells, remapping collisions to nearest free cell (max offset 1). `featureScale() = clamp(scale,0.08,1)` scales
  Mountains massif/crag, Volcano cone (r/h/craterDepth), Layered plateau radius/step/sat size, Tundra ridge
  halfLen/halfWid/step/summit/profile widths/shelf sizes/pond radius, Floating island mainR/depths/satellite
  radius+distances/tiny radii (fallback center jitter offset clamp>=0.5), Plains normal/mega far from highlands;
  forced/highland Plains structures use `max(featureScale,0.85)`. Layout matches ref: Plains top (large) with TWO
  guaranteed Plains mega formations at "тут горы (plains)" plus dense **Highland Plains** sub-biome in the yellow
  central zone (ellipse canonical center(-36,-542) radii(334,224) scaled + ragged noise; `PlainsField` highland
  formation cells get `computeHighlandCluster`: 5-7 big giants types 4-6 distributed across the cell interior,
  per-formation higher-priority-route rejection, big=true, reach <= `MAX_FORMATION_REACH=170`; highland mega chance
  .92 skip pond/spring; seed16 radius300 highland rock coverage ~31%); ONE small Mountains site near Floating
  ("Mountain с горой") with forced massif; small top-right Layered Plateau at (640,-540) (moved inward; 1 forced
  complex); large Arch Desert center/lower-right (4 sites) containing both Arch lakes (oasis ~(470,70) and "Ozero"
  ~(760,-270), scaled); upper-left `sea` inlet (3 sites), Swamp left (2), Volcano far-left, Redwoods lower-left/center
  (4 + lower-right placeholder), Tundra bottom (3 forced ridges), Floating center-right (1 forced cluster); +/-10
  jitter; 5 broad + 5 fine stronger meandering warp layers (`44/46/58/40/22` low amps, `20/15/11/7/4.5` fine) +
  9-layer ragged coast (`OUTER_COAST_BASE=968`, clamp now **0.92R..1.02R** scaled). **Tundra x=0 slice fix:** forced Tundra anchors can collide in one 320-cell at small radii and get
  remapped to a neighbor cell; `TundraField.RIDGE_QUERY_MARGIN` increased from 310 to **RIDGE_CELL+310=630** so all
  chunks around the real ridge center see the remapped cell (verified seed `5045795882071027972` radius600 continuous
  across x=0). **Plains sub-biomes:** `PlainsSubBiomes` adds `plains_grove` (lush dense `plains_grove_tree` count4,
  low-freq noise patches outside highlands) and `plains_highlands` (rocky-green sparse `plains_highland_tree` count1
  rarity3) while base `plains` stays meadow; `AnchorBiomeSource` resolves quart/smooth to sub-biome holders but
  `biomeAtBlockLow` stays main `plains` for routing; `AllModBiomesBiomeSource` filters out `sea`+both sub-biomes so
  all_biomes stays 9 biomes; `CombinedSonariaChunkGenerator.canonicalBiomePath` maps both to `plains`. `sea` biome
  ocean only with reefs, no islands (reefs allow sea, clusters require strict floating biome; fallback smaller/tiny
  clusters at 40 attempts). Guaranteed structures: Plains mega formations (`forcedPlains`), Mountains forced massif,
  Volcano forced cone, Layered forced plateau, Tundra forced ridges, Floating forced cluster. `AnchorFeatureCarver`
  after delegates/RiverCarver before border surface override carves 2 Arch lakes + central river (`AnchorWaterPlan`
  cache key `(seed, radius)`, scaled widths). Combined generator binds seed+radius (`anchorRadius()`) in
  createState/buildTerrain/getBaseColumn, canonicalizes sub-biome paths, handles `"sea"` route/surface/ocean, origin
  (0,0). Anchor-only landmark boost: `AnchorLayout.forcedLandmarkBoost()` = 1.0 without anchor layout / at radius200,
  ramps to **1.30 at radius300+**, applied only to forced Mountains massif scale and forced Floating cluster normal
  attempts (natural/all_biomes untouched); `MAX_MASSIF_REACH=230`, `MAX_CLUSTER_REACH=115`; tiny floating fallback uses
  deterministic golden-angle spiral offsets and minR1.5 (64 forced attempts). Probes: `AnchorRadiusProbe` seeds
  16/12345/99/7/1/42/777/5045795882071027972 radii 200/250/300 all 11/11; seed16
  radii 600/1000/1500/3000/5000 all 11/11 (radius150 occasionally misses floating -> min200). Default radius300
  dedicated-server smoke now uses regenerated points from 20.12 (old massif top (140,109,-83), floating island
  (97,142,-121) and sub-biome coords (47,-210)/(-115,-250)/(-49,-230) are stale; see Flower Cave / 20.12 bullet);
  combined all_biomes smoke OK; Tundra
  cut probe continuous across x=0 for bug seed/radius600; `HighlandProbe` seed16 radius300 highland rock31.0%.
  Full details docs/WORLDGEN.md 20.8-20.10. Latest default 800 / clean sea anchors / full-size anchor floating
  islands are in the Flower Cave / 20.12-20.13 bullet below.
- **Flower Cave biome + anchor constrained-landmark fit (latest, docs 20.11-20.13):** `sonariaworld:flower_cave`
  (`FlowerCaveField`/`FlowerCaveChunkGenerator`, natural palette only, preset/biome/lang, `/sonaria worldgen
  flowercave`). Complex grid `COMPLEX_CELL=352`, chance .86; natural worlds keep x2 scale
  `2.0*max(featureScale,.76)*(.94..1.08)`; 2x elongated rotated domes `rx(24.5..27.5)s/rz(17..19.5)s`, satellites,
  broad `Saddle` webs, leaning columns, apron, arched entrance/corridors, strong 4-octave noise bites (threshold
  .105+.165*edge on rock above floor+1, ~20-30% arcs), windows/roof oculi, open green contour-ring second floor
  (`secondFloorY=floorY+max(7,round(9s))`: outer edge hugs wall contour at `mainQIn<0.995`, wavy central opening
  `inner=clamp(0.665+0.055*noise,0.56,0.74)`, stair landing collar + radial bridge, excludes stairwell/atrium;
  top moss/grass/podzol/rooted dirt/coarse dirt, body/underside dirt/rooted dirt/moss, NO stone), 2-turn 0.5-slab
  spiral stair (moss/mossy/stone steps), pond, 42%
  waterfall, lagoon + reef spires + global reefs, natural giant-flower/palm/geode/mushroom decor (no
  concrete/glass/purpur/bricks/polished/coral). Overall greenery increased: strata/rock underside/pillar/stairs
  favour moss + mossy cobble + grass, interior floor top moss/grass/podzol, fewer bare stone blocks. Smoke points
  regenerated (anchor second_floor_block podzol, standalone grass_block); server smokes after this pass pass
  standalone 18/18, combined 19/19, default anchor (r400) 38/38 PROBE_OK, 0 errors. All_biomes: slot3 radius .545 share 9.83%, group7 `out[7]`, routing
  after mountains before ocean, river protect, surface palette.
  **Anchor World rules (20.12):** constrained biomes (Mountains, Layered Plateau, Flower Cave) host exactly ONE
  fitted forced landmark; natural extra structures of those kinds are suppressed in anchor worlds only. Huge
  all_biomes/standalone keep normal dense grids (Mountains shrink reverted: `MOUNTAINS_CENTER_RADIUS=.703`,
  `MASSIF_CHANCE=.84`, `CRAG_CHANCE=.60`, no even-cell gate/scale1.14; `MountainsPatchProbe` 60x60 -> 282 massifs,
  394 crags, share 9.83%). `AnchorLayout` power-diagram biases final (`BIAS_ARCH=-9000, FLOATING=9000, LAYERED=34000,
  MOUNTAINS=24000, FLOWER=10000, FLOWER_EXTRA=3000, SEA=8000, REDWOODS=-3000`, additive `d^2-bias`, lake protect
  19000); Arch site `(690,60)` restored, Flower extras `(500,430),(840,220),(600,580)`, fourth `Kind.SEA` anchor
  `(150,-260)` creates central clean-sea gulf (plus upper-left clean-sea sites `(-400,-650),(-590,-520),(-370,-500)`;
  sea biome already existed -> ocean/reefs only, NO floating islands). Seed16 r400 shares: sea 22.05% incl outer
  (inner clean sea ~8.4%, 7.8-9.0% across 8 seeds), arch 10.14, floating 1.64, flower 8.72, layered 3.44,
  mountains 2.72, plains 10.73, redwoods 18.55, swamp 6.51, volcano 3.53, tundra 11.98. Forced Mountains/Layered/Flower centers refined by
  physical ray-march clearance (`refineForcedCenter`, up to `190*scale`; 48 rays @1 block, hill climb). Fitted sizes:
  Layered tries `avail*{1.05..0.22}` largest-first with compact shoulder satellites, short rim tunnels `0.80r+5`,
  4-5 levels / `step=round(4+0.085r+1.5roll)`, 2-block footprint check + 2-block owner margin, measured
  `anchorReach=maxR+4` used by `intersectsFootprint` (seed16 r300 centre (171.8,-157.9), avail35.5, radius27.3, 4
  levels, step7, top107, maxR35.1). Mountains tries 2 shapes per scale step `avail*factor/70*roll*rugged` (1.70..0.19),
  2-block footprint check, measured `reach=maxR+4` + block-grid `Site.footprintMask` used by `featureIntersects`
  (seed16 r300 centre (131.6,-70.7), avail29, reach31, top128, maxR27.1; no floating pocket slicing). Flower forced
  scale `clamp(avail*0.94/61,.55,2.30)*(.96..1.02)` (seed16 r300 centre (170.7,133.2), avail58.7, scale.88, reach74.8,
  footprint maxR52.3, purity1.000; min r200 scale~.53, small interior). All 8 test seeds r300 purity 1.000.
  **Lakes:** base radii 44x35 / 46x36 canonical (seed16 r300 rx13.2/rz10.5 waterY67; rx13.8/rz10.8 waterY75); extra
  Arch protect sites bias 19000*s^2; `carveLake` organic 3/5/8-lobe shoreline, water level
  `min(centerTop-1,floor(rimAvg)-1)` (24 rim samples at 1.28r), basin depth 1-6
  (`1+round(4.6*(1-s)^.78)`), flush shore at waterY, smooth wide bank blend to natural terrain over s=1..1.85 (no
  perched bowl/raised ring); landmark protection `top>natural+5`.
  **Default diameter 800 & big anchor floating islands (20.13):** `AnchorLayout.DEFAULT_RADIUS=300 -> 400` (default
  diameter 800; min diameter 400 / max 10000 unchanged; `en_us` hint "Default: 800 blocks.", `AnchorCustomizeScreen`
  default slider follows). `FloatingIslandsField.computeCluster` no longer shrinks islands with `featureScale`:
  `featureScale = max(1.0, AnchorLayout.featureScale())` -> normal all-biomes sizes (main top radius 12..23).
  Forced anchor cluster recenters via `forcedAnchorCenter`: 4-block grid over `150*max(featureScale,0.2)` around
  site, usable cells = oceanWeight>0 && biomeIndexAt==floatingIslandsIndex && baseHeight<WATER_Y-1, 16-ray max radial
  clearance minus 0.15*site distance; r400 seeds16/12345/99/7/1/42/777/504 main top radius 13.8/15.1/11.2/12.2/
  13.6/13.0/15.0/14.4 (2-3 islands; satellites/bridges/ponds when room; fallback medium/tiny still for tiny pockets).
  Radius400 smoke: 20 legacy checks regenerated (mountain (174,129,-109), volcano (-323,96,-63), plateau
  (220,139,-235), floating (123,111,-184), lakes y71/y81, river (28,77,122), grove(137,70,-256), highlands
  (-44,70,-144), meadow (127,70,-238)) + 18 flower = 38/38 PROBE_OK; `AnchorRadiusProbe` 8 seeds r400 & r200
  15/15; `AnchorFootprintPurity` seed16/504/777 r400 purity1.000 (seed16 M top135, L radius49.8/5 levels/top144, F
  scale1.17/top103); `AnchorCleanSeaProbe` innerSea 7.8-9.0%.
  **Verified seed16 (older radius300 checks):** `AnchorRadiusProbe` 8 seeds r200/250/300 15/15 + r400; `AnchorFootprintPurity` 8 seeds r300
  purity1.000 + r200/r600; `AnchorLakeSeeds` 16 seed-lakes x3 radii core/rim Arch; `FlowerCheck` anchor r300 earlier 25/25 entrance/0 leaks/554/554 cols; latest r400 (`FlowerCheck 16 400`):
  entrance 25/25, leaks 0, second-floor ring 759 cols single connected component, 759/759 reachable, 134 stair states; `FlowerBatch` combined/standalone and anchor
  r300/r600 OK (min r200 fixed >=40 second-floor assertion flags 5 seeds since the fitted ring shrinks to ~11-35 cols;
  entrance/stairs/leaks pass); dedicated-server point-forceload smokes (schedule 600t): standalone
  `flower_standalone` 18/18, combined `flower_combined` 19/19, anchor `anchor_smoke_flower` 20 legacy (regenerated:
  plains1/2, mountain (126,121,-80), volcano (-192,95,-27), plateau (152,104,-159), floating (96,141,-127), lakes
  y67/y75, river (21,74,8), grove(-23,-55)/meadow(-26,-86)/highlands(-29,-96)) + 18 flower = 38/38 PROBE_OK, no
  errors/warnings. Temp tools include `AnchorPtsGen`, `AnchorFootprintPurity`, `AnchorLakeMap`, `AnchorLandmarkFit`,
  `AnchorRadiusProbe`, `FlowerCheck/Batch/SmokeFind/VoxelRender/Slices/AnchorArea/CombinedStats/RingProbe`, `OverlapProbe`,
  `FloatingFixProbe`, `FloatingPocketProbe`, `FloatingSizeProbe`, `AnchorCleanSeaProbe`, `SeaCheck`; reference
  images in temp `flower_refs` (never commit).
- **Long organic clean-sea strait, smaller Redwoods, fitted/capped landmarks (docs 20.14):**
  `AnchorLayout.Kind.SEA_CHANNEL` is an 11-node canonical polyline `(-340,-560),(-235,-465),(-195,-380),(-180,-280),(-200,-190),(-235,-115),(-300,-70),(-400,-40),(-520,-30),(-620,-40),(-690,80)` from the clean-sea bay
  around Swamp's east/south side to the left sea at Volcano/Redwoods; it is NOT a Voronoi site. `channelWeight()`
  adds the strait in `biomeIndexAt` (`>= OCEAN_BIOME_MIN_WEIGHT` -> sea), `fillWeights` (`out[6]` max,
  land weights * `1-channelW`), and conservative `borderDistance`. `SEA_CHANNEL_HALF_WIDTH=58` canonical (23.2 blocks
  at r400), width factor `0.48..1.78` driven by arc-length noise along the polyline (min half 22 canonical) plus
  5-octave ragged shoreline (canonical 11/7/4.5/2.6/1.4 * scale) so narrow passages alternate with broad sea bays.
  `ChannelProbe2` full polyline 427/427 `sea`+water level 62, `ChannelWaterProbe` 379/379 level 62; cross-sections
  vary ~25-block passages to ~60-100-block bays (max 126). `BIAS_REDWOODS`
  `-3000 -> -22000`; seed16 r400 shares: sea 24.76% (inner clean sea ~11.0%, 10.5-11.7% over 8 seeds), arch 10.43,
  volcano 3.71, floating 1.63, flower 9.04, layered 3.54, mountains 2.62, plains 10.60, redwoods 15.81 (was 18.55),
  swamp 5.08, tundra 12.76. Volcano joins `refineForcedCenter`; anchor forced volcano fits
  `radius=min(fullRadius(84..110), avail/1.12)` with height/craterDepth scaled (r400 seed16 center `(-318.9,-16)`,
  radius 35->42, rimTop 112; r1000 radius 84; r2000 radius 94 - capped natural size, never 500). Fit caps: Mountains
  `scale<=scaleRoll*(0.92+0.20*rugged)`, Layered radius `<=108`, Flower `targetScale<=2.16`. Verified:
  `AnchorRadiusProbe` 8 seeds r400/r200 all 15/15; `AnchorFootprintPurity` 16/504/777 r400 purity 1.000;
  `FlowerCheck 16 400` ring 752 cols/752 reachable/106 stair states; regenerated anchor smoke 20+18 = 38/38
  PROBE_OK, 0 errors. Temp probes `ChannelProbe2`, `ChannelWaterProbe`, `ChannelWidthStats`, `AnchorLandmarkProbe`,
  `VolcanoFitScan`, `FloatingAnchorProbe`, `LakeDiag`.
- **No central sea anchor, compact floating pocket, revived rivers (docs 20.15):**
  Removed `{Kind.SEA, 150,-260}` (former central gulf left/below Floating now land: Plains/Arch/Mountains);
  retuned `BIAS_FLOATING 9000 -> -3000`, `BIAS_MOUNTAINS 24000 -> 16000` to keep the compact Floating pocket and
  avoid Mountains swallowing it at r200. Seed16 r400 shares: sea 20.75% (inner clean sea ~7.0%, 6.8-7.6% over 8
  seeds), arch 11.98, volcano 3.64, floating 2.28, flower 8.72, layered 3.73, mountains 2.24, plains 11.93,
  redwoods 16.71, swamp 5.27, tundra 12.76. Anchor floating main top radius 13.8/15.1/11.2 (seed16/12345/99);
  `AnchorRadiusProbe` 8 seeds r400/r200 15/15 (all pass), `AnchorFootprintPurity` 16/504/777 r400 purity 1.000,
  `ChannelProbe2` 427/427 sea level 62. Dried special river fixed: `AnchorWaterPlan.RIVER_SPACING` 4 -> 2,
  width `(3.4+0.65sin+0.40sin)*clamp(scale,0.85,1.5)` (half ~2.0-3.8 blocks at r400), and
  `AnchorFeatureCarver.carveRiver` uses continuous segment projection with interpolated `waterY`/`halfWidth`
  instead of nearest sample points (old 4-block point spacing > 1.4-block half-width left the bed dry).
  Dedicated-server probe: 12/12 land points along special river water; natural `RiverField` channels 3/4 water
  (one dry point was inside protected forced Plains mega rock). Regenerated anchor smoke 20+18 = 38/38 PROBE_OK,
  0 errors; `FlowerCheck 16 400` ring 816/816 reachable, 106 stair states. Temp probes `RiverPointGen`, `RiverProbe`,
  `DryNaturalProbe`, `FloatingAnchorProbe2`. Existing worlds keep old dry chunks; create a new world.
- **Plains subtypes share profile code (docs 20.16):** `PlainsSubBiomes` defines `Subtype
  {MAIN,CALM,GROVE,HIGHLANDS}`, `subtypeAt(seed,x,z)` and `StructureProfile(formationChance, megaChance,
  formationScale, highlandClusters)`; `AnchorBiomeSource.resolvePlainsSubBiome` and `PlainsField` both consume it,
  reusing the same terrain/formation/highland builders. Profiles: `NORMAL(.55,.55,1.0)`,
  `ANCHOR_CALM(.28,0,.60)`, `ANCHOR_HIGHLANDS(.55,.92,1.0, clusters=true)`. Normal worlds only generate base `plains`
  (unchanged normal profile); Anchor World highlands (yellow zone, ~47% of Plains) gets dense 5-7 giant clusters per
  cell + 92% natural megas, while other Plains (`plains`/`plains_grove`) are calm: 28% sparse small outcrops
  (max reach ~10-15 vs ~70-90), no natural megas, only the two forced Plains rock complexes remain (both inside
  highlands). Multi-seed probe: 4/8 seeds have 1-2 calm outcrops; highland clusters 1-2 cells/seed; forced megas 2/seed.
  Default anchor smoke 38/38 PROBE_OK; `AnchorRadiusProbe` seed16/12345 15/15. Temp probes `PlainsCalmProbe3`,
  `PlainsCalmMulti`.
- **Redwoods subtypes + river lake + no random anchor rivers (docs 20.17, lake position corrected 20.18):**
  `RedwoodsSubBiomes` mirrors Plains with `Subtype {MAIN,SIMPLE,FLAT,HIGHLANDS,FOREST}`, `subtypeAt`,
  `touchesSubtype`, `flatWeight`, `StructureProfile(mountainChance,mountainScale,pondChance)`. Ordinary worlds only
  base `redwoods` (`NORMAL .46/1.0/.26`; AllModBiomes filters subtypes). Anchor zones: `redwoods_flat` ellipse
  (-630,180) rx230 rz310 (terrain smoothly flattened via `flatWeight` to ~76 meadow), `redwoods_highlands` (-205,162)
  rx190 rz175, `redwoods_forest` (-30,510) rx250 rz195, base `redwoods` simple river zone; seed16 r400 shares
  simple 35.6%, flat 26.4%, highlands 20.0%, forest 18.0%. Profiles `ANCHOR_SIMPLE(.12,.55,.20)`,
  `ANCHOR_FLAT(.04,.45,.08)`, `ANCHOR_HIGHLANDS(1.0,1.05,.10)`, `ANCHOR_FOREST(.06,.50,.22)`; all reuse
  RedwoodsField terrain/pond/mountain/cave builders. Highland cells guaranteed one big massif (seed16 center
  (-101,118) r31.5 h54.8 box [-149..-55,62..164] 0/648 outside Redwoods); other zones rare small scaled mountains
  with river corridor clearance. Subtype biomes `redwoods_{flat,highlands,forest}` clone redwoods stages with new
  placed features counts: flat/highlands tree1 bush2, forest tree6 bush8, all referencing same configured
  `redwood_tree`/`redwood_bush`; base 3/5. Guaranteed river widens into lake at canonical (110,420) in forest zone:
  `lakeHalf=52*max(.30,scale)`, `lakeAlong=82*max(.30,scale)` (seed16 max half 20.3 at `(42,165)`); server probe
  6/6 lake points water, smoke river point `(42,66,164)`. Anchor shared rivers disabled:
  CombinedSonariaChunkGenerator sets rivers=null in anchor world and skips all RiverCarver calls; old natural point
  `(-128,278)` now dry. Verified server biomes flat(-232,56)/highlands(-82,65)/forest(-12,200)/redwoods(16,84);
  AnchorRadiusProbe 8 seeds r400/r200 15/15; purity 16/504/777 1.000; anchor smoke 37/38 (flower_second_floor_air
  now has a cave plant since random river clearing is gone), 0 errors. Temp probes `RedwoodsZoneProbe`,
  `RedwoodsHighMtnProbe`, `RedwoodsMountainDbg`.
- **Corrected Redwoods forest lake position (docs 20.18):** the lake is now at canonical `(-35,430)`
  (physical `(-14,172)` at r400) inside `redwoods_forest`, not `(110,420)` on the Arch-side river edge.
  `AnchorLayout.BASE_RIVER` waypoints now `(-360,-500),(-300,-410),(-190,-300),(-70,-170),(45,-40),(95,120),(55,290),(-35,430),(5,610),(90,780),(190,900),(280,1000)`
  so the guaranteed river flows into the forest lake and out south through Tundra; `AnchorWaterPlan` public constants
  `LAKE_CANONICAL_X=-35`, `LAKE_CANONICAL_Z=430`; seed16 r400 367 samples, max half 16.7 at sample235 `(-14,181)`
  waterY74, river smoke point `(-15,73,181)`; server probe 6/6 columns around new lake water, center biome
  `redwoods_forest`, natural point `(-128,278)` dry. Anchor smoke regenerated, all structure/water/biome checks pass
  (37/38 with benign second-floor plant); highland mountain center `(-101,118)`, riverDist 104.9.
- **River ends at forest lake; mountain moved seaward (docs 20.19):** `BASE_RIVER` truncated to
  `(-360,-500),(-300,-410),(-190,-300),(-70,-170),(45,-40),(95,120),(55,290),(-35,430)` so the river terminates at
  the lake (no downstream river through Tundra to the edge). Seed16 r400 plan: 236 samples, max half 17.5 at endpoint
  `(-14,182)`; server probe 9/9 lake columns water, old downstream `(2,244)/(36,312)/(76,360)` dry (only outer ocean
  `(112,62,400)` water). `HIGHLANDS` zone now center `(-225,120)` rx185 rz145 (share 16.1%; simple 39.5, flat 26.4,
  forest 18.0); highland mountain center scoring lakeDist .37 / west bias -.28 moved mountain center from `(-101,118)`
  to `(-119,101)` (r31.5 h54.8, box [-167..-73,45..147], 0/624 outside Redwoods, riverDist130, ~46-block forest gap
  to lake edge). Smoke regenerated; known `plains2_solid` probe point landed in ocean-routed chunk near channel,
  `flower_second_floor_air` benign cave plant. Temp probes `RedwoodsHighMtnProbe`, `HighlandWestProbe`,
  `HighlandCenterProbe`.
- **Massive active Anchor Tundra ridge chain (docs 20.20):** `TundraField.computeRidge` in anchor world
  (`anchor != null && borderGrid > 0`) uses `ridgeScale = min(1.15, featureScale*2.25)` (0.90 at r400 vs old 0.40)
  for halfLen, step, summitExtra, profile widths, halfWid (clamped 24..96) and shelf params; yaw aligned near east-west
  `(roll*2-1)*0.22` rad, bend 0.10; normal worlds unchanged. Seed16 r400 3 overlapping ridges centered
  (-129.9,287.3), (-16.8,315.3), (103.6,275.4), layers 7/7/6, topMax bounds 176/179/176; TundraAnchorProbe grid 999
  cols: rockCols 77.9%, max topSolid 133, avg top 95.9 -> long continuous snow-capped mega-ridge. Renders
  `tundra_anchor_top_a.png`, `tundra_anchor_side.png`. AnchorRadiusProbe 8 seeds r400/r200 all 15/15; server smoke
  tundra1/2/3_solid pass (known plains2 ocean-routed + flower plant checks missing), 0 errors.
- **Mountains blobs fixed/stabilized (latest, docs 20.21):** `PrimitiveSculpt` BLOB evaluator had ry/rz (vertical vs
  horizontal) swapped (`v/p.b`, vertical `p.c`); fixed to `v/p.c`, vertical `p.b`, slope from p.b (affects shared
  Mountains + Floating Islands). `MountainsField.Builder.stabilizeProtrusions()` runs after all massif/crag builders:
  large BLOBs not grounded via `groundedColumn(appendSpans)` and low (`bottom-baseTop <= 15*scale`) get a flared cone
  root to ground (topR>=2.2*scale, ~52% min radius, bottomScale 1.45-1.70); high blobs get two inward/down bridge
  lobes (32%/58% toward centre, y -0.55ry/-1.1ry, radii 0.84/0.72) never touching ground; low large DISC shelves
  (gap 2.5..18.75*scale, r>=4*scale) get outer-rim cone buttress. Verified AnchorRadiusProbe 8 seeds r400/r200 15/15,
  purity 16/504/777 r400 1.000 (seed16 M center 167.9,-89.5 reach33.2 top131), FloatingSizeProbe r400 clusters OK,
  anchor smoke mount/floating/tundra pass (known 36/38). Temp `MountainsAnchorRender`, `MountainsVoxelRender` renders
  `mtn_anchor_new_zoom.png`, `mtn_nat_new.png`.
- Density noise rule: for a fixed-scale noise, remap to [0,1], derive threshold from normal quantile
  (mean 0.50, sigma 0.11); density controls coverage/rarity, not feature scale.
- **Desert family rework / Oasis landmark (latest, docs 20.22):** `ArchDesertField.Style` = `PLAIN` (clean dunes,
  no oases/relief/cups/arches) / `MIXED` (small oasis ponds + low sandstone relief; cups and old `OasisArch` removed).
  Anchor normal `arch_desert` desert and Anchor Layered Plateau lowlands use `PLAIN`; `all_biomes`/standalone general
  desert use `MIXED`. New `OasisField` + `OasisChunkGenerator` (codec `oasis`, optional `single_site`) builds one huge
  deterministic landmark: 6 ring towers (flared/expanding cone bodies + orange peaks + bulges), wide flat rounded deck
  tables with thick sides (3-5 per multi-level tower), 3 outer rock pillars, 5 L1 ring arches + 3 L2 bridges + 3 long
  outer hanging bridges at +28, blob-chain arch undersides, thick flared support columns, external spiral stairs on
  A/B/D (stairwell clearance cuts through shelves guarantee all 15 decks reachable; `OasisProbe` 15/15 standalone &
  anchor, max step 1, 0-1 floating single block), base arches, oval through-windows, noise-bite cut clusters, spring
  pillar + waterfall shelf over a 2-lobe pond, flat grassy basin (`basinRadius=26*scale`) + sandy plaza
  (`plazaRadius=62*scale`) + entry path/blend (`influenceRadius=max(reach+8s+..., plaza+10s)`), red/orange strata
  palette (`structureStrata`), vanilla decor (pond palms via 6x6 grid, deck palms, sugar cane, lily pads, grass/fern/
  flowers, hanging roots, sparse ochre froglight/shroomlight), waterfall water column `waterY+1..fallTopY`.
  Placement: combined `SITE_CELL=640`, `SITE_CHANCE=0.30`, sites inside `arch_desert` only with full border/route/
  ocean clearance; Anchor World ONE forced site reusing the old central lake-protect centre slot in `AnchorLayout`
  (`FORCE_OASIS=128`, `refineForcedCenter`, scale `clamp((avail-4)/90,.36,1.04)`, purity 1.000 r400, zone radius
  reach+7s) and `AnchorFeatureCarver` skips old lake slot 0; all other anchor centres/river/Ozero layout unchanged
  (seed16 r400 smoke regressions 20/20 pass). `MIXED` oases/relief are suppressed around Oasis influence
  (`OasisField.overlapsOasisInfluence`) so no sliced stubs; Combined routes Oasis footprint chunks (anchors:
  `routePath=oasis`; all_biomes stays `arch_desert`), protects Oasis columns from shared rivers and skips them in
  border surface override. New biome `sonariaworld:oasis` (filtered from all_biomes, resolved in AnchorBiomeSource
  inside arch climate zone) + standalone preset `sonariaworld:oasis` (`single_site`, fixed biome, site (8,8)) in
  `normal.json`; `/sonaria worldgen oasis` teleports to nearest giant Oasis, `arch` targets a small mixed oasis pond.
  Smoke seed16: standalone 7/7, combined 7/7, anchors 20/20 PROBE_OK, 0 errors. Temp probes: `OasisVoxelRender`,
  `OasisProbe`, `OasisAnchorCheck`, `OasisSmokeFind`, `OasisBoundaryProbe`, `OasisMatStats`, packs
  `smoke_packs/oasis_{standalone,combined,anchor}`, runner `run_oasis_smoke.ps1`.
- **Oasis overhead canopy, cross bridges, climbable outward sails (latest, docs 20.23):** `OasisField.Shell` curved
  rock sheets: two erosion-holed canopy sails (A-F at +34*scale+arch, secondary random cross pair at +31*scale+arch;
  widths 14/10*scale, holes 8/6, end margins, 4-neighbor pruning) + two climbable ramp wings from E and C (flat hold
  past deck pad then ~0.3 slope outward to ground at radius 76*scale, `plazaRadius 84*scale`, anchor fit `(avail-4)/95`
  min .30). Two randomized diagonal cross-center +28 bridges (`D-C`,`D-B`,`E-C`) + high +42 sky bridge A->F with F
  raised to height 52 and new +42 sky deck; support placement avoids pond/path; spiral stairs only on D/A/B generated
  after all bridges with phase search avoiding bridge vertical conflicts (16/16 decks standalone/anchor, rampVisited
  8/8); tower cuts kept clear of peaks (floating 0-4 tiny blocks vs 26-block chunks). `OasisSkyProbe`: standalone
  72.8% basin overhead coverage (pond 82.6%), anchor 61.1% (pond 58.5%). Smoke seed16 standalone 7/7, combined 7/7,
  anchor 20/20 PROBE_OK, 0 errors. Temp probes: `OasisSkyProbe` + updated `OasisVoxelRender/OasisProbe/OasisSmokeFind`,
  smoke packs/runner as above.
- **Oasis roofs/rings polish (latest, docs 20.24):** canopy `Shell` silhouette params randomized (widthPower/skew/
  wing/edgeAmp/edgeFreq, bow, arch, crown, widths 12..17sc/8..12.5sc, holes 6..9/4..7); `KIND_SHELL` 2x2 checkerboard
  tops `SMOOTH_SANDSTONE`/`CUT_RED_SANDSTONE`, underside `SANDSTONE`/`RED_SANDSTONE`. Deck rings `deckR+4.5sc` built
  via `chooseRingPad`/`ringCovers` coverage solver (bridge exits + landing + ramp + connecting rim arc/full circle;
  offset up to 0.62*padR, aspect 0.74..1.0, power 2.15..3.4) so free sides retract inside the column while all
  connections stay walkable; outer pillar shelves same. Stairs moved outside ring (`sr=maxPadR+halfL+0.6sc`,
  halfW 2.4sc halfL 2.8sc) with radial landing connector pads; 480-candidate stair phase scoring allows same/±1 block
  bridge merges and clusters landing near exits. Probes: 8 anchor seeds + standalone cells 16/16 decks, ramps 8/8,
  floating 0-3 singles; purity 1.000; sky coverage standalone 80.3% (pond 83.3%), anchor 67.0% (67.7%), combined
  73.8% (84.8%). Smokes seed16 standalone 7/7, combined 7/7, anchor 20/20 PROBE_OK; smoke coords refreshed.
- **Oasis chunk seams + organic shapes (latest, docs 20.25):** `CombinedSonariaChunkGenerator` routes Oasis FIRST in
  `buildTerrain`/`getBaseColumn` (fixes Anchor Plains/Flower chunks stealing up to 25 chunks inside Oasis influence
  with green grass terrain/seams). `PlainsField` anchor features reject Oasis overlap in `overlapsHigherPriorityRoute`
  and `computeHighlandCluster` drops whole cells whose bounding footprint touches Oasis (+12); `FlowerCaveField`
  anchor route checks Oasis; combined Oasis final check uses influenceRadius. Rings use positive-biased Pad lobes
  (`lobeAmp .08-.16`, `lobeAmp2 .03-.07`, freqs 2-4/5-7; `ringCovers` validates base squircle only), `deckR+4.1sc`,
  aspect .72-.98, power 2.0-2.55; canopy shells use second width harmonic, stronger 3-harmonic side edge wobble and
  4-6/3-4 irregular lobed holes. Probes: 8 anchor seeds + cells 16/16 decks, ramps 8/8, floating 0-4 tiny; purity
  1.000; sky standalone 74.3%/pond87.6%, anchor 71.3%/87.7%, combined 72.7%/91.5%; smokes standalone 7/7, combined
  7/7, anchor 20/20 with refreshed coords.
- **Oasis smooth dome/saddle canopies + roof-only checkerboard (latest, docs 20.26):** replaced planar `Shell` canopy
  sails with `Canopy` dome/saddle blobs (Flower-Cave-like): 5-6+4-5 main lobed ellipsoid domes along each tower-pair
  chord, 3-4/2-3 side lobes, saddle webs between consecutive domes, 3-5/2-3 lobed vertical ellipsoid erosion holes;
  same warp field as rock prims, union tolerance 2, bottoms >= gy+31sc above +28sc bridges; `site.shells` now only
  2 ramp wings. Checkerboard (`SMOOTH_SANDSTONE`/`CUT_RED_SANDSTONE` 2x2) applies ONLY to `KIND_ROOF` tops; roof
  underside natural moss/red sandstone + strata; ramps `KIND_SHELL` normal smooth paving (no checker). Probes:
  16/16 decks, ramps 8/8, floating 0-4 tiny; sky total/roof/pond standalone 67.6/40.0/89.5%, anchor 75.5/45.0/86.9%,
  combined 71.3/44.1/80.4%; purity 1.000; smokes standalone 7/7, combined 7/7, anchor 20/20 (deck coords refreshed).

- **Oasis smooth SDF + terraces + 30% vertical scale + no checker/grass (latest, docs 20.27):** new `OasisSdf`
  smooth SDF (ellipsoid/capsule/frustum, smin/smax, warp, noiseAmp .22) receives all rock prims/cuts AND canopy
  domes/saddles/holes (`site.canopy=null`); pads/ramp shells fuse after, structuralCore stays solid, stair carve
  unconditional, ramp corridor overrides deck slices. `V_SCALE=1.30`, deck levels `LV1=18/LV2=36/LV3=55`; tower
  `deckShift {0,3,1,4,-1,2}`, inclined/arched bridges `bridgeTopAt` (smoothstep+sin^2 arch) with flat endpoint holds
  (`bridgeHold`, cap .30/.54) and outer-pillar rim landing target (ringCovers guaranteed) make every span walkable
  (16/16 decks, ramps all visited across 8 anchor seeds + standalone/combined). `localGroundTop` adds non-flat
  terraces/shelves around the pond basin. No checkerboard anywhere, no grass/podzol/coarse/rooted dirt or ground
  plants (removed from `OasisField`/`OasisChunkGenerator`; Combined border surface override returns null for oasis);
  moss only pond wet rim, palms pond/decks, sugar cane shoreline. Probes: floating 0 standalone/combined,
  anchors <=4-block tiny fragments (most 0); purity 1.000; boundary 1 step>1 max2; smokes standalone 7/7, combined
  7/7, anchor 19/19 PROBE_OK, 0 errors/warnings (new coords in docs 20.27); renders `oasis_v14_*.png`.

- **Oasis natural dune ground + denser vegetation (latest, docs 20.28):** removed circular raised terraces;
  `localGroundTop` now blends from flat pond basin to natural `ArchDesertField.baseHeight` + subtle dune noise,
  shore hold fades organically; `planColumn` uses noise-perturbed `plazaEdgeR = plazaRadius*(1.02+0.085*edgeN)` for
  plaza/terrain/vegetation mask. All ground-rooted SDF primitives now start at `gy - max(10, 16*scale)` so
  pillars/towers extend into natural lower dunes (no floating). `OasisChunkGenerator` decor densified: rim palms
  4x4/50%, wet azalea bushes 4x4/42%, moss carpets 22% of moss, plaza palms 8x8/26%, plaza bushes 6x6/22%, dry dead
  bushes 0.3%, shoreline sugar cane 50% q1.0..1.40, lily pads 11%, seagrass 16% (depth>=2), hanging roots 16%,
  shelf lights 2.5%; azalea/flowering azalea leaf domes persistent (still no grass/flowers/podzol). Probes: all 8
  anchor seeds + standalone/combined 16/16 decks, ramps all visited, floaters 0 (2 seeds tiny 2-4 bits); boundary
  256 samples 1 step>1 max2; purity 1.000; smokes standalone 16/16 (9 decor block checks), combined 7/7, anchor
  19/19 PROBE_OK, 0 errors; renders `oasis_v15_*.png`.
