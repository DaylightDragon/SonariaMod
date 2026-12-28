# Agent notes for SonariaMod

Read this before working in the repository. It is written for future coding-agent sessions so context does not
need to be rediscovered. Reply to the user in **Russian**; code, comments, commit messages and docs are English.

## Workflow rules

- Work only on branch `stonecutter`; the project has a single Stonecutter node `26.4-neoforge`.
- Commit completed work. Keep the working tree clean after commits.
- Quick compile: `.\gradlew.bat :26.4-neoforge:compileJava -x createMinecraftArtifacts --console=plain --no-daemon`.
  If a dev client is holding `versions/26.4-neoforge/build/moddev/artifacts/minecraft-patched-26.4.0.34-beta.jar`,
  full `build` can fail with AccessDenied; the command above avoids it. See section 13 of `docs/WORLDGEN.md` for
  smoke tests.
- Keep modules decoupled; the player is the morph carrier via a client-only dummy GeckoLib entity. Movement, hitbox
  and HUD work must stay intact.
- Do not add custom sand/sandstone blocks without original textures; never copy AP/third-party textures. Current
  world palette is vanilla blocks only and deliberately **terracotta-free**.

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
- Rare short rim-to-basin tunnels (`RIM_TUNNEL_CHANCE=0.55` per site, 1-2 separate radial paths, radius>=50 has 55%
  chance for a 2nd at >0.75 rad separation). `createRimTunnels`/`createOneRimTunnel` starts at the shifted inner-bowl
  centre and goes straight outward (`radius*1.55+12`); samples main-lobe analytic terrain (`baseHeight` max
  `Lobe.terraceYAt`) along the ray to set `centerY = maxLocalInnerFloor + 0.8 + radiusV`, accepting only directions
  with open inner air, a roofed rock band >=8 blocks (`top >= centerY + rvMax*1.22 + roof3 + dryErosion2`), and open
  outer air (up to 16 candidate directions). Tube radii 2.2-2.7 H / 2.1-2.5 V with noise modulation, outer portal
  flare (`0.82..1.12 * siteRadius`) and inner portal flare (`0.36..0.62 * siteRadius`). `RimTunnel.contains`, `rimTunnelsNear`; carving in
  `LayeredPlateauChunkGenerator.applyRimTunnels` / `PlateauTurntable` keeps `y < topSolid-1` on plateau/pond columns,
  skips lowland oasis water, carves lowland non-water approach. `getBaseColumn` ignores tunnels. `PlateauPreview`
  reports `rimTunnels=N`. Earlier failed wall recesses and long diameter-chord through-caves were removed.
- In open mountain-free lowlands, ordinary Arch Desert terrain is reused: `ArchDesertField` base dunes/plan
  (including oases + water/materials) for non-plateau columns, plus Arch's `simpleReliefNear` sandstone hills/knobs
  and aprons overlaid only where `plan.archPlan()!=null`; none of Arch's large `ARCH` formations are used.
  `ArchDesertField.oasisAt` is cached. Generator/previews apply lowland aprons+rock after base terrain fill and
  `getBaseColumn` mirrors relief via `lowlandReliefTop`.
- Periodic flush small ponds on flat benches: grid 28, chance 0.70; validated/shrunk to fit flat patches; water
  level = bench top Y, basin 2-4 blocks deep, sand shore + clay deepest bottom; palms can ring them.
- `neoforge/worldgen/LayeredPlateauChunkGenerator.java` (codec `sonariaworld:layered_plateau_desert`), biome
  `layered_plateau_desert.json`, preset `layered_plateau_desert.json`, lang entries, normal preset tag, and commands
  `/sonaria worldgen plateau [cellRadius]` and `/sonaria worldgen tunnel [cellRadius]` (jumps to nearest tunneled
  plateau). Both `arch_desert` and `layered_plateau_desert` appear in Create World.
- Temp offline preview tools: `PlateauPreview.java`, `PlateauTurntable.java`, `ErosionStat.java` (uncommitted).
- Density noise rule: for a fixed-scale noise, remap to [0,1], derive threshold from normal quantile
  (mean 0.50, sigma 0.11); density controls coverage/rarity, not feature scale.
