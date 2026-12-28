# Agent notes for SonariaMod

Read this before working in the repository. It is written for future coding-agent sessions so context does not
need to be rediscovered. Reply to the user in **Russian**; code, comments, commit messages and docs are English.

## Workflow rules

- Work only on branch `stonecutter`; the project has a single Stonecutter node `26.4-neoforge`.
- Commit completed work. Keep the working tree clean after commits.
- Quick compile: `.\gradlew.bat :26.4-neoforge:compileJava -x createMinecraftArtifacts --console=plain --no-daemon`.
  If a dev client is holding `versions/26.4-neoforge/build/moddev/artifacts/minecraft-patched-26.4.0.34-beta.jar`,
  full `build` can fail with AccessDenied; the command above avoids it. See §13 of `docs/WORLDGEN.md` for smoke tests.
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

Full engineering reference: **`docs/WORLDGEN.md`** — read it before touching worldgen. Quick orientation:

- `common/worldgen/ArchDesertField.java` is pure Java (no Minecraft imports): deterministic analytic height,
  mountain potential waves, oases, palette, formation sites (main 152-block grid, hills 66, knobs 30), cup
  envelopes, aprons, inverted anisotropic rock-scaffold (`NetworkLayers`), solid-fraction tuning and connectivity
  keep-mask. Offline preview tools live in `C:\Users\Ivan\AppData\Local\Temp\opencode\archpreview` (uncommitted).
- `neoforge/worldgen/ArchDesertChunkGenerator.java` fills chunks in order terrain → aprons → formation rock,
  maps material IDs to vanilla blocks, disables vanilla structures/carvers for the preset, provides calm spawn origin.
- `neoforge/worldgen/PalmTreeFeature.java`, `WorldgenRegistry.java`; datapack JSON under
  `src/main/resources/data/sonariaworld/worldgen/` and `data/minecraft/tags/worldgen/world_preset/normal.json`.
- Current visual/structural invariants: air > land in main envelopes (solid 30–48%, target 39%); no terracotta;
  tall formations use richer sandstone strata above a potential-dependent plain-sandstone base cut; repeated
  secondary-component check with temp `ConnDiag`; no tiny random noise holes/fragments. Medium additive and fine
  noise layers were removed to keep shapes broad; legacy fields in `NetworkLayers` are unused.
- Main formations appear only at mountain potential `p >= 0.28`; `p < 0.52` sites become plain-sandstone
  proto-mountain hills; potential also scales formation size/height, hill/knob chance/height, aprons and foothills.
