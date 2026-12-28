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
  each contour has a different organic shape; 3-5 main levels with unequal risers 6-16 blocks.
- Partial intermediate shelves between floors exist on selected risers at random heights, gated by a separate
  fixed-scale noise with density control (`SHELF_DENSITY=0.16`, `SHELF_CORE_DENSITY=0.04`, quantile thresholds).
- Flat terrace benches have small dry erosion from a clamped [0,1] noise (`erosionNoise01`), density-controlled
  (`EROSION_DENSITY=0.08`, `EROSION_CORE_DENSITY=0.02`, max depth 2): patch edges are 1 block deep, cores 2 blocks.
- Final 3D carve pass (`LayeredPlateauField.carvesAt` + `CarveGrid`, mirrored in `PlateauTurntable`): rare small
  caves on cliffs (`SMALL_CAVE_DENSITY=0.025`, depth 5), larger central-basin undercut erosion (`CENTRAL_EROSION_DENSITY=0.12`, depth 11), and near-top vertically elongated 3D erosion on top two levels (`TOP_EROSION_DENSITY=0.10`,
  inward edge grooves depth up to 8 + shallow 1-3 block interior top pits) to break the flat ring contour and top
  surface. All cutters keep a 3-block roof and 4-block solid wall margin via height-grid lookups; no through-holes.
  Carved blocks are AIR; heightmap plans stay unchanged (features fail to place on carved surface spots).
- In open mountain-free lowlands, ordinary Arch Desert terrain is reused: `ArchDesertField` base dunes/plan
  (including oases + water/materials) for non-plateau columns, plus Arch's `simpleReliefNear` sandstone hills/knobs
  and aprons overlaid only where `plan.archPlan()!=null`; none of Arch's large `ARCH` formations are used.
  `ArchDesertField.oasisAt` is cached. Generator/previews apply lowland aprons+rock after base terrain fill and
  `getBaseColumn` mirrors relief via `lowlandReliefTop`.
- Periodic flush small ponds on flat benches: grid 28, chance 0.70; validated/shrunk to fit flat patches; water
  level = bench top Y, basin 2-4 blocks deep, sand shore + clay deepest bottom; palms can ring them.
- `neoforge/worldgen/LayeredPlateauChunkGenerator.java` (codec `sonariaworld:layered_plateau_desert`), biome
  `layered_plateau_desert.json`, preset `layered_plateau_desert.json`, lang entries, normal preset tag, and command
  `/sonaria worldgen plateau [cellRadius]`. Both `arch_desert` and `layered_plateau_desert` appear in Create World.
- Temp offline preview tools: `PlateauPreview.java`, `PlateauTurntable.java`, `ErosionStat.java` (uncommitted).
- Density noise rule: for a fixed-scale noise, remap to [0,1], derive threshold from normal quantile
  (mean 0.50, sigma 0.11); density controls coverage/rarity, not feature scale.
