# Arch Desert world generation — engineering notes

This document is the persistent reference for the code-driven world generation in SonariaMod.
It describes what exists today (branch `stonecutter`, single `26.4-neoforge` Stonecutter node),
how the pieces fit together, which numbers are tuned, and what to watch out for when changing them.

## 1. Design goals and invariants

- The first custom biome is **Arch Desert** (`sonariaworld:arch_desert`): a desert of smooth dunes with
  continuous small/medium relief, rare large sandstone arch/cave-network mountains, and small closed oases.
- Terrain must be **analytic and deterministic per world seed**: each block/column is evaluated from
  `ArchDesertField`, so neighbouring chunks agree without cross-chunk communication or mutable world state.
- No high-frequency random surface noise: avoid tiny unwalkable holes/speckles and avoid detached floating
  rock fragments. Larger holes, vaults and arches are intentional. **Air must remain the larger share** of
  main formation envelopes (~30–48% solid, target 39%).
- **No terracotta** in any palette. The user's original plan never included terracotta; the palette is
  vanilla sandstone family + sand/red sand lenses. Custom sand/sandstone blocks are planned for later, but
  only once original textures exist (do not copy third-party textures). Until then, only vanilla blocks.
- Main formations must not read as isolated monoliths: they grow out of a broad **mountain potential**
  wave field, are scaled by it, sit on foothill-swollen terrain, have sandstone bases/aprons, and fade into
  plain-sandstone proto-mountain hills on the edges.
- Structures and vanilla carvers are deliberately disabled in the custom generator (empty flat
  `ChunkGeneratorStructureState`, `"carvers": []` in the biome) so vanilla noise cannot punch random holes.
- Biomes/features/presets are datapack JSON; the actual terrain algorithms live in pure Java so they can
  be previewed and tested offline without Minecraft.

## 2. File map

| Path | Role |
| --- | --- |
| `src/main/java/org/daylight/sonariaworld/common/worldgen/ArchDesertField.java` | Pure-Java analytic model: height, mountain potential, oases, materials, formation sites, cups, aprons, network rock scaffold, tuning, keep-mask. No Minecraft imports. |
| `src/main/java/org/daylight/sonariaworld/neoforge/worldgen/ArchDesertChunkGenerator.java` | NeoForge `ChunkGenerator`: material ID → `BlockState`, chunk fill order, `getBaseColumn`, spawn origin, empty structure state. |
| `src/main/java/org/daylight/sonariaworld/neoforge/worldgen/PalmTreeFeature.java` | Custom `sonariaworld:palm_tree` feature made from vanilla blocks near oasis/pond water. |
| `src/main/java/org/daylight/sonariaworld/common/worldgen/LayeredPlateauField.java` | Pure-Java analytic model for the **Layered Plateau Desert** variation: dunes, nested noisy terrace potential, unequal risers, rare intermediate shelves, density-controlled dry erosion, flush bench ponds. |
| `src/main/java/org/daylight/sonariaworld/neoforge/worldgen/LayeredPlateauChunkGenerator.java` | Chunk generator for the plateau variation (`sonariaworld:layered_plateau_desert`); shared palette/states, empty structures, no carvers. |
| `src/main/java/org/daylight/sonariaworld/neoforge/worldgen/AllModBiomesBiomeSource.java` | Dynamic biome source (`sonariaworld:all_mod_biomes`) that automatically includes every `sonariaworld:*` datapack biome in chunk-aligned 512x512-block regions. |
| `src/main/java/org/daylight/sonariaworld/neoforge/worldgen/CombinedSonariaChunkGenerator.java` | Combined world generator (`sonariaworld:all_biomes`) routing each chunk/column to the matching biome terrain generator and applying global rivers. |
| `src/main/java/org/daylight/sonariaworld/common/worldgen/RedwoodsField.java` | Pure-Java Redwoods model: rolling brown-green forest hills, organic ponds, tilted primitive mountains (cylinders + rounded slab boxes, smooth union/rounded edges), spacious through-caves + chambers + cave pools, border height blending. |
| `src/main/java/org/daylight/sonariaworld/common/worldgen/RiverField.java` | Pure-Java unbounded river network: warped noise level-set rivers, thin/wide width variation, small noise islands, sparse bridge sites. |
| `src/main/java/org/daylight/sonariaworld/neoforge/worldgen/RedwoodsChunkGenerator.java` | Chunk generator for `sonariaworld:redwoods`; fills forest/mountain/cave materials, calls shared `RiverCarver`, adds seagrass/lily pads to forest ponds. |
| `src/main/java/org/daylight/sonariaworld/neoforge/worldgen/RiverCarver.java` | Applies `RiverField` to a terrain-filled chunk (channel bed/water, banks with smooth cut/fill, islands, bridges, forest riparian plants); used by Redwoods standalone and combined all-biomes generator. |
| `src/main/java/org/daylight/sonariaworld/neoforge/worldgen/RedwoodTreeFeature.java` | Vanilla-block redwood/conifer feature: single-trunk conifers + giant 2x2 redwoods with layered persistent spruce-leaf cones. |
| `src/main/java/org/daylight/sonariaworld/neoforge/worldgen/RedwoodBushFeature.java` | Vanilla-block persistent azalea/flowering-azalea understory bush feature. |
| `src/main/java/org/daylight/sonariaworld/common/worldgen/SwampField.java` | Pure-Java Swamp model: raised bog basin (fixed `WATER_Y=80`), tangled shallow channels/pools + mossy islands, surface crystal clusters, worm-tunnel cave network with lit chambers/rooms, spiral ramp entrances, pure material IDs. |
| `src/main/java/org/daylight/sonariaworld/neoforge/worldgen/SwampChunkGenerator.java` | Chunk generator for `sonariaworld:swamp`: terrain/water fill, cave lights, bottom-slab spiral ramp steps, lily pads/seagrass, `RiverCarver` `BankStyle.SWAMP`, spawn origin. |
| `src/main/java/org/daylight/sonariaworld/neoforge/worldgen/SwampTreeFeature.java` | Vanilla-block swamp tree feature: dark crooked trunks, lumpy persistent dark-oak umbrella canopies, hanging chain-and-froglight bulbs, buttress roots, rare colossal root crystals. |
| `src/main/java/org/daylight/sonariaworld/neoforge/worldgen/SwampMushroomFeature.java` | Vanilla-block giant glowing swamp mushrooms (teal warped-wart/sea-lantern or red mushroom-block caps on stems). |
| `src/main/java/org/daylight/sonariaworld/neoforge/worldgen/SwampBushFeature.java` | Vanilla-block persistent azalea/flowering-azalea shrub dome with sparse moss-carpet skirt. |
| `src/main/java/org/daylight/sonariaworld/neoforge/worldgen/WorldgenRegistry.java` | Registers chunk generator codecs (`arch_desert`, `layered_plateau_desert`, `redwoods`, `tundra`, `swamp`, `all_biomes`), biome source, and feature types (`palm_tree`, `redwood_tree`, `redwood_bush`, `tundra_tree`, `swamp_tree`, `swamp_mushroom`, `swamp_bush`). |
| `src/main/java/org/daylight/sonariaworld/SonariaWorldNeoForge.java` | Mod entry point; calls `WorldgenRegistry.register(modEventBus)`. |
| `src/main/java/org/daylight/sonariaworld/neoforge/commands/SonariaCommands.java` | `/sonaria worldgen arch|oasis|plateau|tunnel|waterfall|redwood|redwoodpond|tundra|swamp [cellRadius]` teleports for in-game inspection. |
| `src/main/resources/data/sonariaworld/worldgen/biome/arch_desert.json` | Biome attributes, empty carvers, ore + desert vegetation features including `sonariaworld:palm_tree`. |
| `src/main/resources/data/sonariaworld/worldgen/biome/layered_plateau_desert.json` | Biome JSON for the plateau variation (same desert ores/vegetation + palm feature, empty carvers). |
| `src/main/resources/data/sonariaworld/worldgen/biome/redwoods.json` | Redwoods biome JSON: forest/tundra mobs, brown-green grass/foliage color overrides, no carvers, ores, redwood tree/bush features, vanilla tall grass/ferns/flowers/berry bushes/sugar cane. |
| `src/main/resources/data/sonariaworld/worldgen/biome/swamp.json` | Swamp biome JSON: swamp music, frog/bogged/slime spawns, teal water/grass/foliage colors, no carvers, ores, glow lichen, swamp tree/mushroom/bush features + vanilla swamp ferns/flowers/mushrooms/firefly bush in cycle-safe order. |
| `src/main/resources/data/sonariaworld/worldgen/biome/extinct_volcano.json` | Extinct Volcano biome JSON: basalt-deltas music/ash particles, dark fog/sky/water/grass colors, goat/bat/hostile spawns, no carvers, identical ore sequence + `glow_lichen` only in decoration (cycle-safe subset; interior trees/talc/glow are placed by chunk generator). |
| `src/main/resources/data/sonariaworld/worldgen/world_preset/arch_desert.json` | Isolated test preset `sonariaworld:arch_desert` (Overworld fixed biome + custom generator; Nether/End vanilla). |
| `src/main/resources/data/sonariaworld/worldgen/world_preset/layered_plateau_desert.json` | Isolated test preset `sonariaworld:layered_plateau_desert` (Overworld fixed biome + plateau generator; Nether/End vanilla). |
| `src/main/resources/data/sonariaworld/worldgen/world_preset/redwoods.json` | Isolated test preset `sonariaworld:redwoods` (Overworld fixed biome + redwoods generator; Nether/End vanilla). |
| `src/main/resources/data/sonariaworld/worldgen/world_preset/tundra.json`, `swamp.json`, `extinct_volcano.json` | Isolated test presets `sonariaworld:tundra` / `sonariaworld:swamp` / `sonariaworld:extinct_volcano` (Overworld fixed biome + matching generator; Nether/End vanilla). |
| `src/main/resources/data/minecraft/tags/worldgen/world_preset/normal.json` | Ordered Create World presets: `all_biomes`, `extinct_volcano`, `swamp`, `tundra`, `redwoods`, `layered_plateau_desert`, `arch_desert`, then vanilla. |
| `src/main/resources/data/sonariaworld/worldgen/feature/palm_tree.json`, `.../placed_feature/palm_tree.json` | Palm feature + placement: 4 attempts, in-square, `OCEAN_FLOOR_WG` heightmap, biome filter. |
| `src/main/resources/data/sonariaworld/worldgen/feature/redwood_tree.json`, `redwood_bush.json`, placed counterparts | Redwood tree/bush feature + placement JSON (tree count 3, bush count 5, in-square, `OCEAN_FLOOR_WG`). |
| `src/main/resources/data/sonariaworld/worldgen/feature/swamp_tree.json`, `swamp_mushroom.json`, `swamp_bush.json`, placed counterparts | Swamp feature + placement JSON (tree count 3, mushroom count 2, bush count 4, in-square, `OCEAN_FLOOR_WG`). |

Registries: chunk generator codec ids `sonariaworld:arch_desert`, `sonariaworld:layered_plateau_desert`,
`sonariaworld:redwoods`, `sonariaworld:tundra`, `sonariaworld:swamp`, `sonariaworld:all_biomes`; feature type ids
`sonariaworld:palm_tree`, `sonariaworld:redwood_tree`, `sonariaworld:redwood_bush`, `sonariaworld:tundra_tree`,
`sonariaworld:swamp_tree`, `sonariaworld:swamp_mushroom`, `sonariaworld:swamp_bush`; biomes
`sonariaworld:arch_desert`, `sonariaworld:layered_plateau_desert`, `sonariaworld:redwoods`,
`sonariaworld:tundra`, `sonariaworld:swamp`; world presets `sonariaworld:arch_desert`,
`sonariaworld:layered_plateau_desert`, `sonariaworld:redwoods`, `sonariaworld:tundra`, `sonariaworld:swamp`,
`sonariaworld:all_biomes` (all in the normal world-preset tag, lang keys in `en_us.json`).

## 3. Coordinate system and material IDs

- World Y range: `MIN_Y = -64`, `GEN_DEPTH = 384`, `MAX_Y = 319`, `SEA_LEVEL = 63`.
- Terrain height is evaluated at integer `(x, z)`; formation tests use block centers `(x + 0.5, y + 0.5, z + 0.5)`.
- Deterministic PRNG per site: SplitMix-style `SiteRandom` seeded by `mix(seed, SALT, cellX, cellZ)`, then
  combined with an extra salt constant. Noise: custom seeded permutation-table 2D/3D gradient noise
  (`SeedNoise.noise2()` scaled by 1.35, `noise3()` by 1.2), with separate `NOISE_SALT` for the global field.
- Site caches (`formationCache`, `hillCache`, `knobCache`) are `ConcurrentHashMap<Long, Optional<Formation>>`
  keyed by `(cellX << 32) ^ (cellZ & 0xFFFFFFFFL)`, cleared at 1024 entries. Formations are deterministic, so
  cache eviction only costs recomputation (tuning/keep-mask is part of `computeFormation`).

Material IDs in `ArchDesertField` (mapped in `ArchDesertChunkGenerator.STATES`):

| ID | Constant | Vanilla block |
| --- | --- | --- |
| 0 | `AIR` | air |
| 1 | `BEDROCK` | bedrock |
| 2 | `STONE` | stone |
| 3 | `RED_SAND` | red sand |
| 4 | `SAND` | sand |
| 5 | `SANDSTONE` | sandstone |
| 6 | `RED_SANDSTONE` | red sandstone |
| 7 | `SMOOTH_SANDSTONE` | smooth sandstone |
| 8 | `CUT_SANDSTONE` | cut sandstone |
| 9 | `SMOOTH_RED_SANDSTONE` | smooth red sandstone |
| 10 | `CUT_RED_SANDSTONE` | cut red sandstone |
| 11 | `WATER` | water |
| 12 | `CLAY` | clay |

`formationMaterial()` chooses `sandstoneMaterial()` for `simple` relief (hills/knobs) and for every block
below `Formation.sandstoneBaseCut(x, z)`; above that cut, main formations use `strataMaterial()`. The cut is
`main.baseY + main.height * (0.14 + 0.34 * (1 - potential))` plus ±2.5 blocks of low-frequency noise, so
low-potential edge formations and bases blend as plain sandstone while large mountains keep richer layers.

Palettes:
- `STRATA_MATERIALS` + `STRATA_THICKNESS` (period 31): alternating red sandstone, sandstone, smooth sandstone,
  thin red-sand/sand lenses, cut sandstone, smooth red sandstone, cut red sandstone.
- `SANDSTONE_MATERIALS` + `SANDSTONE_THICKNESS` (period 23): plain sandstone, smooth sandstone, red sandstone,
  cut sandstone (no terracotta, no sand lenses).
- Both use vertically banded lookup tables with gentle low-frequency Y offset noise (`strataMaterial`:
  3.4 + 1.0 amplitude; `sandstoneMaterial`: 2.6 + 0.8).

`materialAt(...)` (convenience sampler for previews/diagnostics) does **not** reproduce the generator's
`formationMaterial` base-cut/simple logic — it always returns `strataMaterial` for rock. The real chunk
generator uses `formationMaterial`.

## 4. Base terrain and mountain potential

`baseHeight(x, z)` = `baseHeightCont(x, z)` (range roughly 50..90 before foothills):

1. Domain warp: `wx = x + 34*fbm2(x*0.0034+11.3, z*0.0034-7.1, 2)`, `wz` similarly (different offsets).
2. Broad dunes: `70 + 15*fbm2(wx*0.0042, wz*0.0042, 3) + 4.2*fbm2(wx*0.0105+41.7, wz*0.0105-17.3, 2)`.
3. Dune ridge: `2.6*((1-|noise2(wx*0.021+9.1, wz*0.021+3.3)|) - 0.55)`.
4. Hummocky micro-relief: `2.3*(((1-|noise2(wx*0.047+21.3, wz*0.047-9.7)|)^2) - 0.38) + 1.15*noise2(wx*0.091-3.1, wz*0.091+14.2)`.
5. Foothill swell driven by mountain potential `p`:
   `p*(11.0 + 5.5*noise2(x*0.006+9.4, z*0.006-3.6)) + p*2.5*noise2(x*0.018-14.2, z*0.018+8.7) + p*p*3.0`.
   This raises the terrain smoothly by several blocks on transition slopes and up to ~15–18 in mountain cores.

`mountainWave(x, z)` is a sum of stretched, rotated gradient-noise waves plus a spatial amplitude envelope:
- Rotated bases: `u1 = 0.86x + 0.51z, v1 = -0.51x + 0.86z`, `u2 = 0.42x - 0.91z, v2 = 0.91x + 0.42z`.
- `a = noise2(u1*0.0014 + 13.7, v1*0.0030 - 8.3)` (main wave, stretched along u1),
  `b = noise2(u2*0.0040 - 21.1, v2*0.0058 + 5.7)`,
  `c = noise2(x*0.0105 + 31.3, z*0.0105 - 17.9)`,
  `d = noise2(u1*0.0008 - 3.1, v1*0.0052 + 7.7)` (long ridge wave).
- Envelope `clamp(0.72 + 0.55*noise2(x*0.0016 + 41.7, z*0.0016 - 12.3), 0.35, 1.25)` varies amplitude along
  the same wave layer (not a pure sine).
- `mountainWave = envelope*(0.42a + 0.22b + 0.10c + 0.26d) + 0.05`.

`mountainPotential(x, z) = smoothstep(-0.10, 0.20, mountainWave(x, z))` in `[0, 1]`.
Approximate coverage with seed 12345 over ±600 blocks: `p >= 0.28` ~52%, `p >= 0.52` ~34%,
`p >= 0.70` ~23%, `p >= 0.85` ~14%; mean ~0.38.

Potential affects:
- Main formations: skipped below `p = 0.28`; `ramp = 0.22 + 1.20 * p^1.35` multiplies radii and (extra `*1.5`)
  height; below `p = 0.52` the site becomes a `simple` `HILL` proto-mountain instead of a cave-network formation.
- Hills: chance `min(0.95, HILL_CHANCE * (0.66 + 0.78*p))`, height `*(0.68 + 0.85*p)`.
- Knobs: height `*(0.78 + 0.40*p)`.
- Aprons: hill scale `0.75 + 0.65*p`, knob scale `0.85 + 0.35*p`, main formation scale `0.82 + 0.36*p`.
- Sandstone base cut: rises with potential (lower percentage of height stays plain sandstone in big mountains).

## 5. Oases

- Grid: `OASIS_CELL = 120`, `OASIS_CHANCE = 0.42`, center jitter +20; size classes: 46% radius 7..10, 28% 10..15,
  13% 15..21, 13% large lakes 22..28; aspect 0.62..1.08, random rotation. Large lakes reach ~40-50 blocks across.
- Organic shoreline: `shapeDistance(px, pz)` warps the normalized ellipse radius with two low-frequency noise terms
  (`0.15*noise2(0.080x) + 0.07*noise2(0.190x)`), giving bays, peninsulas and irregular shores like the reference
  desert ponds. `Oasis.distance(x, z)` samples it at block centers.
- Water level: `floor(min baseHeight on 32 rim points at 1.48*radius) - 1`; floor height
  `min(waterLevel - 2.4, centerHeight - 0.6)`.
- Basin profile: inside `s < 0.86` the bottom slopes from `floorY` toward a shallow water rim (`waterLevel - 0.9`);
  `0.86..1.04` rises to a low sandy bank clamped to `waterLevel..waterLevel+2.6` (flush shore); `1.04..1.6` never drops below
  `max(base, waterLevel)` (no leaks down dunes); `1.6..OASIS_HEIGHT_INFLUENCE=2.0` blends smoothly back to the
  original dune. Water is placed only for `s < OASIS_INFLUENCE = 1.6` when the solid top is below `waterLevel`.
- Oasis materials (`s < 1.12`): top 2 blocks sand, clay at depth >=1 inside `s < 0.75`, sandstone depth 3..4,
  strata below. Outer shore (`1.12 <= s < 1.6`): sand cap depth <=2, sandstone depth 3..4, then strata.
- `avoidanceRadius = max(radius, radius*aspect)*1.7 + 4.0 (+10 with arch)`; formations are rejected if any cup
  ellipse overlaps an oasis avoidance ellipse or the formation apron thickness at the oasis center exceeds 0.35.
- Common oasis rockwork (all oases): `OASIS_ARCH_CHANCE = 0.55` gives a full bank-to-bank sandstone arch
  (`OasisArch.Kind.ARCH`, `shapeDistance >= 1.08` endpoints, parabolic arc with `rise` scaling mildly with span,
  slight plan-view bow, elliptical cross-section `halfWidth 1.15..1.8`, `halfHeight 0.85..1.3`, flared legs, mild
  lumpy noise). `OASIS_NOISE_SPUR_CHANCE = 0.33` instead picks `Kind.NOISE_SPUR`: a one-sided curved anchor rib
  reaching 58..76% of the way across the pond, surrounded by **flattened anisotropic noise sheets** from two crossing
  families (y frequency scaled 1.9..2.6x so rock plates are horizontally broad and vertically thin, slab half-width
  0.16..0.30, envelope ~4.8*halfWidth wide by 3.4*halfHeight high, tapered toward the free tip). This adds small
  floating/shelf-like pieces of Arch Desert-style scaffold noise in the air over the water. The remaining 12% of oases
  stay plain. Both kinds are placed only into air/water so they rest on existing banks without replacing terrain;
  material is `strataMaterial`.
- Shared by both desert variants: `LayeredPlateauField` reuses `ArchDesertField` for all open lowland columns, so these
  larger organic oases and their rock arches appear in Arch Desert and in Layered Plateau lowlands alike. Layered
  generator applies arches only to columns with `archPlan != null` (not plateaus/bench ponds).
- Generator queries `oasesNear` with a 4-block margin around the chunk (`OASIS_QUERY_MARGIN = 90` in field) and
  marks water positions for post-processing. `/sonaria worldgen oasis` looks across the rockwork when one is present
  and reports whether it is an arch or a noise-sheet spur.

## 6. Column terrain materials

For non-oasis terrain:
1. `y <= MIN_Y + 3`: bedrock probability: y=-64 always, y=-63 65%, y=-62 35%, y=-61 12% (hash-based).
2. `y < STRATA_MIN_Y (28)`: stone.
3. Slope exposure: gradient of smooth `baseHeight` at `(x±1)`/`(z±1)`; if `slope + rockBias > 0.66`
   (`rockBias = 0.10*noise2(x*0.017+3.7, z*0.017-8.2)`) and not in an oasis, the column exposes
   `strataMaterial` instead of sand.
4. Otherwise sand cap of depth `2 + floor(0.5+0.5*noise2(x*0.045+11, z*0.045-4)) * 2.4` (i.e. 2..4 blocks)
   with material `paleSandMaterial`: `SAND` if
   `0.62*noise2(x*0.0072+51.3, z*0.0072-19.1) + 0.38*clamp((baseHeight-72)/10,-1,1) + 0.22*noise2(x*0.021-13, z*0.021+7) > 0.22`,
   else `RED_SAND`.
5. Below the cap: `strataMaterial`.

## 7. Formation sites

Three independent Poisson-like grids, each site jittered inside its cell:

| Grid | Cell | Chance | Center jitter | Include margin | Notes |
| --- | --- | --- | --- | --- | --- |
| Main (`ARCH`) | 152 | 0.88 (then `p >= 0.28` gate) | ±20 | 132 | Styles CUP/FIN/MESA, satellites, network scaffold |
| Hill (`HILL`) | 66 | 0.42 (scaled by potential, cap 0.95) | ±16 | 72 | Simple plain-sandstone medium hills |
| Knob (`KNOB`) | 30 | 0.62 | ±10 | 50 | Simple plain-sandstone small bumps |

`formationsNear(minX, minZ, maxX, maxZ)` iterates all three grids (with their margins) and returns formations
whose expanded bounding box intersects the requested XZ box. `nearestFormation` searches only main `ARCH`
cells; `nearestOasis` searches oasis cells.

Main formation (`computeFormation`):
- After potential gate: style roll `<0.55` CUP (`radiusU 18..30`, `radiusV 14..23`, `height 24..40`,
  `topExp 2.6..3.8`), `<0.80` FIN (`25..36`, `9..14`, `22..34`, `2.4..3.3`), else MESA (`22..34`, `17..28`,
  `16..26`, `3.8..5.4`).
- `sizeScale = (0.80..1.20) * ramp`; multiplies `radiusU`, `radiusV`, and `height * 1.5`.
- Yaw: gentle regional noise bias + random half-turn.
- Base terrain height at center = `baseHeightCont(centerX, centerZ)`.
- If `p < 0.52`: returns `Formation(style=HILL, main, no satellites, simple=true, potential)`, rejected if it
  overlaps an oasis. (This is the plain-sandstone proto-mountain ring.)
- Otherwise creates 0..3 satellites: 25% none, 40% one, 25% two, 10% three. Each satellite is either:
  - **tier** (45%): embedded on the flank at 0.30..0.68 of main height, base at `mainBase + height*level`,
    not ground-rooted (closes underneath), radii 0.45..0.75 of main radii, height 0.26..0.46 of main;
  - **ground-rooted** (55%): at 0.48..0.88 of directional main radius from center, height 3.6..7.0 (75%) or
    7.0..12.0 (25%), radii ~1.25..2.3× height, base at local terrain height.
- Rejects if apron/cups overlap an oasis.
- Calls `tuneCarving(field, rng)` (network formations only), then `buildKeepMask(formation, 3)`.

Simple formations (`HILL`, `KNOB`, and proto-mountains) have `network = null` and use `SculptLayers`:
- Main cup plus optional single sibling hill (35% of normal hills; 45%..70% of hill height, offset 0.55 of max radius).
- `SculptLayers` planetary/rib/surface wavelengths scaled from mean radius; value
  `large + 0.28*mid + 0.05*small`; solid iff `g > carveOffset + carveStrength * n`.
  Knob carve strength 0.25..0.50 / offset 0.04..0.11; hill 0.75..1.20 / 0.12..0.24.
- Hills/knobs have no network noise and no cavities (except cup overlap/waviness), only external cup shape.

### Cup primitive

`Cup` is an upside-down rounded cup / elliptical paraboloid with `topExp` controlling profile:
- Horizontal footprint at relative height `t = (y - baseY - topWave)/height`:
  `s = (1 - |t|^topExp)^(1/topExp)`; radii `radiusU*s, radiusV*s`; rooted cups extend below baseY with full
  footprint, tier cups close below at `t <= -1`.
- Top waves: 4 sine components (u, v, diagonal large, diagonal small/fine) displace the top height.
- Four independent side waves (`+u, -u, +v, -v`), 3 sine terms each (tangential + vertical wave), plus per-side
  bias; weighted by directional quadrant weights in `margin()`. Side amplitudes scale with min radius.
- `margin()` returns signed pre-noise margin in blocks (positive inside), clamped far outside reach ellipse;
  `preCarveG()` normalizes the best margin over all cups by `cup.charSize = max(1, min(minRadius, height))`,
  using a 6-block noise allowance. Union of cups -> max normalized margin.
- Formation bounds: per-cup extent + apron reach + 3 blocks horizontally; rooted cups extend 30 blocks down,
  unrooted close below; top + 3.

Tier satellites and merged cup envelopes create overhanging shoulders/arches. Note: all rock must pass
`g` (network gate starts near `g > 0.03 + 0.22*mask`) and `contains()` requires `g > -0.25`.

## 8. Main formation rock: inverted network scaffold

Main formations do **not** carve a solid cup; the cup union is just an allowed-space envelope. Inside it,
`NetworkLayers.isRock(noise, g, x, y, z)` builds rock from anisotropic noise sheets:

1. **Scaffold:** `families = 2` (70%) or `3` (30%). For each family:
   - horizontal wavelength `clamp(size*(1.45..2.30), 34, 74)` where `size = 0.5*(radiusU + radiusV)`;
   - `yScale = 1.90..2.45` (vertical stretch in noise space ⇒ vertical wavelength ~`horiz / yScale`,
     i.e. horizontally stretched, vertically compressed rock sheets);
   - random orientation angle; noise coords `u=(x cos + z sin + offX)*freq`, `v=(-x sin + z cos + offZ)*freq`,
     `n = noise3(u, (y+offY)*freq*yScale, v)`;
   - band contribution `s = width - |n|` with `width = 0.125..0.180`; scaffold score = `max(s)` across families.
2. **Allowed-space gate + window mask:** low-frequency `mask = noise3((x+off)*carveMaskFreq,
   (y+off)*carveMaskFreq*1.2, (z+off)*carveMaskFreq)` with
   `carveMaskFreq = 1 / clamp(size*(1.30..2.10), 30, 70)` (λ ≈ 30–70 blocks).
   - If `g <= 0.03 + 0.22*mask` → not rock. This makes the outer boundary irregular/noisy instead of a clean cup rim.
3. **Sparse subtractive windows:** when `mask > carveMaskThreshold` (`0.06..0.16`), evaluate a large oriented
   band (`carveFreq = 1/clamp(size*(0.80..1.25), 22, 44)`, `carveY = 1.40..1.70`,
   `carveWidth = 0.065..0.110`). If `cut = carveWidth - |cn| > 0`, subtract `cut` from the scaffold score.
4. Rock iff `score > shift` (plus `g` gate). `shift` is the global density knob.

Important: the medium additive band and fine edge noise were **removed** in commit `8bbc655` to get larger,
cleaner shapes; their fields (`add*`, `fine*`) still exist and are randomized/snapshotted/restored only for
state-vector compatibility, but `isRock` does not read them. Do not re-enable them without checking visual noise;
the user explicitly complained about small-scale noise/raggedness.

### Tuning and connectivity

- `Formation.contains`: bounds check → `g = preCarveG` (reject `<= -0.25`) → `network.isForbidden()` →
  `solidWithG` (`network.isRock` or `SculptLayers` for simple).
- `tuneCarving` only for non-simple network formations:
  - target solid fraction of pre-carve cup volume: `TARGET_SOLID_FRACTION = 0.39`, accepted window
    `[MIN_SOLID_FRACTION=0.30, MAX_SOLID_FRACTION=0.48]`;
  - `sampleSolidFraction` samples XZ step 6, Y step 5, only `g > 0`, from `ground+2` to highest cup top;
  - inner loop up to 8 attempts adjusts `network.shift` by `clamp((fraction-target)*0.9, -0.045, 0.045)` (min
    step 0.006), clamped to `[-0.14, 0.42]`; stops when fraction is inside the window;
  - outer loop up to 10 offset rerolls (`randomizeOffsets`), scoring best state by out-of-window penalty plus
    `floatingFraction(step 3)`; accepts early if in window and floating `<= 0.004`; restores best snapshot.
- `buildKeepMask(step 3)`: flood-fills solid samples on a coarse 3-block grid (including a slight `g > -0.25`
  relaxation) and marks the largest connected component as keep (`1`), all other solid components as forbidden
  (`2`). `isForbidden` only rejects points whose containing coarse cell is `2`; fine components thinner than
  the 3-block sampling can still exist in theory. `ConnDiag` measured worst secondary component ~0.8–1% after
  this, acceptable but worth rechecking after generator changes.
- `floatingFraction` is a diagnostic on a grid with given step (step 3 used by tuner).

Tuning knobs, in order of impact:
- Bigger/cleaner sheets: increase `horiz` bounds (currently 34..74) and/or `yScale`; decrease width slightly.
- More/less rock: adjust `TARGET_SOLID_FRACTION` (keep air > land) or tune the `shift` clamp; remember target is
  fraction of **pre-carve cup volume with g > 0**, not world volume.
- Larger windows: increase `carveWidth`, lower `carveMaskThreshold`, or lengthen `carveHoriz`.
- More blobby/irregular boundary: increase the `0.22*mask` gate term or lower gate constant `0.03`.
- More connected/less floaters: lower step in keep mask (cost) or strengthen scaffold width/shift.

## 9. Aprons (smooth base blending)

Every formation (main, hill, knob, proto) adds a smooth, noise-lobed sandstone apron above local terrain:
- `apronWidth`: main 16..28 × (0.82+0.36p), hill 8..16 × (0.75+0.65p), knob 4..8 × (0.85+0.35p).
- `apronHeight`: main 4.5..9.0, hill 2.5..5.5, knob 1.2..2.7 (same potential scales).
- `apronFreq = 1/(10..20)` main, `1/(6..12)` hill, `1/(4..8)` knob.
- For horizontal distance `dOut` outside the nearest cup base ellipse, local width is
  `apronWidth*(0.78 + 0.45*n1 + 0.20*n2)` clamped ≥ 0.25×, smoothstep falloff to 0 at `dOut >= localWidth`;
  thickness = `apronHeight * smoothstep * lobes`, lobes `clamp(0.72+0.36*n2, 0.35, 1.15)`.
- Generator fills apron only above terrain surface (not through oasis water) up to
  `floor(terrainTop + apronThickness)`; top block uses local dune `plan.sandMaterial()`, interior uses
  `sandstoneMaterial()`. Apron is included in formation bounds (`apronReach = width*1.35 + 3`).
- `overlapsOasis` rejects formations whose apron thickness at oasis center > 0.35.

## 10. Chunk generator flow

`ArchDesertChunkGenerator` (`MapCodec` with `biome_source` only):
1. `createState` returns flat/empty structure state (`Stream.empty()` structure sets) — no vanilla structures.
2. `getOrigin`: scans main formation cells in rings up to 4, picks first whose 3×3 neighborhood has no main
   formation and whose 80×80 center area has no oasis (calm spawn); falls back to `ChunkPos.ZERO`.
3. `buildTerrain` runs `buildChunk(chunk, seed)` async on `Util.backgroundExecutor().forName("sonariaArchDesert")`.
   Creates a fresh `ArchDesertField(seed)` per chunk (no shared state), gathers `oasesNear` (chunk ±4) and
   `formationsNear` (chunk only), then:
   - **Step 1 terrain:** for every column `(x,z)`, compute `ColumnPlan`; fill `y = MIN_Y .. max(topSolid, waterLevel)`
     with `terrainMaterial`; skip air; mark water for post-processing.
     Because formation rock is only filled above `topSolid` (or water level), earth below is untouched.
   - **Step 2 aprons:** for each formation intersecting chunk, `extra = floor(apronThickness(x+0.5,z+0.5))`; fill
     `surface+1 .. min(MAX_Y, surface+extra)` skipping water columns. Top block = `plan.sandMaterial()`,
     rest = `sandstoneMaterial`.
   - **Step 3 rock:** for each formation in chunk bounds, loop `x,z` in its box and `y = max(bounds.minY, surface+1) .. bounds.maxY`
     (surface raised to waterLevel for water columns); if `formation.contains(x+0.5, y+0.5, z+0.5)` set block to
     `formationMaterial(formation, x, y, z)`.
   `setBlock` guards `isOutsideBuildHeight` and uses `SANDSTONE` fallback for null states.
4. `getBaseColumn` mirrors steps for vanilla heightmap/feature queries: builds terrain + formation rock + apron
   max thickness, sets fluid for water and solid flags for everything else. Used by features/palms/teleports.
5. `spawnOriginalMobs` runs vanilla `NaturalSpawner.spawnMobsForChunkGeneration`.
6. Sea level 63, minY -64, gen depth 384, `getSpawnHeight` 76; debug screen shows
   `arch_desert (sculpted cup formations + aprons + hills + knobs + oases)`.

## 11. Biome features and palms

- `data/sonariaworld/worldgen/biome/arch_desert.json`: `"carvers": []`; features list has ores in step 6 and
  desert vegetation in step 9: `patch_dry_grass_desert`, `patch_dead_bush_2`, `patch_cactus_desert`,
  `patch_sugar_cane_desert`, plus custom `sonariaworld:palm_tree` (4 attempts, in-square, `OCEAN_FLOOR_WG`,
  biome filter). No lakes/springs or other surface features, to keep the analytic terrain clean.
- `PalmTreeFeature` (pure vanilla blocks): requires sand below origin, air at origin, any water within radius 7
  and dy -5..0, no existing stripped jungle log within ±4 horizontal / 0..8 vertical. Trunk: 6..8 blocks,
  curved by quadratic lean 1.2..2.6 blocks in random direction, `STRIPPED_JUNGLE_LOG` axis Y. Crown + 8 frond
  rays (alternating length 4/3) of `JUNGLE_LEAVES` with distance 1, persistent true; leaves only replace air.
  This makes palms ring oasis ponds naturally without needing a custom tree decorator.

## 12. Preview and QA tools

All preview tooling is deliberately **uncommitted** in the temp directory
`C:\Users\Ivan\AppData\Local\Temp\opencode\archpreview` (Git Bash/open-code temp). Recompile after field edits:

```powershell
$tmp = "C:\Users\Ivan\AppData\Local\Temp\opencode\archpreview"
javac -d "$tmp\classes" `
  src\main\java\org\daylight\sonariaworld\common\worldgen\ArchDesertField.java `
  "$tmp\Preview.java" "$tmp\ConnDiag.java" "$tmp\TurntablePreview.java"
```

- `java -Xmx2G -cp "$tmp\classes" Preview <seed> <outDir> <size>` — top-down map (`map_<seed>.png`) + stats:
  formation counts/styles, solid fraction range/mean, overhang columns, knob/hill counts, oasis check
  (`sites`, `dry=0`, `waterCols`, `leaksOutsideInfluence=0`).
- `java -Xmx2G -cp "$tmp\classes" ConnDiag <seed> <step>` — per-formation secondary connected-component fraction
  (worst `worstSecondComp`).
- `java -Xmx2G -cp "$tmp\classes" TurntablePreview <seed> <outDir> <views> <pitch> <targetFrac> <pxPerBlock> <tag> [cellX cellZ]`
  — 8-view (or N-view) raycast turntable contact sheets: `tt_<seed>_<style>_<tag>.png`, low pitch 12° and high
  pitch 55° are the standard sanity pair (`targetFrac` 0.24 low / 0.40 high, `pxPerBlock` 4.6).
- `PotStat.java` — mountain potential coverage stats over ±600 blocks; `NoiseStat.java` / `Dbg.java` /
  `IsoPreview.java` optional diagnostics.
- In-game: `/sonaria worldgen arch|oasis|plateau [cellRadius]` teleports to a viewpoint near nearest main formation
  (accepts only main `ARCH` formations), oasis, or layered plateau; `/locate biome sonariaworld:arch_desert` and
  `/locate biome sonariaworld:layered_plateau_desert` work because preset uses fixed biome source.

Visual acceptance checklist before commit:
- low-pitch turntable looks like connected arch/vault/mountain masses with large openings, no confetti noise;
- high-pitch shows integrated aprons/foothills and proto-mountain hills, not isolated cylinders;
- preview map has air > land in envelopes, solid ~30–48% (target ~39%), no dry oasis/leaks;
- `ConnDiag` secondary components near zero (ideally <1–2%);
- compile passes; working tree contains only intended source/resources/docs.

## 13. Build, smoke test, and known state

Quick compile (avoid touching patched dev-client jar):

```powershell
.\gradlew.bat :26.4-neoforge:compileJava -x createMinecraftArtifacts --console=plain --no-daemon
```

If a dev client holds `versions/26.4-neoforge/build/moddev/artifacts/minecraft-patched-26.4.0.34-beta.jar`,
full `build` can fail with AccessDenied; quick compile avoids that. Earlier dedicated-server smoke tests
(before later scaffold changes) created the `arch_desert` preset world, `/locate biome` worked, 25 forceloaded
chunks generated/saved without errors, and region JSON confirmed biome/blocks/palms. Re-run a server smoke
test after structural generator changes when practical (`run/server.properties` was restored; test world/eula
cleaned up after prior runs).

Current known caveats:
- `SculptLayers` and `Cup` predate the network scaffold; Javadoc/comments have been refreshed to current behavior.
- `NetworkLayers` still carries unused `add*`/`fine*` fields (snapshotted/restored); don't assume they affect terrain.
- `buildKeepMask` is coarse (step 3); tiny secondary fragments may mathematically exist below coarse resolution.
- `materialAt` preview helper always returns strata for rock (does not apply `simple`/base-cut); use
  `formationMaterial` for exact material checks.
- No custom sand/sandstone blocks yet (no original textures); only vanilla blocks. Terracotta is intentionally absent.
- Main formation style roll/placement still driven by separate 152-block jittered cells, but the potential wave
  gates and scales everything; if formations still feel too isolated, stretch/sculpt `mountainWave` or widen
  foothill/proto-mountain thresholds rather than only enlarging cups.

## 14. Layered Plateau Desert variation

A second isolated biome/preset variation with its own analytic field and chunk generator:

- **Preset:** `sonariaworld:layered_plateau_desert` (Overworld generator `sonariaworld:layered_plateau_desert` with fixed
  biome `sonariaworld:layered_plateau_desert`; listed in the normal preset tag; same biome features as Arch Desert,
  empty carvers, no vanilla structures).
- **Files:** `common/worldgen/LayeredPlateauField.java`, `neoforge/worldgen/LayeredPlateauChunkGenerator.java`;
  reuses the shared material-id/block-state mapping (`ArchDesertChunkGenerator.blockState`), the sandstone palette
  (`ArchDesertField.strataMaterial`/`sandstoneMaterial`) and `PalmTreeFeature`. The Arch Desert generator/field are
  unchanged.

### 14.1 Dunes, plateau sites and lobes

- Base dunes and lowland terrain now come directly from `ArchDesertField` (the previous biome's ordinary
  mountain-free landscape): `LayeredPlateauField.baseHeight` delegates to `ArchDesertField.baseHeight(int,int)`
  (macro dunes, hills, dune ridges, hummocks and broad foothill swells). Open lowland columns use
  `ArchDesertField.planColumn` + `terrainMaterial` (Arch dune sand/strata and oases), and Arch's simple
  `HILL`/`KNOB` formations + aprons are overlaid only on lowland columns (`archPlan != null`); large Arch
  `CUP`/`FIN`/`MESA` formations are deliberately excluded. See §14.8.
- Coarse grid `PLATEAU_CELL = 170`, `PLATEAU_CHANCE = 0.68`, centre jitter ±28. Sizes: 22% small radius 30–46,
  50% medium 46–76, 28% large 76–108 blocks; ellipse aspect 0.66–1.28. Each site has a main lobe plus 0–2 satellite
  lobes (65% chance of at least one) offset 0.48–0.82 × radius with radius 0.36–0.68 × main and lower level count.
- `baseY` = floor of average dune height at site centre + 8 ring points (0.7R), so terraces merge with local dunes.
- Main levels: 3–5 total (`round(2.3 + radius/62 + rand*0.9)`, clamped 3..5) — deliberately few, bold tiers.
  `baseStep = 9..13`; each riser is independently jittered to **6–16 blocks**
  (`clamp(baseStep + rand*11 - 5, 6, 16)`), so floor heights inside one plateau are unequal and vary from site to site.

### 14.2 Nested noisy terrace potential (different shape per level)

Instead of scaling one ellipse, each lobe computes a continuous potential `P` in level units:

1. Rotate to lobe frame; `rad = sqrt((u/radius)^2 + (v/(radius*aspect))^2)`.
2. Outer field: radius-scaled noise warps the contours:
   `W = rad + 0.24*noise2(nx*1.7 + off1) + 0.09*noise2(nx*3.4 + off2)` with `nx = (rawX-cx)/radius`;
   `outerLevel = levels * smoothstep(1.08, 0.55, W)` (early out below 0.10). The broad smoothstep end (0.55, not 0.12)
   keeps the top rim continuous and wide instead of isolated top spires.
3. Inner bowl field around a shifted, independently rotated/elliptical centre
   (offset 0.04–0.15R, radius 0.38–0.56R, aspect 0.78–1.22×, yaw ±0.6 rad):
   `WI = radI + 0.18*noise2(inx*1.9+off) + 0.05*noise2(inx*3.8+off)`;
   `innerValue = innerLevel + (levels-innerLevel)*smoothstep(0,1,WI)`, with `innerLevel` = 12–38% of levels (≥1).
4. `P = min(outerLevel, innerValue)`; main floor `k = floor(P + 0.5)` clamped to levels; `terraceY = levelY[k]`.
   `P` is a min of smooth fields, so superlevel sets are nested: higher footprints are guaranteed contained in lower
   ones, yet each contour is a different noisy level set, so lower tiers have genuinely different shapes under the
   upper plateau. Multiple lobes merge by `max(terraceY)`. No high-frequency wobble is added to P (no 1-block spires);
   quick radius is `1.52 * radius * max(1, aspect)` and query margin is 260 blocks.
5. **Stair-corner bevel:** `Lobe.beveledTerraceY` maps potential to heights. Away from thresholds it returns the flat
   level; within `TERRACE_BEVEL = 0.32` potential units of each boundary n-1/n it blends with smoothstep and quantises
   to `TERRACE_BEVEL_STEPS = 3` micro-steps (heights `low + round((high-low)*step/3)`), turning each sheer 90-degree
   riser corner into a few smaller rounded corner steps instead of one sharp vertical jump.

### 14.3 Partial intermediate shelves (rare, density-gated noise)

Each lobe selects up to 2 risers (3 when levels >= 5), with 62% probability and riser >= 8, to get a partial
intermediate shelf at a random height inside that riser (`midY[k] = levelY[k-1] + clamp(round(riser*f), 2, riser-2)`,
`f = 0.32–0.68`). On the lower floor (floor `k`), directly below upper riser `k+1`:

- Separate `gate = clamp(0.5 + 0.5*noise2(rawX*0.045+off, rawZ*0.045+off), 0, 1)` (fixed ~22-block scale).
- `shelfWidth = 0.36 * smoothstep(SHELF_THRESHOLD, SHELF_PEAK, gate)`; if `P >= (k+1) - 0.5 - shelfWidth`, the column
  returns `midY[k+1]` instead of `levelY[k]`. The shelf hugs the upper cliff, its outward width grows with gate noise,
  and it disappears below threshold — an intermediate layer at a random in-between height appearing only in patches.
- **Density control:** `SHELF_DENSITY = 0.16` (approx. share of cliff/riser area getting a shelf),
  `SHELF_CORE_DENSITY = 0.04` (widest shelves); thresholds come from a normal-quantile approximation calibrated to the
  [0,1] remapped Perlin distribution (mean 0.50, sigma 0.11). Lower density = rarer shelves at the same patch scale.
- Shelves take part in normal terrace logic (materials, erosion, even ponds when wide enough).

### 14.4 Small-scale dry erosion on flat benches (density-controlled, [0,1] noise)

- `erosionNoise01(x,z)` is clamped to **exactly [0,1]**:
  `0.78*remap(noise2(x*0.075+.., z*0.075+..)) + 0.22*remap(noise2(x*0.170+.., z*0.170+..))` (small-scale octaves,
  remap = `clamp(0.5 + 0.5*noise, 0, 1)`). Measured range over sample grid: ~0.11..0.90.
- Density knobs: `EROSION_DENSITY = 0.08` target share of flat terrace area affected; `EROSION_THRESHOLD` is derived
  from the noise quantile (~0.6546 for current settings). `EROSION_CORE_DENSITY = 0.02` gives the core noise level;
  `EROSION_MAX_DEPTH = 2`.
- Depth profile: inside a patch (`n > threshold`), `t = clamp((n-threshold)/(peak-threshold), 0, 1)`,
  `depth = min(2, ceil(smoothstep(0,1,t) * 2))`. Patch edges are 1 block deep, cores up to 2 blocks deep — shallower at
  edges, deeper toward the middle where erosion has cut in. Applied only to non-pond/non-shore terrace columns:
  `topSolid = max(groundY, terraceY - depth)`, so erosion never digs below the local dune floor.
- Same density idea as cave windows: a noise with a fixed spatial scale appears only in a controlled rare tail of its
  distribution; changing density changes coverage, not feature size.

### 14.5 Periodic small ponds on flat benches

- Pond grid `POND_CELL = 28`, `POND_CHANCE = 0.70`, jitter ±6, desired radius 2.6–5.4, aspect 0.78–1.25, random
  rotation; noisy outline `q = rad * (1 + 0.15*noise2(px*0.095+..) + 0.07*noise2(px*0.22+..))`.
- Validity: candidate centre must be an active terrace. Flat-bench availability is measured along 12 rays (0.75 block
  steps up to `desiredRadius*1.36`); every sample must stay on the same terrace top and terrace flag. The pond shrinks
  to fit: `radius = min(desired, safeDistance/1.36)`; reject below 1.85. No overlap because cell spacing > max pond
  diameter.
- Flush water: water level = bench top Y (`waterLevel = benchY`); basin floor = `benchY - 2 - extra`,
  `extra = floor(smoothstep(0, 0.90, 1 - q) * 2)`, giving 2–4 blocks of water (deepest at centre). Columns with
  `q < 1.45` and matching bench height get a 2-block SAND shore; the deepest pond bottom gets CLAY. Ponds are cached
  per cell; basins are fully enclosed, no leaks.
- Shore SAND lets vanilla desert vegetation and `sonariaworld:palm_tree` place naturally around ponds.

### 14.6 Materials, generator and commands

- Lowland dunes/oases: delegated to `ArchDesertField` (`planColumn`/`terrainMaterial`), keeping Arch's red/pale
  sand caps, exposed strata, oasis basins, water, clay and sand shores. Terrace columns: sand patches from
  low-frequency noise (1–2 blocks, SAND/RED_SAND) or a flat caprock top from `terraceCapMaterial` (broad noise:
  RED_SANDSTONE / SMOOTH_SANDSTONE / SANDSTONE), with full `strataMaterial` layers below so cliffs show layered
  bands. Pond basin overrides with SAND/CLAY.
- `LayeredPlateauChunkGenerator`: same empty structures/carvers policy, async chunk build, terrain fill from MIN_Y
  through top/water, water post-processing, then the final 3D erosion carve pass (§14.7), `getBaseColumn` mirror,
  vanilla mob spawning. `getOrigin` tries calm dune
  chunks just outside the nearest plateau complex (`radius*1.55+20`) so spawn looks toward terraces, then falls back
  to scanning rings for non-terrace dry sand.
- Commands: `/sonaria worldgen plateau [cellRadius]` teleports beside the nearest plateau and reports centre,
  base/top Y, radius, lobes, levels; `/sonaria worldgen tunnel [cellRadius]` teleports to the nearest plateau with
  rim tunnels and frames its outside mouth.
- Temp preview tools (uncommitted): `PlateauPreview <seed> <outDir> <size>` -> `plateau_map_<seed>.png` + stats
  (plateau counts/sizes, terrace coverage, pond columns/valid sites, Y range); `PlateauTurntable <seed> <outDir>
  <views> <pitch> <targetFrac> <pxPerBlock> <tag> [cellX cellZ]` -> `ptt_<seed>_<tag>.png` raycast turntable around
  nearest/specified plateau cell. Recompile against `LayeredPlateauField.java` like the Arch preview tools.

### 14.7 Near-top vertically elongated 3D erosion (density-gated [0,1] noise)

After terrain and lowland relief are placed, the generator runs a small 3D carve pass on terrace columns near the top only (`LayeredPlateauField.carvesAt` + `CarveGrid`). Earlier attempts at subtle wall recesses/central undercuts did not read clearly in-game and were removed; short rim-to-basin tunnels are handled by the separate system in section 14.9.

- Only columns in `inTopZone` (top two main terrace levels of a lobe) are affected. `topErosionNoise01` is clamped to [0,1] and strongly elongated vertically: horizontal wavelengths ~12 blocks (second octave ~6) versus vertical wavelengths ~62 blocks (second octave ~25). `TOP_EROSION_DENSITY = 0.10` (quantile threshold from 3D noise distribution, mean ~0.502, sigma ~0.133).
- Interior top columns: `depthFromTop < TOP_EROSION_INTERIOR_DEPTH = 3` carves shallow 1–3 block pits/gullies so the top surface is never perfectly flat.
- Near ring/cliff edges (within `TOP_EROSION_EDGE_REACH = 6` of open air at that height): carves vertical grooves up to `TOP_EROSION_EDGE_DEPTH = 8` below the top, notching the ring contour. `hasSolidBehind` requires a 5-ray fan opposite the opening to stay solid for `EROSION_WALL_MARGIN = 4` blocks so the rim is never sliced apart or drilled through.
- Ponds/shore columns are excluded; carved blocks become AIR while `ColumnPlan` stays unchanged.
### 14.8 Ordinary lowland landscape from Arch Desert (areas without plateaus)

To keep open desert around the layered plateaus as lively as the previous biome, lowland terrain reuses Arch Desert directly while skipping its large mountain formations:

- `LayeredPlateauField` owns `landscape = new ArchDesertField(seed)`. `baseHeight` delegates to it, so plateau bases,
  ponds, Arch hills/knobs and oases all share the same ground height.
- In `planColumn`, if a column is not a plateau terrace/pond/shore, it creates an `archPlan = landscape.planColumn(x,
  z, landscape.oasesNear(x, z, x, z))` and returns a `ColumnPlan` with non-null `archPlan`. `terrainMaterial` then
  delegates to `landscape.terrainMaterial(archPlan, ...)`. This restores Arch's smooth dunes, exposed strata,
  closed oases (water/clay/sand shore) and their palms in open lowlands. Oases whose basins overlap a plateau are
  simply overridden by the plateau/pond column (terrace rock wins there).
- Arch `simpleReliefNear(minX, minZ, maxX, maxZ)` (new public method on `ArchDesertField`, hills + knobs only, never
  main `ARCH` formations) supplies ordinary sandstone hills and small knobs. `LayeredPlateauChunkGenerator` applies
  them in two passes after base terrain fill: aprons first (sand top using lowland `plan.sandMaterial()`, sandstone
  interior), then hill/knob rock bodies with `sandstoneMaterial`, clipped to lowland columns only (`archPlan !=
  null`), skipping oasis water columns. Columns inside plateaus/bench ponds are never touched. `lowlandReliefTop`
  mirrors this in `getBaseColumn`.
- `ArchDesertField.oasisAt` now caches oasis cells (`oasisCache`), so repeated lowland column queries stay cheap.
  `PlateauPreview`/`PlateauTurntable` apply the same lowland relief pass and print lowland formation counts for QA.

### 14.9 Worm-like rim-to-basin tunnels (one per real inner terrace floor, plus extra lowest)

Every plateau now gets several separate short **worm-like** tunnels joining the outside environment with its actual
inner terrace floors (the earlier rare single straight tunnel was removed):

- `createRimTunnels` samples the main-lobe analytic terrain on a 3-block grid over the inner basin
  (`0.95 * innerRadius`) and collects flat points for every real main-level floor height `levelY[k]` that occurs
  (`k = innerLevel .. levels-1`). For each present inner floor height it builds one tunnel; for the lowest present
  floor it tries to add a second separate tunnel (angle separation > 0.55 rad from existing ones). Result: typically
  3-4 tunnels per plateau (observed 1-4, average ~3.4, never zero in test area).
- Each tunnel starts exactly at a representative point on that inner floor (`originX/originZ`, floor height
  `targetFloor`), with `centerY = targetFloor + 0.8 + radiusV` so the tube bottom aligns with the floor surface and
  the inner mouth opens at walkable level. Direction is radially outward from the lobe centre with optional small
  angular jitter; paths are no longer straight:
  - **Worm curvature:** a `smoothstep(0..8 blocks)` ramp introduces lateral bend (`latAmp 2.2-4.8`, two harmonics with
    periods 15-32 and 0.55x that) and vertical wander (`slope ±(0.06..0.20)` blocks per block, i.e. sloped tunnels, plus
    `vertAmp 1.2-3.0` sine with period 14-30). The centerline is `P(s) = origin + dir*s + perp*lat(s)` with
    `y(s) = centerY + (slope*s + vertical wiggle)*ramp`.
  - Tube radii `radiusH 2.2-2.7`, `radiusV 2.1-2.5`, noise-modulated arched ceiling, but the **bottom is flat across
  the tunnel width** at `centerYAt(s) - radiusV` (walkable floor without U-shaped sides; vertical wiggles remain
  gentle ramps along the worm path).
- Validation samples the actual worm centerline every 2 blocks against `max(baseHeight, Lobe.terraceYAt)`:
  - inner mouth starts in open air at the chosen floor (`top < centerY(0) - 1`), so tunnels really open into the
    selected inner terrace;
  - a continuous roofed rock band of at least 4 samples (~8 blocks) satisfying
    `top >= centerY(s) + rvMax*1.22 + roof3 + dryErosion2` across the rim;
  - outer end is open air (`top < centerY(s) - 0.5` near `maxLength`), giving a real outside mouth.
  Up to 12 candidate floor points per level and 2 angular jitters are tried per target.
- Portal flares: outer mouth near `0.82..1.12 * siteRadius` flares horizontally x1.45 / upward x1.85; inner basin
  mouth near `0.35..0.66 * siteRadius` flares x1.30 / upward x1.55; roof rule clips the flare so the openings stay solid
  above.
- **Entrances always open:** `LayeredPlateauChunkGenerator.applyRimTunnels` (mirrored in `PlateauTurntable`) carves the
  full tube voxel set, including surface/bevel blocks at the mouths, so no terrace step or later solid feature can cap
  them. Only bench ponds/shore columns keep `y >= topSolid - 1` (protects water and pond floor); lowland oasis water
  columns are skipped entirely; lowland non-water columns are carved on the short approach. `getBaseColumn` ignores
  tunnels so heightmaps stay stable.
- `RimTunnel` bounds expose `minX/maxX/minY/maxY/minZ/maxZ` and public `outerMouthX/Z`; `rimTunnelsNear` collects
  tunnels intersecting a chunk; `PlateauPreview` reports `rimTunnels=N`; `/sonaria worldgen tunnel [cellRadius]`
  teleports to the nearest plateau with tunnels and frames the outside mouth of the first one. `PlateauTurntable` can
  highlight tunnel air with `debugTunnel=1` (optional CLI arg after cellX/cellZ/yawOffset).
### 14.10 Bench-pond waterfalls (contained higher pond -> lower pond)

Special little waterfalls are generated where two bench ponds are near each other and the upper one can pour into the lower one:

- `computeWaterfall` per upper pond cell searches pond cells ±2 (center distance <=42, edge gap <=36) for a valid lower
  pond at least 3 blocks below, sorted by closeness. It builds a straight 4-connected DDA waterway between the upper
  pond edge and lower pond edge (`gridPath`), trims cells inside the ponds, rejects paths crossing any third pond, and
  validates the height profile:
  - upper cells must be flat at `upper.benchY` until the first drop; the last such cell is the fall lip;
  - after the lip all cells must stay at or above `lower.benchY`, a lower flat cell at `lower.benchY` must appear;
  - transition length from lip to lower flat <= 24 cells, total path <= 60 cells.
- Waterway cells are classified `STREAM_UPPER` (1-block-deep bench trench, water at `upper.benchY`), `STREAM_FALL` (the
  lip column: full vertical drop from lower to upper level) and `STREAM_LOWER` (1-deep trench at `lower.benchY` leading
  into the lower pond). Each cell stores its two perpendicular bank columns. Fall banks must not open into either pond;
  channel banks may meet the connected pond on the matching side.
- Carving/filling (`LayeredPlateauChunkGenerator.applyWaterfalls`, mirrored in `PlateauTurntable`):
  - upper/lower channel cells: clear solid above the channel water level up to the upper level (open trough through
    bevel steps), ensure a solid floor one block below the water level, set WATER at the water level, mark
    postprocessing; banks at the water level are filled with sandstone only when the natural block is air/water
    (`isOpen`), so water cannot spread onto the bench;
  - fall cell: ensure solid floor at `lowerLevel - 1`, fill WATER source blocks for every y from `lowerLevel` to
    `upperLevel`, and fill both bank columns full-height (lower..upper) with sandstone only where open. The result is a
    contained vertical waterfall slot: solid back/side walls, open front, falling directly into the lower channel and
    pond;
  - pond cells themselves are never overwritten; waterfall bounds include banks so neighbouring chunks finish the same
    structure.
- Waterfalls are queried by `waterfallsNear(minX, minZ, maxX, maxZ)` (cached per pond cell). Preview turntable mirrors
  the full carve/fill pass and reports `Waterfalls in preview=N`. On seed 12345 the 768x768 test area has 5 waterfalls.
- Command `/sonaria worldgen waterfall [cellRadius]` teleports to a side view of the nearest waterfall and reports its
  lip/pond heights.
## 15. Combined all-mod-biomes world type

A new test preset **`sonariaworld:all_biomes`** ("All Sonaria Biomes") puts all `sonariaworld:*` biomes into one
Overworld, automatically picking up future mod biomes without editing preset JSON:

- `AllModBiomesBiomeSource` (registered as biome source `sonariaworld:all_mod_biomes`) decodes with
  `RegistryOps.retrieveGetter(Registries.BIOME)` and lazily enumerates every biome whose namespace is `sonariaworld`
  (sorted by id), returning them from `collectPossibleBiomes()`. New biome datapack files are therefore included
  automatically the next time the world/preset is loaded. Presets are decoded while the worldgen registry is still
  loading, so the captured biome getter is a `ConcurrentHolderGetter` (not listable); at runtime the source uses the
  frozen lookup directly when available and otherwise the active server's frozen biome registry (the integrated-server
  creation path uses the datapack-decoded preset instance directly).
- The active biome layout is the continuous climate-space `BiomeBorderField` described below (the earlier
  512x512 aligned region grid was replaced; `REGION_BLOCKS = 512` remains only as the legacy `borderGrid` argument
  passed to combined delegates).
- `CombinedSonariaChunkGenerator` (codec `sonariaworld:all_biomes`, registration in `WorldgenRegistry`) shares the
  `biome_source` codec field and routes each chunk and each `getBaseColumn` column. Route priority is: accepted
  volcano cone/site core (`combinedSiteCoreIntersects`: actual cone, tunnels, flows, flank spires) > Tundra ridge
  bbox/weight > accepted Layered Plateau footprint/tunnels (`LayeredPlateauField.intersectsFootprint`) > volcano
  mini-ridge core (`combinedRidgeCoreIntersects`: actual rotated ridge rectangle) > low-frequency biome
  (`tundra`/`extinct_volcano`/`layered_plateau_desert`/`redwoods`/`swamp`); `arch_desert` and any future/unknown mod
  biome fall back to `ArchDesertChunkGenerator`. Features are never sliced at biome borders: volcano cones, ridge
  mountains and plateaus all route whole chunks to their delegate. Vanilla structures/carvers stay disabled via the
  same empty flat structure state. Spawn origin uses the biome-specific delegate `getOrigin` for chunk-8,8 low biome.
- **Organic biome layout and seamless borders:** `BiomeBorderField` replaces the old grid entirely with a
  vanilla-like climate-space layout: nine climate-noise octaves (`FREQ1=1/680`, `FREQ2=1/230`, `FREQ3=1/64`,
  `FREQ4=1/34`, `FREQ5=1/17`, `FREQ6=1/8`, `FREQ7=1/4`, `FREQ8=1/2.2`, `FREQ9=1/1.3`; weights
  0.5962176/0.2318624/0.11292/0.028 + **0.030/0.024/0.018/0.010/0.004** for the fine octaves; boosted from
  .016/.009/.006/.0024/.0010) map every column to 2D climate space; the 64/34-block octaves form broad ragged lobes
  while 17/8/4/2.2/1.3-block octaves add strong visible multi-scale jagged notches/hooks/tendrils along the border
  (low-frequency blend weights still use only the first four octaves). Seed16 `BorderNoise6Preview` now reports
  smooth-vs-quart mismatch ~1.40% (was ~0.67%) and a visibly ragged border map with bays/fingers; global biome shares
  remain ~unchanged (arch 21.98%, volcano 10.22%, plateau 18.04%, redwoods 16.65%, swamp 15.48%, tundra 17.63%).

  Deterministic biome centres are placed around a circle (radius 0.58) for
  each currently loaded mod biome and the nearest centre wins. This gives irregular organic regions/islands with no
  grid and no chunk alignment. `AllModBiomesBiomeSource.biomeAtQuart` samples each 4x4 quart-cell centre; the same
  climate contour is also evaluated continuously per block (`biomeAtBlockSmooth`) for surface materials, so the
  ground-colour border is a smooth 1-block organic edge instead of 4x4 stair steps (smooth vs quart cell agreement
  mismatch is only ~0.3% of blocks, thin fringe slivers). Nearest-vs-second-nearest
  climate distance divided by the analytic climate gradient (with a low-frequency gradient floor so high-frequency
  jagged jitter cannot make the distance estimate blow up) gives approximate real-space border distance; feature
  corridors use that distance: Arch drops formations within `BORDER_FORMATION_CLEARANCE = 12`
  and oases within `reach+24` of a real border, Redwoods rejects ponds/mountains within ~32+reach of a border.
  **Layered Plateau combined acceptance/routing:** rejecting plateau bboxes that touched the jagged border zone
  left only 3 of 738 raw plateau sites in a ±16-cell seed16 sample (and the `/sonaria worldgen plateau` command still
  used a standalone field, teleporting to absent plateaus). Now `LayeredPlateauField(seed, borderGrid)` accepts a
  plateau when its centre is in the low-frequency OR full jagged Layered Plateau biome
  (`BiomeBorderField.layeredIndex`, detected by `AllModBiomesBiomeSource`), and `CombinedSonariaChunkGenerator` routes
  every chunk intersecting an accepted site's lobe footprint circles or rim-tunnel bounds
  (`LayeredPlateauField.intersectsFootprint`) to the layered delegate (priority after volcano site core/Tundra ridge,
  before volcano ridge core and low-biome routing) with `delegatePath = "layered_plateau_desert"`. To prevent the
  remaining rare overlaps from slicing a plateau, `LayeredPlateauField.computeSite` rejects a site when its own
  footprint chunks touch a higher-priority volcano site core or Tundra ridge (`overlapsCombinedStructures`, cheap
  bbox prefilter then exact footprint-chunk check); ridges no longer steal plateau chunks because plateau footprint
  has priority over volcano ridge core. `LayeredPlateauChunkGenerator` now caches its field per seed instead of
  rebuilding it each chunk. Chunks cut by the jagged border keep their plateau thanks to routing;
  `applyBorderSurfaceOverride` skips repainting columns where `fields.layered().planColumn(...).terrace()` is true so
  mesa caps remain sandstone while lowland parts follow the smooth local palette. Seed16 accepts 144/738 raw sites
  (±16 cells; nearest `(83,248)` r56 unchanged; `PlateauConflictProbe` reports 0 remaining site/ridge/tundra chunk
  conflicts for accepted sites). The combined smoke test asserts a `red_sandstone` terrace cap at `(51,114,249)` plus
  a `sandstone` terrace block inside the foreign low-biome (redwoods) route chunk `(-1,24)` at `(-1,80,399)`.
  Commands `plateau`/`tunnel`/`waterfall` build `LayeredPlateauField(seed, borderGrid)` using `borderGrid=512` in
  combined worlds. **Terrain height** no longer follows the jagged
  distance: `BiomeBorderField.lowSpecialWeights` uses only the low-frequency climate margin (octaves 680/230/64/34;
  flat climate margin `BORDER_WARP_FLAT = 0.045`, blend margin `BORDER_BLEND = 0.12`; flat band safely covers fine
  jitter amplitude) and returns weights for Redwoods, Tundra, Swamp and Volcano groups (`out[0..3]`).
  `CombinedTerrainHeight.height(seed,x,z)` computes the single global field `archBase + (rawRedwoods-archBase)*wRed +
  (rawTundra-archBase)*wTun + (rawSwamp-archBase)*ws + (rawVolcano-archBase)*wv`, where
  `ws = 1 - (1 - wSwamp)^8` boosts the Swamp plateau and `wv = 1 - (1 - wVolcano)^6` boosts Volcano ground quickly
  inside its smooth region; all `ArchDesertField`, `RedwoodsField`, `TundraField`, `SwampField` and `VolcanoField` in
  combined mode return it (cached raw samplers per seed), and chunk delegate selection (`biomePathAtLow`) uses the
  low-frequency biome, so all chunks share one continuous height field regardless of which jagged local biomes appear
  inside them - no border height cliffs/churn.
  `CombinedSonariaChunkGenerator.applyBorderSurfaceOverride` fills mixed-chunk columns (where the smooth local block
  biome differs from the chunk-centre delegate biome, including Tundra, Swamp and Volcano) from the exact
  terrain-material formulas of that local biome's cached field
  (`RedwoodsField`/`ArchDesertField`/`TundraField`/`SwampField`/`VolcanoField`), top 6 layers, matching palettes
  seamlessly instead of hash-random sand/soil; runs after river carving so river/lake banks also match the local biome.
  Pure volcano rock strata (`BLACKSTONE`, `BASALT`, `SMOOTH_BASALT`, `POLISHED_BLACKSTONE`,
  `POLISHED_BLACKSTONE_BRICKS`, `DEEPSLATE`, `TUFF`, `MAGMA_BLOCK`, `OBSIDIAN`, `CALCITE`, `DRIPSTONE_BLOCK`) are
  included in the surface/subsurface block tests so mixed volcano chunks resurface cleanly. No material-only
  dithering: biome patches are real
  biome cells with their own vegetation/features. **Tundra ridge delegate priority (root-cause fix for sliced
  mountains):** `useTundraDelegate(seed, chunkMinX, chunkMinZ, lowBiomePath)` returns true when chunk-centre low
  biome is Tundra OR the chunk bbox intersects a Tundra ridge bbox AND a 5x5 sample of the chunk has
  `lowSpecialWeights` Tundra weight >0; `buildTerrain` and `getBaseColumn` both call this same cached chunk-level
  helper BEFORE layered/redwoods/arch routing. Previously redwoods chunks bypassed the ridge check
  (`!tundra && !redwoods`), and `getBaseColumn` tested layered/redwoods before ridges, slicing mountains along
  chunk walls at biome borders. **Border fade:** `TundraField.ridgeBorderFade(x,z)` returns that same smooth
  low-frequency `lowSpecialWeights(...)[1]` Tundra weight directly (0 outside/near borders, smoothly rising to 1
  deep inside; probe confirms weight>0 always lies inside smooth Tundra because the flat margin covers fine jitter).
  Never use noisy `borderDistanceWarped`/binary `biomeIndexAt` per column for fade - that caused 1-block spiky
  towers and checkerboard holes in the forest near borders. `LayeredRidge.topBlockY/containsBlock(x,y,z,fade,ground)`
  blend dome + shelves toward local ground and scale shelf thickness by fade, so mountains smoothly sink to ground
  over the smooth border blend zone and vanish before foreign biomes (no bare Tundra mountain/decor in
  Redwoods/desert, while forest vegetation/flowers/ponds/rivers and desert decor remain normal because foreign
  chunks without Tundra low-weight samples use their own delegates). Tundra ponds in ridge-routed chunks whose
  smooth biome is not Tundra are suppressed. Future border-straddling features must add their override + smooth
  fade rule to this same helper so `buildTerrain`, `getBaseColumn` and visuals cannot diverge. Rivers cross borders
  continuously. Standalone presets keep `borderGrid=0` (never fade).

- `WorldgenRegistry` now registers `BIOMES_SOURCES` (`Registries.BIOME_SOURCE`) alongside chunk generators; both
  `ArchDesertChunkGenerator.buildChunk` and `LayeredPlateauChunkGenerator.buildChunk` were made package-private static
  so the combined generator reuses them without duplicating terrain logic.
- Resources: preset `data/sonariaworld/worldgen/world_preset/all_biomes.json` uses
  `type: sonariaworld:all_biomes` + `biome_source: sonariaworld:all_mod_biomes`; lang key
  `generator.sonariaworld.all_biomes = "All Sonaria Biomes"`.
- **World type ordering:** `data/minecraft/tags/worldgen/world_preset/normal.json` explicitly replaces the normal tag so the
  combined preset is first overall: `sonariaworld:all_biomes`, then `sonariaworld:extinct_volcano` (newest),
  `sonariaworld:swamp`, `sonariaworld:tundra`, `sonariaworld:redwoods`, `sonariaworld:layered_plateau_desert`,
  `sonariaworld:arch_desert`, followed by the
  vanilla normal presets (`minecraft:normal`, `flat`, `large_biomes`, `amplified`, `single_biome_surface`). Future mod
  presets should be inserted after `all_biomes` in reverse creation-date order, ahead of the vanilla entries.
- **Swamp in combined world:** `CombinedSonariaChunkGenerator` routes `swamp` to
  `SwampChunkGenerator(..., borderGrid=512, applyRivers=false)` (before layered/arch fallback), includes Swamp in the
  shared `RiverField` terrain callback (density 0.45) and uses `RiverCarver.BankStyle.SWAMP` for swamp chunks;
  `AllModBiomesBiomeSource` records `swampIndex` in `BiomeBorderField`. With the 6-biome sorted list the indices are
  `arch_desert=0`, `extinct_volcano=1`, `layered_plateau_desert=2`, `redwoods=3`, `swamp=4`, `tundra=5`; the new
  combined testing centre for Swamp is around `(-180,600)` (the old `(-180,204)` referred to the pre-volcano 5-biome
  layout). Because swamp water/caves/crystals depend on smooth Swamp weights and border clearance, they only appear
  inside Swamp regions and never leak into foreign delegates (`CombinedSwampProbe`: 0 leaks at `(-180,600)`,
  swampChunks=299, water 13.1% inside swamp chunks). Also note that biome feature lists must keep the same relative
  ordering for shared placed features across all biomes, otherwise feature sorting throws
  `Feature order cycle found` during chunk generation (fixed swamp's vanilla feature order to match Tundra/Redwoods;
  extinct_volcano only shares the identical ore sequence and `glow_lichen` first in the decoration stage).
- **Extinct Volcano in combined world:** `AllModBiomesBiomeSource` detects `extinct_volcano` (index 1) and
  `layered_plateau_desert` (index 2) and stores both indices in `BiomeBorderField`; `CombinedSonariaChunkGenerator`
  routes `extinct_volcano` chunks to `VolcanoChunkGenerator(..., borderGrid=512)`, resolves base column/spawn origin,
  includes it in surface override, sets shared-river density to 0 (no new lake centers in volcano biome) and still
  runs `RiverCarver` on volcano chunks with a `ColumnProtector` (`combinedCoreMask > 0` columns protected: no carving
  or water placement, only a containment bank lip if adjacent lake water would spill; transition states/riparian
  plants/bridges skip protected columns). This removes the straight chunk-border cuts where shared lakes/rivers used
  to stop at volcano-delegated chunks while never breaching the sealed crater/lava or hollow cavity. Also
  `ArchDesertField.oasesNear` now applies the same border-clearance filter as Layered lowland (`borderGrid>0`), so
  border-crossing Arch oases are gone consistently in both desert delegates and cannot be sliced by foreign delegates. **Density/frequency tuning:** `BiomeBorderField` places the
  volcano climate centre at `VOLCANO_CENTER_RADIUS = 0.66` while other biomes stay at `CENTER_RADIUS = 0.58`; because
  Voronoi wedge size shrinks as the centre moves outward, volcano share falls from 15.85% (~20.5% near origin ±3k) to
  10.2% globally (~14.7% near origin) on every seed (climate layout is seed-independent), while Layered Plateau grows
  to 18.0% globally (~20.0% near origin) and Arch to 22.0%. `VolcanoField.computeVolcano` also uses chance 0.86
  standalone vs **0.46 in combined worlds**, so in the ±16-cell seed16 sample 64 combined sites remain (5.9% of cells;
  previous 180 / 16.5%; stronger jagged full-biome noise shifts a few border cell centres into the low/full union) and
  the nearest combined site to origin is `(-929,-917)` (r98, rimTop 152) instead of the old `(589,-219)`.
  **Smaller smarter core mask (no forced circular biome ring):** combined volcano height uses
  `eff = max(wv, coreMask)` with `wv = 1-(1-w[3])^6`; `VolcanoField.combinedCoreMask(seed,x,z)` is now 1 only inside
  the actual organic polar cone footprint `site.localD(x,z) <= 1.0` plus narrow entrance-tunnel mouth strips, then
  fades to 0 over only `CORE_FADE_BLOCKS = 14` real blocks outside that outline (the old full circle
  `radius*1.30 + 8` with a `radius*0.35 + 8` outer fade ring is gone). Seed16 site `(-929,-917)` r98:
  `VolcanoCoreShapeProbe` full-mask columns 37202 vs old circle 57311 (0.65x) and any-mask columns 49408 vs old outer
  98645 (0.50x); every cone column (`profileHeight>0`) has full mask. `RidgeSite.maskAt` was also tightened to ellipse
  `halfLen+3`/`halfWid+3` fading to `q=1.35` (was +6/+7, q=1.45). `VolcanoField.combinedRawHeight` still uses
  combined-accepted sites + ridges only. Combined sites are accepted when the cell centre is in the low-frequency or
  full jagged `extinct_volcano` biome. **Chunk routing now tests real features, not inflated circles:**
  `siteCoreIntersects` samples the cone outline (coarse 5x5 then exact 16x16 refine near the edge), actual entrance
  tunnel `floorAir` cells, flow path grids and flank-spire footprint circles; `ridgeCoreIntersects` tests the actual
  squashed rotated ridge rectangle (`ridgeAt`). Public static helpers `combinedSiteCoreIntersects`,
  `combinedRidgeCoreIntersects`, `combinedCoreIntersects` (OR). Priority:
  volcano site core > Tundra ridge > plateau footprint > volcano ridge core > low-biome route. `applyBorderSurfaceOverride`
  skips columns with `combinedCoreMask >= 0.99` so cones/ridges keep dark rock, while surrounding columns follow the
  smooth contour. On core-routed foreign low-biome chunks `VolcanoChunkGenerator.decorateSurface(... borderMode=false,
  volcanoHint=coreMask>0.02)` scatters volcanic decor only inside the actual cone/ridge footprint so boulders no
  longer pepper the neighbor biome terrain around a cone. Combined lowland features are not full-weight gated: spires
  are un-gated, ridges are accepted by low/full biome and masked/routed, flows/ponds require only the volcano
  low-biome centre (ponds sample combined heights for water levels), and volcano-site flank spires/site flows stay in
  the routed core. **Stronger border noise:** full-climate octaves 5..9 now use weights .030/.024/.018/.010/.004 for
  FREQ 1/17,1/8,1/4,1/2.2,1/1.3 (low 4-octave blend weights unchanged), raising smooth-vs-quart mismatch from ~0.67%
  to ~1.40% and making the biome contour visibly ragged with bays/fingers; `BiomeBorderField` keeps the same ~1.0
  weights for octaves 1..4 and zero-mean noise so biome shares stay ~unchanged. `VolcanoChunkGenerator.decorateSurface`
  scatters dark boulders, basalt stubs, magma/obsidian outcrops and dead bushes over volcano chunks and (borderMode,
  `volcanoHint` 2-block dilation) over ragged foreign border patches that carry volcano surface colors. Current
  seed16 verification: combined site `(-929,-917)` `VolcanoHollowProbe`
  all hull samples intact missing=0, `VolcanoEntranceProbe` 1/1 open blocked=0 maxStep 0.5, `VolcanoProbe
  16 -929 -917 170 512`: lava=258 (0.22%), water=1219 (interior=1113), hollow=11.2%, spires=1.0%, all leak counters
  0, extras slabs=167 stalactites=40 glowSpots=42. Standalone site `(176,176)` `VolcanoProbe 16 176 176 170 0`:
  lava=311, water=1413 (interior=1089), hollow=11.7%, spires=1.1%, all leaks 0, slabs=24 stalactites=38
  glowSpots=42. Interior arcs/mounds were reworked (see 19.3) and 2-tier mounds removed; `VolcanoRampWalkProbe 0`
  0 bad pairs maxStep 0.50 across 6 sites; `VolcanoWalkReachProbe 0/512` flood-fill confirms >99.9% elevated terrace
  columns reachable. `CombinedSwampProbe 16 -180 600 320`: 0 leaks, swampChunks=299, water 13.1% (swamp/tundra/
  redwoods sectors unchanged by volcano centre scaling because their Voronoi boundaries with each other are intact).
- Verified with dedicated-server smoke tests using `level-type=sonariaworld\:all_biomes` and standalone
  `sonariaworld\:swamp` / `sonariaworld\:extinct_volcano` (`level-seed=16`): world created, spawn area prepared,
  server reached `Done` with no datapack/registry/biome-source/feature-sorter errors. Latest combined smoke
  forceloaded nearest volcano site `(-929,-917)` and nearest accepted plateau `(83,248)` + foreign-route chunk
  `(-1,24)`, asserting lava, hollow air, interior water, calcite/pointed dripstone, glowstone, mangrove log,
  entrance slabs, interior ramp slab, decor boulder and plateau `red_sandstone`/`sandstone` blocks; standalone smoke
  forceloaded `(176,176)` and asserted the same interior feature set plus spire top - all `PROBE_OK` (coordinates in
  section 19.5).

- Rare tall thin formation silhouettes were checked for chunk-border clipping: `formationsNear` cell query margins
  (132/72/50) exceed the measured maximum formation/hill/knob bounds extension beyond their grid cells across sampled
  seeds (`FormationBoundsProbe`: max 58.0/57.4/41.3 blocks), and `contains` is fully analytic per column, so those
  shapes are natural narrow FIN/tall scaffold remnants, not chunk-boundary slices. Chunk-clipped edges would only
  appear if the query margin were smaller than formation/reach extension; the border logic above additionally
  removes whole formations near combined-world borders instead of clipping their columns.

- **Plains / seventh-biome update (supersedes the 6-biome numbers above):** adding `sonariaworld:plains` changes the
  sorted dynamic mod-biome list to `arch_desert=0, extinct_volcano=1, layered_plateau_desert=2, plains=3,
  redwoods=4, swamp=5, tundra=6` and redistributes the climate-space wedges. Current seed-independent shares
  (`PlainsProbe`, step 96 over ±15360): arch 18.91%, extinct_volcano 7.83%, layered_plateau_desert 16.98%, plains
  13.00%, redwoods 14.78%, swamp 14.02%, tundra 14.47% (low-frequency shares nearly identical). `AllModBiomesBiomeSource`
  additionally records `plainsIndex`; `BiomeBorderField.lowSpecialWeights` writes `out[4]` Plains weight only when the
  array has length ≥ 5 (all other callers keep `double[4]` arrays and are unaffected), and `CombinedTerrainHeight`
  blends `PlainsField.rawCombinedHeight` linearly via `w[4]`. Combined chunk routing priority is now: volcano site core >
  Tundra ridge > plateau footprint > volcano ridge core > **Plains feature footprint** (`PlainsField.combinedFeatureIntersects`:
  accepted formation/pond/spring footprint circles) > low-biome route (`tundra`/`extinct_volcano`/`layered_plateau_desert`/
  `plains`/`redwoods`/`swamp`). `getBaseColumn` mirrors the same order; `delegatePath` is "plains" for route/low chunks and
  `PlainsChunkGenerator` runs with `borderGrid=512, applyRivers=false, decorateOnBuild=false`, shared FOREST `RiverCarver`
  with `PlainsField.protectedColumn`, surface override + `PlainsChunkGenerator.decorateSurface` after it. `RiverCarver.protectColumn`
  now never fills a protected column that already holds water/lava above its solid top (so protected ponds/springs are not
  plugged while containment lips still work on land). New nearest combined coords for seed 16: plateau `(256,-249)` r31;
  foreign-route plateau column `(32,119,-439)` in chunk `(2,-28)` (low=plains, routed to plateau); deep swamp test centre
  `(-896,912)` (`CombinedSwampProbe 16 -896 912 320`: 0 leaks, swampChunks=1108, water 8.7% inside swamp chunks); volcano
  site `(-929,-917)` r98 is unchanged. `PlateauRouteCoverageProbe 16` 3238/3238 terrace chunks routed, `PlateauConflictProbe 16`
  0 conflicts, `VolcanoCoreShapeProbe 16` missingFullMask=0; `normal.json` order is `all_biomes`, `plains`, `extinct_volcano`,
  `swamp`, `tundra`, `redwoods`, `layered_plateau_desert`, `arch_desert`, then vanilla. Full Plains documentation is in section 20.

## 16. Redwoods forest biome and shared rivers

### 16.1 Palette and seasonal note
Redwoods is built only from vanilla blocks in brown-green forest tones: grass block / podzol / moss block / coarse dirt /
rooted dirt surface patches, dirt and gravel shores, grey/tuff/deepslate/mossy-cobblestone rock strata, muddy/sandy/clay
pond beds, mangrove wood trunks and persistent spruce/azalea leaves. Biome `effects` set fixed brown-green
`grass_color` (#7e9650), `foliage_color` (#567d52), `dry_foliage_color` (#8a7a54), water/fog colors. Future seasonal
tinting can layer a season-dependent material/colormap swap on top of these fixed brown-green defaults; foliage already
uses Minecraft's biome tint path and can follow its palette.

### 16.2 Redwoods generation (`RedwoodsField` / `RedwoodsChunkGenerator`)
- Rolling base hills: `75 + 14*macro + 4.6*medium + 2.2*(ridge-0.55) + 1.1*detail` (~55..95). Ordinary rolling
  hills are always soil-covered (`exposedRock = false`): slope-based exposed strata on ordinary hills were removed
  because they produced large treeless banded dirt/rock patches; rocky strata belong only to explicit Mountain
  features (and pond beds). Surface is grass/moss/podzol/coarse/rooted dirt, all accepted by redwood trees.
- Forest ponds/lakes: `POND_CELL=144`, `POND_CHANCE=0.26`, larger lake-like sizes (45% radius 9..14, 35% 14..20,
  20% 20..27; aspect 0.55..0.97), arbitrary noise+3-lobe shoreline (`1 + 0.18*n1 + 0.09*n2 + 0.07*sin(3θ+phase)`,
  clamped 0.78..1.30), deeper basin `water-2.2-min(2,radius*0.08)`, bank clamped to `water..water+2.5` (flush shore),
  no-leak outer blend up to 2.0; material mud/sand/clay/gravel; generator adds `SEAGRASS` and `LILY_PAD` after rivers.
- Mountains: `MOUNTAIN_CELL=220`, `MOUNTAIN_CHANCE=0.46`. Each mountain is assembled from tilted primitives:
  - 1-3 tall vertical **cylinders** (radius 18..40, height ~28..65, each with an independent lean/tilt up to ±8 blocks);
  - 2-3 horizontal **rounded boxes** (slab layers, half-extents ~0.5-1.2x main radius, thickness ~2-4, rotated by
    yaw + pitched/rolled ±0.12-0.25 rad) embedded at stepped levels, echoing the layered plateau shelves;
  - primitive SDFs are combined with a polynomial smooth-min (`smoothK=5..7`), boxes have rounded-edge SDF
    (`rounding=1.7`) and a subtle 3D surface undulation (`0.85*noise3`) so silhouettes are softened, not sharp blocks.
  - Caves are free-form 3D noise rather than a fixed tunnel/sphere: `MOUNTAIN_CAVE_SCALE = 26.0` blocks (horizontal
    wavelength; vertical frequency 0.82x) and `MOUNTAIN_CAVE_DENSITY = 0.46` (upper noise tail carved; remapped
    `0.5 + 0.85*(0.72*n1 + 0.28*n2)` with a second 2.1x-frequency octave gives broad winding chambers and arbitrary
    numbers/placements of openings where the noise intersects the mountain hull). Above `poolY = baseY + 5.5` carved
    noise is `AIR`; below `poolY` only noise pockets inside broad 2D pool-mask patches and at least `CAVE_WALL_MARGIN=4`
    blocks inside the hull become `WATER`, enclosing cave pools in rock so water cannot leak through low cliff holes.
    Preview stats on seed 12345: ~36% air, ~2% water of hull voxels. Top surface rock gets moss/grass/podzol patches;
    cliff/side strata are horizontally banded stone/tuff/deepslate/mossy cobblestone/andesite.
- Structures empty, no vanilla carvers. Spawn origin searches for dry calm forest within 6 chunk rings.
- Features: `sonariaworld:redwood_tree` places single-trunk conifers (16-26 high) and giant 2x2-trunk redwoods
  (27-38 high) from mangrove wood + persistent spruce foliage (leaf positions use absolute `origin.getY() + y`).
  Crowns are not flat disks: each tier has a small shaped core plus 4-8 radial drooping leaf boughs (giant: 6-8,
  wider radius `8.6..10.2`; normal `4.5..5.7`), with per-bough random length, width, angle jitter and quadratic
  droop (1-2.6 blocks at tips), stepped leaf thickness and visible horizontal branch logs only in the lower/middle
  crown (`frac < 0.66`). Upper tiers shrink sharply (0.66x above frac 0.76, 0.42x above 0.88). Giant 2x2 crowns use
  true centre `origin+1.0` and finish in an irregular multi-peaked fork (main leaf spire + 2-3 extra spires at random
  offsets and heights); normal trees get one pointed spire. Trunks and branches use bark-sided `MANGROVE_WOOD`
  (mangrove log end rings read as red fruit from distance). `sonariaworld:redwood_bush` places small persistent
  plain/flowering azalea leaf domes. Biome vegetation also
  includes vanilla tall grass (`patch_tall_grass_2`), taiga grass, large fern, flowers, mushrooms, pumpkin,
  sugar cane, berry and firefly bush.
- Combined biomes: `AllModBiomesBiomeSource` automatically includes `sonariaworld:redwoods`; `CombinedSonariaChunkGenerator`
  routes the `redwoods` path to `RedwoodsChunkGenerator` (configured with `borderGrid=512`, rivers disabled locally
  because combined applies `RiverCarver` globally). To keep new Redwoods/desert borders seamless, combined mode also:
  clears all Arch/Layered formations and oases within the border corridor (`filterBorderFormations` + oasis
  `nearBorder`), clears Layered lowland relief similarly, rejects Redwoods ponds/mountains near borders, and blends
  Redwoods `baseHeight` into `ArchDesertField.baseHeight` over a 48-block smoothstep band at region borders.

### 16.3 Shared feature-based hydrology (`RiverField` / `RiverCarver`)
- Not a single endless level-set line anymore. `RiverField(seed, TerrainHeight, Density)` builds independent finite
  features deterministically on two coarse caches:
  - **Lakes** on `LAKE_CELL=160`, chance `0.36*density`: round/medium (32%, radius 8..13), elongated (38%, long
    radius 18..32, aspect 0.32..0.52) or big (30%, radius 15..24, aspect 0.72..1.02). Organic noise+3-lobe outline,
    one flat water level per lake (median of 24 rim terrain samples - 1); small noise islands in larger lakes.
  - **Finite rivers** on `RIVER_CELL=384`, chance `0.64*density` (fewer rivers per area than before, but each much
    longer: 180..340 blocks, ~25 arc-uniform vertices): procedural multi-octave heading meander (three sinusoidal
    heading modes + drift, resampled evenly) gives varied asymmetric bends/elbows instead of a two-bend cubic. Width
    varies strongly along the course: base half-width 1.7..6.0 (50% 1.7..2.7, 35% 2.7..4.3, 15% 4.3..6.0) times an
    81-point longitudinal width profile with three noise scales (`var = 0.38 + 0.58*v1 + 0.36*v2 + 0.24*v3`,
    ~0.38..1.56x, wavelengths ~31/12/6.5 blocks) plus a gentle downstream trend and 0.75..1 end fade.
    `RIVER_BASIN_CHANCE=0.50` of rivers swell over a 30..80 block stretch into a whole lake-like basin (+5.5..17
    half-width, up to ~50 blocks across; skewed, noisy lobes, irregular noise-warped shoreline); its water plane
    blends 82% toward one level instead of sloping through the bulge. **Organic center-deep beds:** river depth is
    shallow at the banks (`shallow=1.05+0.10*hw+0.65*riffle`) and much deeper in a wandering central trough
    (`deep=shallow+(1.8+0.42*hw+widthBonus)*(0.78+0.30*poolNoise)+0.9*riffle+0.75*detail+0.55*fineNoise`), weighted
    by `crossProfile=(1-|signedAcross-troughShift|/1.05)^1.55 * (1-acrossNorm^2.4)` (`signedAcross` = signed
    perpendicular distance from centerline including shoreline edge noise; `troughShift` = ±~0.3 noise-driven wander
    from centerline). Noise scales: pools ~45 blocks, detail ~8, fine ~4. Depth uses a soft saturation
    `floor(2 + 12.5*(1-exp(-(raw-1)/8.5)))` clamped 2..12 (no wide flat max-depth plateau); lake beds use the same
    soft 2..12 depth with warped radial falloff `(1-clamp(sd+0.35*warp))^0.9` times pool/ripple/fine noise, so lake
    centers are deep and irregular too. Island columns keep shallow `bedY`, islands appear only in wide stretches
    (`hw >= 3.6`). River bounds `minY=minS-16`. Water surface per vertex = smoothed terrain height - smoothly varying offset
    `0.85..2.2` blocks; no fixed `WATER_Y`. Rivers may cross biome borders rather than being clamped inside a biome.
    **Y-forks:** `RIVER_BRANCH_CHANCE=0.45` of rivers spawn one narrower Y-branch (19 samples, 48..150 blocks long)
    from a fork point at 28..68% of the main course, deflected +-26..52 deg with its own meander; branch width is
    50..72% of the main width at the fork, surface starts at the fork's exact water level and blends to terrain over
    the first 35% with slope cap; branch is queried together with its parent river (river query margin 180).
  - **Lake outlets** (`OUTLET_CHANCE=0.42*density`): narrow meandering rivers (52..110 blocks, 41-point varied
    width, no basin) flowing out of a lake; surface starts exactly at the flat lake level and blends smoothly over the
    first ~58% of the outlet toward local terrain-based river level. Independent river-lake connections; lakes/rivers
    otherwise remain separate features.
  - `Density` is 1.0 in Redwoods/standalone Redwoods, but only 0.25 in Arch/Layered desert regions of `all_biomes`,
    so hydrology is common in forest and present but rarer in deserts (Tundra density 0.65; river terrain callback
    uses Redwoods/Arch/Tundra `baseHeight` appropriately; Tundra rivers use `BankStyle.TUNDRA` with
    gravel/stone/coarse/moss/podzol/snow shores and no sand/mud). `TerrainHeight` in combined mode uses the shared
    global `CombinedTerrainHeight` field through each biome's baseHeight, so water levels follow real terrain and
    avoid fixed-Y
    abysses; river banks use tapered `bankExtra = 4.5 + min(hw,4.2)*1.4 + max(0,hw-4.2)*0.5` and `RiverCarver`
    cuts/fills smooth slopes preserving
    style-appropriate surface (forest grass/podzol/moss, desert sand/sandstone) with shoreY = waterY so banks are often flush
    with the water instead of one block higher. Forest river palettes avoid bright sand and MUD/CLAY noise: forest
    beds are 42% gravel / 12% clay / 26% coarse dirt / 16% dirt / 8% sand / no mud; forest inner shores 26% dirt /
    24% coarse dirt / 16% moss / 14% podzol / 16% gravel / 2% clay / 2% sand / no mud (grass/podzol/moss/coarse bank
    tops and dirt bank fill); Redwoods pond shores also use normal forest soil instead of MUD, pond rims use gravel/
    clay only underwater. Desert keeps sand/sandstone.
    River water profiles are slope-capped (`limitSurfaceSlope`, 0.85
    blocks/block) so neighbouring water columns differ by at most one water level. `RiverCarver` builds a 20x20
    sample grid per chunk (margin 2) and pre-bakes terrain-following height transitions without relying on fluid
    updates: every source-adjacent air cell at the same Y above lower water becomes the vanilla post-update state —
    flowing water block `LEVEL=1` (fluid amount 7) when touched by one higher source, or a source block when touched
    by >=2 higher sources (bootstrap cascade around corners). Banks are raised to at least the highest nearby water
    level (5x5 sample window) so lip water never hangs over land. Bank fill uses scattered hash-based
    gravel/mossy/stone inclusions
    (9-12% forest, 22% desert), never a periodic `(x+y+z)&3` checkerboard. Beds mix sand/gravel/clay, forest
    lakes/rivers get sparse seagrass/lily pads. The carver is **overhang/support-aware** so lakes/rivers cutting
    through mountains in any biome never leave floating single blocks: CHANNEL and ISLAND columns scan downward from
    just below the bed/island for the highest real solid below and fill any gap continuously (instead of trusting
    `solidTop`, which may be a distant shelf/cave roof); BANK checks support under `targetTop-1`, drops the bank
    surface to the grounded floor when the gap is deep (>3), otherwise fills small gaps, and clears everything above
    the final top before placing the surface block; bank flood-fill/raise also stays contiguous.
    **Cave/overhang lighting:** Redwoods mountain cave ceilings embed
    sparse `SHROOMLIGHT` (1.4% hash of air cells under rock, only when >=2 solid roof blocks); Arch formation
    overhang/cup-cave ceilings and Layered rim-tunnel ceilings embed sparse `GLOWSTONE` (1.5% hash, same 2-block
    roof guard).
  - **Bridges**: each standalone river has chance 0.14 to place one low natural land-bridge/causeway flush with the
    banks at a narrow, locally flat stretch (half-width 1.6..5.2, adjacent floor waterY difference <=1). The deck
    occupies the bank-top block layer (`waterY`, superellipse across `width+1.8..2.6`, 2.3..3.4 blocks wide along
    the river) and only replaces air/water, so it merges into existing banks and water continues underneath. Forest
    material mix is local ground/bank-like (grass 20%, moss 16%, podzol 14%, coarse dirt 14%, gravel 12%, dirt 10%,
    mossy cobble 8%, stone 6%); desert mixes sand/red sand/sandstone/smooth sandstone/gravel/stone. No floating
    stone arches or andesite.
  - `RiverField` instances are cached per seed in both Redwoods and combined generators (feature caches are
    thread-safe), so features are computed once across chunks. Applied to every chunk of `all_biomes` and standalone
    `redwoods`; standalone desert presets remain river-free.

## 17. Tundra biome (`sonariaworld:tundra`, preset `sonariaworld:tundra`)

Cold olive-green tundra with long layered mountains, snow patches, flat-floored overhang shelters and flat ponds.
- **Terrain:** `TundraField` (`common/worldgen`) rolling base hills `76 + 11*macro + 4.2*medium + 1.4*detail`
  (roughly 60..92); in combined mode `baseHeight` delegates to `CombinedTerrainHeight` (shared global field with
  Redwoods/Arch, Tundra low-frequency weight in `BiomeBorderField.lowSpecialWeights`; flat margin 0.045 / blend 0.12).
- **Dual-profile terraced ridges with blended ~20° ramps and redesigned tapered arc balconies:** `RIDGE_CELL = 320`,
  chance 0.84, center jitter ±18, half-length 110..155, half-width = clamp(max profile width, 58..98),
  `MAX_Y = 240`; combined ridge counts ~45-50 per 4096² (~10 within 700 of deep Tundra seed16), about 50% denser than
  earlier. Wavy outline: bent spine `spine = bend*(1 - (u/halfLen)²)` (`bend = ±0.18*halfLen`), `theta = atan2(qv,qu)`,
  lobe contour `edge = 1 + a2 cos(2(theta+twist*rad)+p2) + a3 cos(3(...)+p3) + a4 cos(4(...)+p4)` (amps ~0.06-0.13 /
  0.035-0.085 / 0.012-0.042, `twist = ±0.65`). Two profiles `A`/`B` share `6..7` layers, `step = 8.5..10.7`,
  `summitExtra = 11..20` and total height, with independent ramp/cliff order (A 2-3 ramps; B = A±1 clamped
  `1..layers-1`): ramp bands ~17-22° (`width = step/tan(angle)`, eased `t - 0.04 sin(2πt)`), smoothstep cliff risers
  (width 2.2..4.0), benches 2.0..4.8 blocks and rounded summit dome (`1 - (d/topD)^1.8`). Height at `(theta,d)` is
  `(1-mix)*A(d) + mix*B(d)` with
  `mix = clamp(0.50 + 0.30cos(2θ+φ2) + 0.12cos(3θ+φ3) + 0.08cos(2πu/halfLen+φu), 0, 1)` - cliffs on one flank become
  smooth ramps/merged terraces on another. Scaled by `skyline = 0.86 + 0.09cos(2.3πu+φ1) + 0.05cos(4.4πu+φ2)` and
  `heightFactor = 0.90 + 0.06cos(2θ+h2) + 0.04cos(3θ+h3)`, tilt ±0.045/±0.030 and smooth undulation
  `warpAmp 0.8..1.6 * (sin(u*0.025..0.045+φ)*cos(v*0.03..0.06+φ) + 0.4sin(...))` to avoid copied flat heights.
  **Arc balconies:** only cliff transitions (72% each) and only where their profile dominates the sector
  (`shelfGate = smoothstep(0.46, 0.72, profileWeight)`), arc mask `cos(freq*theta+phase) > threshold` (freq 1/2,
  threshold -0.18..0.27); `protrude 8..16` and thickness taper smoothly to zero at arc ends (no sharp slab cut); top
  anchors to the blended bench at `innerD`, rounds down up to 1.8 blocks toward the lip and inherits undulation;
  underside thickness = `5.5..8.0*(0.30+0.70*gate)*(1-0.28*outward) + bumpAmp(1.1..2.3)*gate*(0.35+0.65*wave)` (min 2,
  bumpFreq 3..6) giving an uneven hanging ceiling instead of a flat plate. **Smooth Tundra-border fade:** combined-mode
  ridges exist where center is low-frequency Tundra and fade to zero approaching any foreign biome: each column gets
  `ridgeFade = lowSpecialWeights(...)[1]` directly (smooth low-frequency Tundra weight; 0 outside/near borders and
  foreign biomes, smooth rise to 1 deep inside; probe confirms weight>0 is always smooth Tundra). `planColumn` stores
  `ridgeFade` + local `ridgeGround = height`, then `LayeredRidge.topBlockY/containsBlock(x,y,z,fade,ground)` blend
  dome/shelf top toward ground (`ground + (raw-ground)*fade`, shelf thickness scaled by fade) and skip the ridge
  when top <= groundTop. Mountains sink smoothly into lowland over the low-frequency border blend and leave no
  Tundra rock/snow/decor in foreign biomes. Never combine with noisy per-column border distance / binary biome
  checks (caused spike towers and checkerboard holes). Unified `useTundraDelegate` (checked before all other biomes
  in `buildTerrain` and cached chunk-level `getBaseColumn`) routes low-biome-Tundra chunks plus non-Tundra chunks
  whose ridge bbox intersects AND whose 5x5 sample has Tundra low weight >0; other foreign chunks stay on their
  local delegate, keeping Redwoods vegetation/ponds/rivers and desert decor intact (`RIDGE_QUERY_MARGIN = 310`).
  `applyBorderSurfaceOverride` skips ridge rock when local field top differs >3 blocks. Strata: banded
  stone/tuff/andesite/deepslate/mossy-cobblestone with occasional
  extra mossy bands; top surfaces moss/grass/podzol/coarse dirt/gravel or snow block; overhang ceilings get sparse
  `GLOWSTONE` (1.6% hash, ≥2-block roof guard).
- **Ponds:** `POND_CELL = 176`, chance 0.26, radius 9..27, aspect 0.55..0.97, organic noise+3-lobe outline, flat
  water level = min rim baseHeight − 1, basin floor `min(water-2.4, centerHeight-0.7)`, gravel/clay shore/bed (no
  mud), flush banks. Border clearance applied in combined mode.
- **Snow:** mask `0.68*n(0.018) + 0.27*n(0.045) + 0.05*n(0.12) + 1.0*altitude > 0.50` with
  `altitude = clamp((topSolid - 80)/50, 0, 1)`; sparse lowland snow patches, heavy snow caps on upper shelves/peaks
  (current single biome is the light/moderate summer look; winter-heavy seasonal overlay is a future layer).
  Snow-block tops are accepted tree ground.
- **Trees/features:** `TundraTreeFeature` (codec `tundra_tree`, placed feature count 4, heightmap OCEAN_FLOOR_WG)
  + reused `redwood_bush`: 52% snow-dusted layered spruce (8..14 high, persistent spruce leaves, 22% snow layers on
  upper exposed leaves), 34% birch/aspen (6..10 high, birch/oak leaf rounded crown, snow layers), 14% low wind-bent
  spruce (4..6 high). No giant trees.
- **Biome/preset/commands:** `biome/tundra.json` (olive grass #6d7a46, foliage #4f6a48, cold fog/sky/water colors,
  temp 0.25, taiga music, wolves/foxes/rabbits/sheep/etc., ores + vanilla taiga vegetation + `tundra_tree` +
  `redwood_bush`), `world_preset/tundra.json` (`sonariaworld:tundra` generator fixed biome), `normal.json` order
  `all_biomes`, `extinct_volcano`, `swamp`, `tundra`, `redwoods`, `layered_plateau_desert`, `arch_desert`, then vanilla;
  en_us lang entries;
  `/sonaria worldgen tundra [cellRadius]` teleports above nearest layered ridge. Combined world automatically
  includes `tundra` via dynamic biome source, routes it to `TundraChunkGenerator`, includes Tundra in surface
  override and river terrain/density.
- **Camera inspection / preview tooling:** `TundraVoxelRender.java` (temp `archpreview`, uncommitted) renders one
  specific area as an orthographic voxel image with real per-block solid/air cells so arc overhangs, gaps beneath
  them, strata and ramps are visible from any camera. Args:
  `seed centerX centerZ halfBlocks step borderGrid yawDeg pitchDeg scale outName [width] [height] [centerY]`
  (defaults 1400x860; output `archpreview/<outName>`; yaw around Y in degrees, pitch elevation; low pitch 8-16 for
  overhang profiles, 25-35 for top oblique; half 105-170 + step 1-2 + scale 2-4 for block detail; half 300 + step 3
  for context). `TundraRidgeList.java seed cx cz radius` prints ridge centers/layers/bboxes. A single isometric
  angle is not enough: always inspect at least four yaws (~25/115/205/295) plus a wider view. `TundraIsoPreview` is
  a legacy heightmap-only renderer (misses overhang gaps). Downloaded legacy Tundra reference screenshots are cached
  uncommitted at `archpreview/ref_tundra1..3.png` (+ crops); user-attached chat images are not stored on disk and
  must be reattached by the user if exact comparison is needed after context compaction. Latest user examples
  (Minecraft red diagonals + Roblox Studio wavy red contour lines) show the wanted descent language: broad smooth
  ~20° contour-following terrace slopes wrapping the mountain sides, not radial ramps. Combined-world border
  verification uses `CombinedTundraRender.java seed cx cz half step borderGrid yaw pitch scale outName [w] [h]
  [old|new]` (simulates real 16x16 chunk delegate routing; foreign delegate chunks show as simple base-height
  ground, making chunk-wall cuts obvious; `old` reproduces the redwoods bypass bug, `new` verifies the fix) plus
  `TundraBorderRidgeProbe.java` / `TundraBorderChunkDump.java`. Seed16 border ridge `(1402.3,-2214.5)` test renders:
  `combined_border_old_y25.png` / `combined_border_new_y25.png`, `border_old_zoom.png` / `border_new_zoom.png`,
  `border_fixed_zoom_a/b.png`. Zoom by lowering `half` and raising `scale` (half 200-230, step 2, scale 1.9-2.2).
  Never commit third-party reference images.

## 18. Swamp biome (`sonariaworld:swamp`, preset `sonariaworld:swamp`)

Swamp is built only from vanilla blocks: a slightly raised bog basin cut by a tangled network of shallow winding
channels and pools around mossy islands, with glowing surface crystal clusters, dark-trunked trees with lumpy
umbrella canopies and hanging glowing bulbs, teal/red giant mushrooms, bushes/ferns, and an underground worm-tunnel
cave network with small lit crystal chambers reachable by spiral slab-step entrance ramps (never a straight vertical
shaft). Not a mangrovelike prop-root forest: no prop roots or mud skirts, just rounded canopies, lichen/moss islands,
crystal spires and a wet tangled basin.

### 18.1 Files and registration
- `common/worldgen/SwampField.java` (pure Java, no Minecraft imports): terrain height, water network/depths,
  materials, crystal sites/shards, cave nodes/edges/rooms/entrances/lights/slabs.
- `neoforge/worldgen/SwampChunkGenerator.java` (`sonariaworld:swamp` codec): terrain/material fill, water
  post-processing, `RiverCarver` with `BankStyle.SWAMP`, cave light validation/placement, bottom-slab ramp steps,
  lily pads/seagrass, `getBaseColumn`, dry-island spawn origin, `MAX_Y=220`.
- Features: `SwampTreeFeature` (`sonariaworld:swamp_tree`), `SwampMushroomFeature`
  (`sonariaworld:swamp_mushroom`), `SwampBushFeature` (`sonariaworld:swamp_bush`).
- Resources: `biome/swamp.json`, `world_preset/swamp.json`, `feature/` + `placed_feature/` for the three features,
  `world_preset/normal.json` order (`all_biomes`, `extinct_volcano`, `swamp`, `tundra`, `redwoods`,
  `layered_plateau_desert`, `arch_desert`, then vanilla), `en_us.json` generator/biome names.
- `RiverCarver.BankStyle.SWAMP` palette (mud/clay/gravel/rooted dirt/coarse dirt/moss/mossy cobble/stone; no sand).

### 18.2 Terrain, water network and materials
- Fixed `WATER_Y = 80`, `SEA_LEVEL = 63`. Raw base `83.25 + 0.95*macro + 0.55*medium + 0.20*detail`
  (fbm macro `0.0068`, medium `0.021`, detail `0.055`). Dry land gets a crown `+1.25*(1-smoothstep(0.02,0.30,wf))`
  and a shore subtract `-1.10*smoothstep(0.22,0.43,wf)` (only when wet-capable), so island tops sit around
  81..85 (a few blocks above water) and shorelines flush near 81.
- `waterFactor` = max of:
  - primary channel `1 - smoothstep(0, thrA, |noise(warped*0.0108)|)` with `thrA = 0.085 + 0.115*widthMod`;
  - secondary connector channels `(1 - smoothstep(0, thrB, |noise(warped*0.0225)|)) * (0.35 + 0.62*wetGate)` with
    `thrB = 0.060 + 0.065*widthMod`;
  - broad pools `smoothstep(0.10, 0.30, fbm2(warped*0.0084)) * (0.62 + 0.38*wetGate)`.
  Coordinates are warped by ±19 blocks (`0.008`), `widthMod` is a slow noise (`0.0065`), `wetGate` comes from a slow
  district noise (`0.0042`). Wet districts grow connector channels and pools; dry districts keep mostly primary
  rivers, giving larger continuous islands (no grid, no high-frequency creek speckle/fragments).
- Shallow depth: `center=clamp((wf-0.43)/0.57,0,1)`, `shape=center^0.72`,
  `rawDepth = 0.80 + shape*(1.40 + 0.95*broad + 0.55*medium + 0.35*detail)`, floor and clamp 1..4. Typical channels
  are 1-2 deep with occasional 3-4 pools (standalone probe: ~32% / 48% / 20% of water columns at depths 1/2/3).
- Standalone water fraction ~40.7% (seed 16, 512x512); dry islands 81..85. Materials: island surface grass/moss/
  podzol/rooted dirt/coarse dirt/mud in broad coherent patches; shoreline band (`shore > 0.58`) mud/clay/gravel/
  tuff/moss; below surface dirt/rooted dirt/mud then banded stone/tuff/deepslate/mud/mossy-cobble. Water beds mix
  mud/clay/gravel with depth. No terracotta.
- **Water-level landing shelves (comfortable exits from water):** `planColumn` marks a dry wet-capable column as
  `shoreStep` when it has a direct 4-neighbour column that is actual water (`adjacentToWater`: neighbour
  `waterFactor >= 0.43` and passes the same `wetCapable` check) and passes the slow shoreline access selector
  `shoreAccessSelected = noise(x*0.031+57.3, z*0.031-19.7) + 0.45*noise(x*0.085-14.2, z*0.085+8.6) > -0.02`.
  Such columns get `groundTop = topSolid = WATER_Y = 80`, i.e. a solid block at water level (Y=80) with air at
  Y=81 — a flush block at the water surface where the player can calmly climb out instead of facing 1-3 block
  banks everywhere. Pad top material is non-soil (GRAVEL 24%, CLAY 22%, TUFF 24%, STONE 20%, MOSSY_COBBLE 10% by
  noise) so swamp trees/mushrooms/bushes cannot place on/block the exit; crystals are suppressed on pads; below
  the top block normal soil/rock fill continues and water containment is preserved (`dry groundTop >= WATER_Y`).
  Pads follow the shoreline in organic patches (selector wavelength ~30 blocks with fine 0.45 detail), leaving
  some higher banks and frequent flush shelves: standalone seed16 6281 exit columns out of 13554 shoreline columns
  (46.3%); combined swamp chunks 808/2504 (32.3%); `badExits = 0`. `ShoreExitProbe` (seed16 512x512): every water
  column can reach an exit (no unreachable), exit distance (4-neighbour BFS/Manhattan) histogram
  <=2 / <=4 / <=8 / <=12 / <=20 / >20 blocks = 13915 / 12665 / 21592 / 14764 / 19845 / 23979, avg 14.1.
  `SwampMapPreview` highlights pads pale cyan.
- Generator also adds lily pads (8.5% of water columns) and submerged seagrass (15.5% where depth>=2) after river
  carving, checking actual water blocks/surface.

### 18.3 Combined-world integration and containment
- `BiomeBorderField.lowSpecialWeights` supports four weights (`out[0]` Redwoods, `out[1]` Tundra, `out[2]` Swamp,
  `out[3]` Volcano); `AllModBiomesBiomeSource` sets `swampIndex` alongside redwoods/tundra/volcano. With the six-biome
  list sorted at runtime the indices are `arch_desert=0`, `extinct_volcano=1`, `layered_plateau_desert=2`,
  `redwoods=3`, `swamp=4`, `tundra=5` (these historical swamp probe results were measured before Extinct Volcano
  existed, with five biomes; the new Swamp test centre is around `(-180,600)` and re-checked with 0 leaks).
- `CombinedTerrainHeight.height` adds the swamp blend with a faster plateau rise:
  `ws = 1 - (1 - wSwamp)^8`; `height += (rawSwamp - arch) * ws`. This makes the swamp sit on a raised plateau
  that reaches water-ready height across most of the smooth Swamp region while staying seamless at the border
  (`ws=0` there). Max border-blend slope measured ~2.0 blocks/block at the steepest rim point, 99% of border columns
  <0.5 blocks/block.
- `SwampField.planColumn`: `wetCapable = sw > 0.35 && base >= WATER_Y + 2.15`; `water = wetCapable && wf >= 0.43`.
  Dry wet-capable columns are clamped to `groundTop >= 81`, and dry shore columns stay >=81 (base>=82.15 and shore
  subtract <=1.10), so any water column at Y=80 is bounded by solid land >=81; cracks/caves cannot touch it (below).
  Combined probe (`CombinedSwampProbe`) around `(-180,204)` (the seed-independent swamp climate region) reports
  ~18-23% water inside swamp-routed chunks and 0 normal/border leaks across seeds 16/12345/777.
- Combined routing: `CombinedSonariaChunkGenerator` has `swampDelegate = SwampChunkGenerator(borderGrid=512,
  applyRivers=false)`; `buildTerrain`/`getBaseColumn` route `swamp` low-biome chunks to it (after Tundra ridge
  priority, before layered/arch fallback), carves shared rivers with `RiverCarver.BankStyle.SWAMP`, includes swamp
  terrain (density 0.45) in the shared `RiverField` callbacks, and `applyBorderSurfaceOverride` repaints mixed-chunk
  columns using `SwampField.planColumn/terrainMaterial` (MUD/CLAY/GRAVEL/TUFF recognized as surface/subsurface).
  Combined `SwampField` rejects crystals near real borders (`withinBorderClearance(..., 3)`), cave nodes
  (`clearance 8`, `sw>0.40`), and edge rooms (`clearance 6`), while per-column crystal/cave gates use `sw>0.35` /
  `sw>=0.30`, keeping features inside the swamp region and intact.
- Combined swamp terrain/features are also routed through the shared river carver; `SwampChunkGenerator.buildChunk`
  pipeline runs before combined rivers (cave lights/slabs already placed; river carver is support-aware and seals
  gaps, overwriting occasional blocks only inside its own channel).

### 18.4 Surface crystal clusters
- Cell `CRYSTAL_CELL=72`; per cell chance 0.55; up to 6 candidate positions inside the cell (±23 blocks) tested for:
  dry area radius 4.8 (`isDryArea`, `waterFactor < 0.38` with center <0.36), combined swamp weight >0.35, and
  combined border clearance 3.0. Side shard centers must also sit on dry ground (`waterFactor < 0.39`).
- 2-4 shards per site; 22% giant. Main shard height normal 5.5..9.5, giant 12..16.5; side shards 30..72% of main.
  Shards are tilted elliptical faceted spires (`topAt`: broad prismatic body to r=0.40, tapered crown
  `1-((r-0.4)/0.6)^1.25`, lean `(dx*tiltX + dz*tiltZ)`, tilt 0.08..0.24). Materials (`SwampField` ids 16-18, 21-23):
  `CRYSTAL_CORE=SHROOMLIGHT`, `CRYSTAL_TIP=OCHRE_FROGLIGHT`, `CRYSTAL_BAND=MAGMA_BLOCK`,
  `CRYSTAL_RESIN=RESIN_BLOCK` (Block of Resin, orange amber texture), `CRYSTAL_GLASS=orange stained glass`,
  `CRYSTAL_GLASS_PALE=yellow stained glass` (in MC 26.4 these are `Blocks.STAINED_GLASS.orange()/yellow()`
  ColorCollection entries). Spiral dark bands `(y + (x>>1) + (z>>1)) % 5 == 0` and the pale `OCHRE_FROGLIGHT` top
  tip wrap all facets; body facet styles per column (hash-based):
  - ~44% amber resin prism: mostly `RESIN_BLOCK`, with a glowing `SHROOMLIGHT` seam (`band==2`) and occasional
    orange glass (14% of this family, `band==4`);
  - ~22% glowing prism: mostly `SHROOMLIGHT` with a `RESIN_BLOCK` seam (`band==3`);
  - ~16% stained-glass facet: alternating orange/yellow glass, pale yellow streaks near the crown, resin seam;
  - ~18% resin-dominant ridge: resin with `SHROOMLIGHT` and glass glints.
  Sample counts in a 256x256 area (`CrystalPaletteProbe`): core=105, tip=114, band=82, resin=126, orange glass=36,
  yellow glass=39. Cave floor crystal clusters and colossal tree root crystals also mix `RESIN_BLOCK` with
  `SHROOMLIGHT`/froglight and stained glass. Crystals sit only on dry land (`!water`, `groundTop`), never on
  landing pads (`!shoreStep`), never over an open cave/ramp mouth column (`caveHigh >= groundTop` suppresses the
  crystal column), and stand on the local ground top so they follow slopes.

### 18.5 Cave network, lit chambers and sealing invariants
- Grid `CAVE_CELL=96`; node chance 0.78 (combined requires `swampWeight >= 0.40` and border clearance 8);
  node center jitter ±20, `floorY = clamp(floor(rawBase)-20+rand(-1..1), 58, 65)`; 64% chambers (rx/rz 4.2..6.5,
  height 4.4..5.5) else small junctions (2.1..2.8 radius, 3.7..4.5 high). Edges (72% chance) are curved worm tunnels
  between cardinal neighbours (11 samples, bend up to 0.18*len capped 17, wobble 4, floor bump 0.4..1.1, baseH
  4.1..5.1, radius 2.05..2.6). 38% of edges get a mid-tunnel room (radius 2.7..3.5, height 4.1..4.9, 74% lit,
  border clearance 6 in combined); rooms/tunnels/chambers are unioned per column with `mergeSpans`.
- **Sealing guarantees:** global `CAVE_TOP_CAP = WATER_Y - 9 = 71`; ordinary cave/room spans are clamped to
  `safeMax = min(71, groundTop - 4)`. Water columns have `groundTop = 80-depth` (76..79), so ordinary cave air
  stays >=5 solid layers below water beds and >=10 layers below dry island surfaces; dry-column ramp/entrance
  columns are allowed above the cap only where `!water && waterFactor < 0.40`, inside a node dry area radius 7.0
  (all sampled `waterFactor < 0.36`), and ramp segments are validated at center/inner/outer offsets `<0.38` — no water
  column can be adjacent to any cave air at water height. `SwampProbe` checks: side leaks, water-column cave roof,
  cave air adjacent (8-neighbourhood) to any water column in the vertical water band 77..80, and wet/above-cap
  openings; seed16 512x512 and combined runs report 0 violations (`leakSide=0 waterCaveRoof=0 caveAdjacentWater=0
  waterAboveCap=0`).
- **Lit rooms:** 78% of chambers, 20% of junctions, 74% of edge rooms are `lit`. `caveLightsNear` emits:
  floor crystal clusters (main column 2-3 tall with TIP top and resin/core/band mixed body + two side shards
  1-2 tall using resin/core base and tip/glass top) and 1-2 embedded ceiling glowstone candidates. Generator validates placement: floor crystals only where the block is
  still air with non-air/non-water support below; glowstone scans upward from the nominal ceiling spot (up to +6)
  to the first actual solid block with air below (chambers/tunnels can merge to a taller ceiling), skipping water.
  Ramp glowstone candidates are emitted every 9 samples and placed the same way.

### 18.6 Spiral ramp entrances (replacing vertical shafts)
- Original draft used a straight 1-2 block vertical sinkhole shaft; replaced per user feedback (should not be an
  almost-vertical drop; the angle must be convenient to move in Minecraft, slabs allowed).
- 62% of chambers with dry area radius 7.0 (`waterFactor < 0.36`) build an `EntranceRamp`: 57-sample spiral from the
  dry island surface (`rawBase(center)+1.15`) down to `floorY`: 2.75..3.15 turns (sweep 17.3..19.8 rad), direction
  ±1, start angle random, center radius `3.95..4.25` with two slow radial wobbles (±0.22/±0.10; max footprint
  ~6.2 < dry radius 7.0), tunnel radius `1.50..1.60`, ceiling height `3.05..3.33`; every sample validated for water
  avoidance at center/inner/outer (±1.85) offsets (<0.38), up to 3 attempts.
- Slope: path length ~69-78 blocks, drop ~20-23 blocks ⇒ ~0.28-0.32 blocks/block (gentle spiral stairs). Each
  column precomputes per-coil layers (`EntranceRamp` 15x15 grid, up to 5 vertical layers; nearest-segment projection
  `layerMinF/layerMaxCeil`), so columns where the spiral winds multiple turns carry separate intervals. The carve
  quantizes the ramp surface to half-blocks: `halfSurface = round(f*2)/2`, `floorAir = floor(halfSurface)`;
  when `halfSurface` is x.5 the generator places a bottom slab at `floorAir` (`SwampField.rampSlabsNear` →
  `SwampChunkGenerator.placeRampSlabs`; `STONE_SLAB` ~62%, `MOSSY_COBBLESTONE_SLAB` ~19%, `TUFF_SLAB` ~19%; only
  where the cell is air with solid non-slab support below). Full cells stay full blocks, so the walking surface
  descends in 0.5-block increments; slabs are auto-stepped in Minecraft without jumping.
- Verified metrics: `SwampRampProbe` seed16 512x512 has 4 ramps, slopes 0.28-0.32, `maxStep=0.5` along centerline;
  `SwampRampBlocksProbe` recreates real carved columns/slabs from every ramp grid: 1036 neighbour pairs, max surface
  step **0.5**, 0 pairs >0.5 (628 same-level + 408 half-step pairs). `SwampProbe` reports no water adjacency/leaks
  from ramps. Combined seed16 area has 0-1 ramps, seed777 has 1 ramp (sparse but present, as expected from sparse
  cave nodes across climate lobes); `SwampRampProbe 777` slope 0.31 maxStep 0.5.
- Visually, a vertical slice through a ramp shows two curved slot columns opening into the chamber; 3D voxel
  renders show an irregular curved cave mouth spiraling down inside the island instead of a straight shaft.

### 18.7 Features and biome JSON
- `SwampTreeFeature` (placed count 3, `OCEAN_FLOOR_WG`): requires swamp ground + air origin; variants young 14%
  (h 6-8), umbrella 67% (h 10-14), giant 17% (2x2 trunk, h 16-21), colossal 2% (2x2, h 24-30). Single trunks may get
  a one-block crooked step (4..6 blocks up). Clearance checks trunk columns; thick trunks get buttress root logs on
  ground (4/6 roots, 3/4 length) and extra roots on some umbrella trunks. Canopy = main ellipsoid lobe + 1-4
  overlapping side lobes (`placeLeafLobe`: lumpy flattened ellipsoid with drooping rim at r^2>0.80), persistent
  `DARK_OAK_LEAVES` (`DISTANCE=1, PERSISTENT=true`) replacing only air/leaves. Hanging bulbs: 2-14 per tree
  (young 2-3, umbrella 4-7, giant 7-11, colossal 10-14), random positions under canopy, 1-4 `IRON_CHAIN` blocks
  down then a bulb `OCHRE_FROGLIGHT` 68% / `SHROOMLIGHT` 22% / `PEARLESCENT_FROGLIGHT` 10%, only in air. Colossal
  trees add 2-4 small root crystal spires using `RESIN_BLOCK`/`SHROOMLIGHT`/`MAGMA_BLOCK`/orange-yellow stained glass
  with `OCHRE_FROGLIGHT` tips beside the trunk.
- `SwampMushroomFeature` (placed count 2): 64% teal `WARPED_STEM` + `WARPED_WART_BLOCK` cap with ~15%
  `SEA_LANTERN` glowing spots, else `MUSHROOM_STEM` + `RED_MUSHROOM_BLOCK` cap; stem 3-5 high, cap elliptical radius
  2.1-3.5, 3 layers + top nub with drooping rim; stem/center must be clear air up to cap+2; caps only fill air.
- `SwampBushFeature` (placed count 4): rounded persistent `AZALEA_LEAVES`/`FLOWERING_AZALEA_LEAVES` dome (radius
  1.25-2.2, height 1.15-1.95, 28% flowering with 30% flowering leaf mixing) + sparse `MOSS_CARPET` skirt on open
  swamp soil.
- `biome/swamp.json`: attributes use `music.overworld.swamp`, natural spawns frog/bogged/slime/spider/zombie/
  skeleton/creeper/enderman/witch/bat/cow/sheep/pig/chicken/glow squid, fog `#93b6a8`, sky `#9ec3d4`, water fog
  `#1d4c5c`; effects water `#2a9db5`, grass `#4a7d5e`, foliage `#3d7a5c`, dry foliage `#7d6a4a`; temperature 0.8,
  downfall 0.9; `carvers: []`; ores in step 6; decoration `glow_lichen`, `swamp_tree`, `swamp_mushroom`,
  `swamp_bush`, `flower_swamp`, `patch_tall_grass_2`, `patch_large_fern`, `brown_mushroom_swamp`,
  `red_mushroom_swamp`, `patch_firefly_bush_near_water`.
- **Feature order cycle lesson:** vanilla requires the same relative ordering of shared placed features across all
  biomes; having `patch_large_fern` before `patch_tall_grass_2` in swamp while tundra/redwoods had the reverse caused
  `IllegalStateException: Feature order cycle found ... [swamp, tundra]` on combined chunk generation. Keep order
  flower → tall grass → large fern → mushrooms → firefly bush.

### 18.8 Command and preview tools
- `/sonaria worldgen swamp [cellRadius]` (default 12 crystal cells): `SwampField(seed, REGION_BLOCKS)` →
  `nearestCrystal` scans crystal cells for a placed crystal whose center column actually has `crystalTop>0`, teleports
  5 above the crystal top facing 35°/24° and reports coordinates/top/ground/spire height; if none, falls back to
  `nearestDrySpot` (dry, crystal-free ground; in combined requires swamp weight >0.3) within min(360,
  max(96, cellRadius*20)) blocks, teleports 9 above ground and reports dry island coordinates.
- Offline tools (temp `archpreview`, uncommitted):
  - `SwampMapPreview <seed> <cx> <cz> <half> <borderGrid> <outName> [pxPerBlock] [land|cave]` top-down map + stats
    (water %, depth hist, crystals, shafts/openings, cave columns, base/ground range).
  - `SwampSceneRender <seed> <cx> <cz> <half> <step> <borderGrid> <yaw> <pitch> <scale> <outName> [w] [h] [centerY]
    [features 0|1]` orthographic voxel render of terrain/caves/water/crystals plus simulated
    trees/mushrooms/bushes/chain bulbs; use multiple yaws and top view (steps: render `half 110 pitch 62` top;
    close yaws 25/115/205/295 pitch 12-24 scale ~7).
  - `SwampProbe <seed> <cx> <cz> <half> <borderGrid>` water/cave seal validator + stats.
  - `SwampCaveSlice <seed> <cx> <cz> <half> <borderGrid> <outName> [px]` vertical cross-section through the first lit
    chamber/ramp spot.
  - `SwampRampProbe <seed> <cx> <cz> <half> <borderGrid>` centerline slope/steps; `SwampRampBlocksProbe ...` real
    carved column + slab surface neighbor-step check (reports badPairs/maxStep/hist).
  - `CombinedSwampProbe <seed> <cx> <cz> <half>` simulates combined chunk routing around a swamp region and checks
    water containment/leaks; `FindSwamp <seed>` prints swamp region point/bbox; `SwampSlopeProbe` border rim slope
    stats; `CrystalProbe` inspects crystal site acceptance; `ShoreExitProbe <seed> <half>` reports water-level exit
    coverage and per-water-column nearest-exit distance histogram; `CrystalPaletteProbe` counts crystal material mix.
- Verified results (seed 16 unless noted): standalone 512x512 water 40.7%, depths 1/2/3/4 = 33949/50414/22397/0,
  crystal columns 295 (max spire 16), cave columns 16155, ramp opening columns 167, ramp slabs 116 candidates in one
  256x256 quadrant, 4 ramps; all seal violation counters 0; water-level exits 6281/13554 shoreline columns (46.3%),
  `badExits=0`; `ShoreExitProbe` avg nearest exit 14.1 blocks (77% water columns within 20, 0 unreachable).
  `CrystalPaletteProbe` in 256x256: core=105, tip=114, band=82, resin=126, orange glass=36, yellow glass=39.
  Combined at `(-180,204)`: swamp chunks ~406/961 of a 480x480 area, water 18-20% inside swamp chunks, crystal
  columns 11-72 depending on seed, water-level exits 808/2504 shoreline columns (32.3%), zero leaks; seeds
  12345/777 also zero leaks.
- Smoke tests: dedicated server `level-type=sonariaworld\:swamp` and `level-type=sonariaworld\:all_biomes` with
  `level-seed=16` both reached `Done` with no registry/datapack/feature-sorter errors (after fixing the feature order
  cycle).

## 19. Extinct Volcano biome (`sonariaworld:extinct_volcano`, preset `sonariaworld:extinct_volcano`)

The biome is deliberately named **Extinct Volcano** (id `extinct_volcano`, codec `sonariaworld:extinct_volcano`; the
command shortcut stays `/sonaria worldgen volcano`). It is an inactive volcanic wasteland: lava exists only in a
closed summit crater lake, and exterior "magma" is embedded `MAGMA_BLOCK` in cooled flow crests and sparse cracked
strata, never spreading surface lava. Visual palette is dark blackstone/basalt/deepslate/tuff between a layered
terrace-desert silhouette and a Tundra-like massif; vanilla blocks only, no terracotta.

### 19.1 Files and registration
- `common/worldgen/VolcanoField.java` is pure Java (no Minecraft imports): analytic lowland, volcano sites, crater
  lava, hollow interior + flat tiers + exit pools + entrance tunnels, spires, mini-ridges, cooled flows and ponds.
- `neoforge/worldgen/VolcanoChunkGenerator.java` (codec registered as `extinct_volcano` in `WorldgenRegistry`) fills
  columns, marks water for post-processing, places entrance bottom slabs, calcite + `POINTED_DRIPSTONE` stalactites,
  ceiling `GLOWSTONE` vents and hollow-interior mangrove trees (all deterministic/direct in the chunk pass; there is
  no custom placed feature type). It also implements `getBaseColumn`, calm dry-lowland `getOrigin`, and reports
  worldgen info on the debug screen.
- Resources: `data/sonariaworld/worldgen/biome/extinct_volcano.json`,
  `world_preset/extinct_volcano.json` (fixed biome + `sonariaworld:extinct_volcano` generator),
  lang entries `generator/biome.sonariaworld.extinct_volcano = "Extinct Volcano"`, and `normal.json` order
  `all_biomes`, `extinct_volcano`, `swamp`, `tundra`, `redwoods`, `layered_plateau_desert`, `arch_desert`, then vanilla.
- Biome JSON: basalt-deltas background music, white-ash ambient particles (append), fog `#3d3942`, sky `#5f6c7a`,
  water fog `#14262e`, water `#2b6b80`, grass `#49503a`, foliage `#36432f`, dry foliage `#3e3329`, temperature 0.65,
  downfall 0.2, `carvers: []`; spawns bat/goat/zombie/skeleton/spider/creeper/slime/enderman/witch. Feature lists:
  identical stage-6 ore sequence as the other mod biomes and only `minecraft:glow_lichen` in stage 9, so the biome is
  a cycle-safe ordering subset for feature sorting in combined worlds.

### 19.2 Lowland, volcano cones and closed crater lava
- Constant `MAX_Y = 240`, `SEA_LEVEL = 63`; dark lowland base `73.4 + 5.6*macro(1/4.5k,fbm2) + 2.8*medium(0.015) +
  1.1*detail(0.050)` (about 66..82), dark soil/rock palette (`GRASS`, `COARSE_DIRT`, `PODZOL`, `SOUL_SOIL`, `GRAVEL`,
  `BASALT` on rock patches; strata `BLACKSTONE`/`BASALT`/`SMOOTH_BASALT`/`POLISHED_BLACKSTONE`/`DEEPSLATE`/`TUFF`/
  `POLISHED_BLACKSTONE_BRICKS`).
- Volcano sites: cell `VOLCANO_CELL = 380`, chance 0.86 standalone / 0.46 combined worlds, centre jitter ±40, radius 84..110, aspect 0.88..1.12,
  random angle, height 64..92, `baseY = floor(lowBase(centre))`; organic outline `edge = 1 + 0.085 sin(2θ+φ2) +
  0.055 sin(3θ+φ3) + 0.030 sin(5θ+φ5) + 0.035 noise2(0.020)` clamped 0.80..1.20 (`localD = rr/edge`), so footprints
  are irregular ovals. Exterior profile is a terraced cone: 6 terrace bands on the flank (`q*6`, 68% flat bench),
  small rough noise, crater bowl inside `craterR = 0.19..0.24`; `rimR = craterR + rimW` (`rimW = 0.05..0.08`);
  `craterDepth = 12..16`; `lavaY = floor(baseY + height - craterDepth*0.55)`.
- Crater lava lake exists only where `localD < craterR` and `terrainFloor < lavaY` (inside the closed rim), plus
  `carvers: []` and no surface lava/spring elsewhere. `terrainMaterial` includes `fluidLevel` in its fill limit, so
  `LAVA` fills the bowl up to `lavaY`; generated walls/rim around it are solid rock. Exterior magma is only sparse
  `MAGMA_BLOCK` cracks in rocky strata below the crack-free top block, or patchy `MAGMA_BLOCK` on cooled flow crests.

### 19.3 Hollow dome interior and slab-stepped entrance tunnels
- Every volcano is hollow beneath the crater/lava floor: `hollowR = 0.62..0.70` (fraction of radius),
  `roofShellNoise = 8 + floor(1.8*(0.5+0.5*noise2(0.055)))` (8..9 solid roof blocks), and
  `ceilY = terrainFloor - roofBlocks + 1`; the interior exists only when `ceilY >= floorBlock + 4`. The hollow base
  floor is one continuous level `tierY[*] = interiorBase = baseY + floor(height*0.09)` (the old 1-block concentric
  tiers were visually flat and made 3-4 block interior layers/ramps impossible). Because the crater lava's surface is
  above the exterior crater floor while the hollow ceiling is roof blocks below it, a solid rock seal always
  separates lava from the hollow (even directly beneath the crater); interior pool depth is forced to 0 under
  `localD < craterR + 0.03` and on terraced mounds/ramps. Interior floor material is soil/rock or pool bed
  (`MUD`/`GRAVEL`/`SOUL_SOIL`); interior water pools use `poolNoise(0.052/0.125) >= 0.27` (depth 1, or 2 when
  `> 0.46`), require roof clearance, and are suppressed within 2 blocks of any entrance tunnel column and
  everywhere a mound/ramp is active (`interiorGroundAbsHalf != MIN_VALUE`), so pools cannot leak into passages or
  break ramp geometry. `VolcanoChunkGenerator` marks every water block for post-processing.
- **Terraced interior terrain and walkable ramps (`InteriorArc` + single-tier `InteriorMound`s):** the interior
  relief combines **2 curved arc terraces per site** (`InteriorArc`) with **3..4 organic elliptical mounds per
  site** (`InteriorMound`). Each arc is an annular sector (`halfSpan .55..1.00 rad`, `innerT .46...54`, outer radius
  `ARC_OUTER_T=.88`, `ARC_SHELF_SPLIT=.34`, organic noisy inner/outer/angular edges) with either one or two flat
  shelves; every riser is **3 or 4 blocks** high (two-shelf arcs rise 6..8 total). Each arc has a radial ramp
  (`rampHalfWidth .85..1.15`, angle within `±.55*halfSpan`, clear of entrances) with a two-stage profile: floor ->
  lower shelf height across `[rampTStart, innerT]`, flush across the inner shelf `[innerT, tMid]`, then climb lower
  shelf -> top height across the outer shelf `[tMid, rampTEnd]` and a flat landing to `ARC_OUTER_T`, so both arc
  shelves are walkable. Mounds (round rx 7..13, elongated rx 12..20, rz 4.2..6.2; wobbly edge
  `1 + 0.12 sin(3θ+p1) + 0.06 sin(5θ+p2) + 0.08 noise2(0.10)` clamped 0.74..1.26) are single-tier `step = 3..4`
  plateaus (`qq < 0.74`): the earlier 2-tier mounds were removed because their narrow lower shelf had no room for a
  second gentle ramp and sat unreachable. Each mound has a 2-3 block wide half-slab ramp (`plateauU` solved from
  `qTarget = topThreshold*0.62`, foot base = min floor around approach, `rampStartU = plateauU + max(4, 2.2*rise+2)`,
  slope <=~.45 blocks/block). Arc and mound heights are absolute/interpolated in half-block steps (`ColumnPlan.rampSlab`
  marks odd half-steps; `VolcanoChunkGenerator.placeRampSlabs` places bottom `BLACKSTONE_SLAB`/
  `POLISHED_BLACKSTONE_SLAB`/`TUFF_SLAB` before stalactites/trees), and corridor membership is exposed by
  `inInteriorRampCorridor`/`nearInteriorRampCorridor` (spires, trees and stalactites skip ramp corridors). Arcs/mounds
  avoid entrances, pools and each other; corridors stay inside `hollowR*0.90`. `VolcanoRampWalkProbe` seed16 6 sites:
  61..96 slab columns/site, 83..131 adjacent corridor pairs, **badPairs(>0.5)=0, maxStep=0.50** on every site.
  `VolcanoWalkReachProbe` flood-fill of every hollow column with step <=0.5 (water traversable, spires blocked) finds
  99.9%+ of elevated terrace columns reachable from the base floor on standalone and combined sites (only occasional
  1-2 isolated single-cell quantization bumps at terrace corners remain, no ramp is blocked).
- **Interior lighting and growth:** 34..49 `GlowSpot`s per site (plus one per fifth tunnel sample);
  `VolcanoChunkGenerator.placeGlowSpots` places a **3x3 `GLOWSTONE` ceiling-vent cluster** around every spot
  (solid roof above air only), lighting the dome; embedded glowstone flecks also appear in interior floor rock.
  8..13 interior spires (heights 3..10, absolute terrace base, off ramp corridors, clamped below ceiling); 26..41
  stalactite candidates (55% 0-2 `CALCITE` blocks + 1-3 `POINTED_DRIPSTONE` hanging modules with
  `TIP_DIRECTION=DOWN`, base/frustum/middle/tip, clipped by actual floor/ceiling, off ramp corridors); 4..6 dark
  interior trees per site on real soil patches (`buildTrees` tries 170, only `GRASS`/`PODZOL`/`COARSE_DIRT`/
  `SOUL_SOIL`, never gravel, off ramp corridors) built by the chunk generator as a curved 1-block bend trunk of
  `MANGROVE_WOOD` with rounded persistent `DARK_OAK_LEAVES` + occasional `AZALEA_LEAVES` lobes that only fill air
  (generator validation still skips a tree if its bent trunk cell hits higher terrain; `TreeSmokeFind` checks the
  actual trunk cells). `VolcanoBlockSamples` + server smoke asserted lava, air, water, calcite, pointed dripstone,
  glowstone, mangrove log, entrance slabs and interior ramp slab blocks in real chunks.
- Each site gets 1 or 2 `EntranceTunnel`s (second with 35% chance, roughly opposite side). A tunnel has 25 samples
  from `startR = radius*(1.04..1.08)` (outside the cone, open mouth) to `endR` inside `hollowR*(0.70..0.80)` (retreats
  if the end is not safely inside); half-width radius ~2.35..2.9, height ~4.2..5.1, gentle bend; floor ramps from
  `floor(lowBase(mouth))+1` to the interior base floor over the first 61% then follows the base floor. Carving applies
  `tFloorAir..min(tCeilAir, exteriorTop)` through exterior rock; inside the hollow it clamps the tunnel floor above
  the interior floor, and `EntranceSlab`s are placed where the quantized walking surface is a half-step (bottom
  `BLACKSTONE_SLAB`, `POLISHED_BLACKSTONE_SLAB` or `TUFF_SLAB`; only in air above solid non-slab support). Interior
  relief/ramps are suppressed on every tunnel grid column so the path stays flush and unobstructed.
  Standalone `VolcanoEntranceProbe` seed16 (4 sites/4 entrances in a 520x520 area): open mouths=4, open starts=4,
  ends in hollow=4, blocked cells=0, fluid hits=0, 2433 neighbor pairs, `badPairs(>0.5)=0`, `maxStep=0.5`.
- `VolcanoMapPreview`/`VolcanoVoxelRender`/`VolcanoSlice` plus the probes show dark terraced cones, orange crater
  lakes, rim spires, cracked cliffs, flow ribbons, lit hollow interiors with terraced mini-hills, pools, stalactites
  and trees; interior tree probe: 19/19 valid trees on hollow soil columns in the standalone sample window.

### 19.4 Exterior spires, mini-ridges, cooled flow ridges and ponds
- **Spires (varied kinds and groups):** each `SpireSite` has a `kind`: `SPIRE_NEEDLE` (sharp jagged leaning spike,
  original profile), `SPIRE_PILLAR` (smooth thick rounded pillar/blunt tooth: lobeAmp .035, rounded
  `pow(1-rr^3,.55)` profile, low jag amplitude .03/.018, radius `2.2..4.2 + h*.035` plus lowland `2.0..4.0`, zAspect
  .78..1.02, low bend) or `SPIRE_BLADE` (narrow tilted fin with zAspect .42...66, lobeAmp .08). Flank/rim spire
  groups use 4 per-site `spireFamily` distributions (`rng.nextInt(4)`): (0) dense rim needle crown 14..20 flank
  spires restricted near rim + 5..8 rim, mostly needles; (1) sparse giants 8..13 flank + 2..4 rim, hScale 1.22, mostly
  thick pillars/blades; (2) clustered groups on two opposite sectors (`clusterA/B`, 72% of spans within ±.48 rad),
  18..25 flank + 3..7 rim; (3) mixed spread forest 15..23 flank + 3..7 rim. `SpireVarietyProbe` seed16 shows families
  1/2/3 and every kind present at individual sites (e.g. family1: 11..17 spires, 6..9 pillars; family2: 24..29 spires,
  5..8 pillars and 5..10 blades; radius up to ~5 blocks, heights to ~35). Lowland `SpireSite`s on `SPIRE_CELL = 30`
  (chance 0.68, jitter ±16) also mix needle 56% / pillar 24% / blade 20% with heights 5..36; rejected on
  volcano/ridge slopes; in combined worlds they are not additionally weight/border-gated, so volcano-delegated chunks
  keep standalone-like density. All render via `spireMaterial` (polished blackstone/deepslate tip, mixed dark shaft),
  no floating tops (`spireTop` absolute, material drawn from the actual exterior upward).
- **Mini-ridges:** `RidgeSite` on `RIDGE_CELL = 124` (chance 0.66, jitter ±26), half-length **20..46**, half-width
  **2.3..4.5**, height **20..40**, **4-6 sharp peaks** evenly spread along the spine (`s = -0.74..0.74`, `peakW
  0.075..0.16`, `peakH` 0.46..1.0 with two full peaks): connected narrow wall `wall = 0.26 + 0.74*crest` with
  `pow(1-d, 1.45)` towers, `1-|u|^6` length envelope, `(1-|v|)^1.58` narrow cross-section and two-scale jag noise
  (`0.25`/`0.55` frequencies) — reference-style connected high jagged ridge instead of isolated peaks. Rejected on
  volcano slopes. In combined worlds ridges are accepted when the cell centre lies in the low-frequency or full
  `extinct_volcano` biome, their height is multiplied by the global `max(wv, coreMask)` field, and
  `RidgeSite.maskAt` (ellipse `halfLen+3`, `halfWid+3`, fade to `q=1.35`, tightened from +6/+7 q=1.45) is included in
  `combinedCoreMask`; chunk routing uses the actual rotated ridge rectangle (`combinedRidgeCoreIntersects` /
  `ridgeAt`, priority below plateau footprint and Tundra ridges). Ridges keep full height/dark rock inside their core,
  and surface override skips `coreMask >= 0.99`. `VolcanoFeatureStats` standalone maxRidge ~31-38; combined maxRidge
  31.6 at the near-origin probe.
- **Cooled flow ridges:** lowland `FlowSite` on `FLOW_CELL = 96` (chance 0.42, jitter ±24, length 32..68, 17
  samples, half-width 1.7..2.9, height 1.3..2.6) plus 3..5 outward flows per volcano site (15 samples, starts at
  `0.30..0.50 * radius`, ends at `0.95..1.13 * radius`, half-width 1.8..3.0, height 1.8..3.4, curved; built for all
  sites in combined mode inside the routed core). Rasterized
  `FlowPath` grids add a raised crust; crest noise (`0.075` + `0.20` octave, threshold > 0.22, hash < 0.72) swaps
  patches of the crust top to `MAGMA_BLOCK`; the rest is `BLACKSTONE`/`BASALT`/`SMOOTH_BASALT`/`POLISHED_BLACKSTONE`
  strata. No lava liquid is placed.
- **Ponds:** `PondSite` on `POND_CELL = 56` (chance 0.50, jitter ±12), radius 2.4..5.0, aspect 0.65..1.0, rejected
  on volcano/ridge slopes or near an entrance, rim flatness check `maxRim-minRim <= 2.4` over 20 samples;
  `waterLevel = floor(minRim) - 1`, shallow basin below, generated water marked for post-processing; no leaks
  (`VolcanoProbe pondWaterLeaks=0`, combined too). In combined mode ponds only require the centre to be in the
  volcano low-biome; rim/center base heights are sampled from combined `surfaceBaseHeightAt`/`baseHeight` so water
  levels match blended terrain and remain contained.
- **Surface decoration (`VolcanoChunkGenerator.decorateSurface`):** deterministic hash scatter run after terrain
  (in combined worlds after surface override; border mode uses nearby volcano-painted columns as a 2-block proximity
  hint). ~7.5% of columns inside volcano-delegated chunks (5.5% in border-mode foreign chunks near volcano patches)
  get one of: small rock piles/boulders 1-3 high (`BLACKSTONE`, `BASALT`, `TUFF`, `SMOOTH_BASALT`, `COBBLESTONE`,
  `GRAVEL`, `OBSIDIAN`; 36% also place a 1-block neighbor), `DEAD_BUSH` on valid sand/dirt/coarse/podzol/rooted soil,
  thin `BASALT` stubs 2-4 high, `MAGMA_BLOCK` outcrops 1-2 high, `OBSIDIAN` shards 1-2 high or tuff/gravel pebbles.
  Decor never replaces water/lava/leaves/logs, only sits on air above valid decorative ground, and calls
  `field.planColumn(...).inAir(top+1)` to avoid blocking entrance tunnels/hollow openings. This plus border scatter
  makes the dark lowland and ragged biome transition visibly populated instead of empty flat terrain.
- **Probe results (seed 16, final terraced arcs/mounds + spire mix):** standalone site `(176,176)` `VolcanoProbe
  16 176 176 170 0`: lava=311 columns, water=1413 (interior=1089), hollow=11.7%, spires>exterior=1.1%,
  `lavaLeaks=0 lavaUnderHollow=0 hollowLavaClose=0 interiorWaterLeaks=0 pondWaterLeaks=0`, extras slabs=24
  stalactites=38 glowSpots=42; `VolcanoEntranceProbe 16 176 176 160 0`: 1 site/1 entrance open mouth/start/end,
  blocked=0, fluid=0, 622 step pairs badPairs=0 maxStep=0.5; `VolcanoHollowProbe 16 176 176 1 0`: 8 sites, all
  expected hull samples present (missing=0, outsideHollow=0); `VolcanoRampWalkProbe 0`: 6 sites 61..96 slab columns,
  0 bad corridor pairs maxStep=0.50 (see 19.3); `VolcanoWalkReachProbe 0`: >99.9% elevated terrace columns reachable.
  Combined site `(-929,-917)` `VolcanoProbe 16 -929 -917 170 512`: lava=258 columns, water=1219 (interior=1113),
  hollow=11.2%, spires=1.0%, all leaks 0, extras slabs=167 stalactites=40 glowSpots=42. `VolcanoTreeProbe` verifies
  plan/soil of every tree spot; `TreeSmokeFind` additionally checks actual trunk-cell air incl. bend (e.g. standalone
  4/5 and combined 6/6 spots placeable; one skipped when its bend hits a higher terrace, by generator validation).
  `SpireVarietyProbe` confirms families/kinds variety across 7 standalone/combined sites (±16 cells): flank groups
  11..29, needles 2..16, pillars 5..9, blades 1..10, widths to ~5.0, heights to ~35. Combined site and tree/ramp
  assertions are verified in real generated chunks by the dedicated-server smoke below.

### 19.5 Combined world, command, preview tools and smoke tests
- **Combined integration:** weight index 3 in `BiomeBorderField.lowSpecialWeights` (`out[3]` Volcano) with
  `BiomeBorderField.volcanoIndex`; `VolcanoField.baseHeight` returns the combined height when `borderGrid>0`;
  `CombinedSonariaChunkGenerator` routes `extinct_volcano` chunks (terrain, `getBaseColumn`, `getOrigin`), includes
  `VolcanoField` in surface override, sets `RiverField` density 0 in the volcano biome but runs `RiverCarver` with a
  `ColumnProtector` that skips `combinedCoreMask > 0` columns (containing any adjacent water with a solid lip) so
  shared lakes continue across volcano chunk borders without touching the lava seal/hollow. `ArchDesertField.oasesNear`
  filters border-crossing oases when `borderGrid>0`, matching Layered lowland and preventing cut oasis lakes. **Smaller smarter core mask + split routing:** combined sites are
  accepted when the cell centre is in either the low-frequency or the full jagged `extinct_volcano` biome;
  `CombinedTerrainHeight` computes `wv = 1-(1-w[3])^6`, `coreMask = VolcanoField.combinedCoreMask(seed,x,z)` and
  uses `eff = max(wv, coreMask)` with `VolcanoField.combinedRawHeight` (combined-accepted sites + ridges only).
  `coreMask` is now 1 only inside the actual organic cone footprint (`site.localD<=1.0`) plus narrow entrance-tunnel
  mouth strips, fading to 0 over `CORE_FADE_BLOCKS = 14` blocks outside (no old `radius*1.30+8` circle / `+0.35r+8`
  ring); `RidgeSite.maskAt` is ellipse `halfLen+3`/`halfWid+3` fade to `q=1.35`. Seed16 site `(-929,-917)` r98
  `VolcanoCoreShapeProbe`: fullMask 37202 cols vs old 57311 (0.65x), anyMask 49408 vs old outer 98645 (0.50x),
  every cone column has full mask and `missingCone=0`. **Routing** uses actual features via cached
  `combinedSiteCoreIntersects` (cone outline sampling + exact edge refine, entrance `floorAir` cells, flow path
  grids, flank-spire footprint circles) and `combinedRidgeCoreIntersects` (actual rotated ridge rectangle `ridgeAt`);
  priority in `buildTerrain`/`getBaseColumn`: volcano site core > Tundra ridge > plateau footprint > volcano ridge core
  > low-biome route. `applyBorderSurfaceOverride` skips columns with `combinedCoreMask >= 0.99`; core-routed foreign
  low-biome chunks call `decorateSurface(... borderMode=false, volcanoHint=coreMask>0.02)` so volcanic boulders only
  cover the actual cone/ridge core, not neighbor terrain. Combined lowland features no longer require full weight:
  spires are un-gated, ridges are accepted by low/full biome and use the masks above, flows/ponds require only the
  volcano low-biome centre (pond heights from combined terrain), site flank spires/site flows stay in the routed core.
  `VolcanoChunkGenerator.getOrigin` uses the same `borderGrid`.
  **Stronger border noise + feature scatter:** full-climate octaves 5..9 weights were raised from
  `.016/.009/.006/.0024/.0010` to `.030/.024/.018/.010/.004` (`FREQ5..9 = 1/17,1/8,1/4,1/2.2,1/1.3`) while the
  4-octave low-frequency blend weights stay unchanged; smooth-vs-quart mismatch rises from ~0.67% to ~1.40% on a
  1200x1200 origin map and `BorderNoise6Preview` shows visibly ragged borders with bays/fingers. Combined volcano
  chunks are decorated after surface override (`decorateSurface(... borderMode=false)`), and foreign chunks whose
  smooth columns include volcano surface patches get a borderMode scatter pass using `volcanoHint` (2-block dilation
  around those columns; 5.5% column chance). **Density tuning + verification (seed 16):** `BiomeBorderField` uses
  `VOLCANO_CENTER_RADIUS=0.66` (others 0.58), shrinking the volcano climate wedge to 10.2% global share (~14.7% in
  the ±3k origin window; Layered Plateau grows to 18.0% global / ~20.0% near origin, Arch 22.0%), and
  `VolcanoField.computeVolcano` chance is 0.86 standalone vs 0.46 combined: 64 accepted combined sites in ±16 cells
  (5.9%) vs 180 before, nearest at `(-929,-917)` (r98, rimTop=152). Combined site `(-929,-917)` `VolcanoHollowProbe`
  all hull samples intact (missing=0), `VolcanoEntranceProbe` 1/1 open blocked=0 maxStep=0.5, `VolcanoProbe
  16 -929 -917 170 512`: lava=258, water=1219 (interior=1113), hollow=11.2%, spires=1.0%, all leak counters 0, extras
  slabs=167 stalactites=40 glowSpots=42; standalone site `(176,176)` `VolcanoProbe 16 176 176 170 0`: lava=311,
  water=1413 (interior=1089), hollow=11.7%, spires=1.1%, leaks 0, extras slabs=24 stalactites=38 glowSpots=42.
  `VolcanoRampWalkProbe 0/512` 0 bad pairs maxStep=0.50; `VolcanoWalkReachProbe` 99.9%+ elevated terrace columns
  reachable; with 7 biomes `CombinedSwampProbe 16 -896 912 320` reports 0 leaks, swampChunks=1108, water 8.7%.
  Combined nearest plateau `(256,-249)` (r31, y=84..110) and foreign-route chunk `(2,-28)` produce the expected
  sandstone/red_sandstone blocks in the combined smoke below (re-run after core/noise/Plains changes: all `PROBE_OK`).

- **Command:** `/sonaria worldgen volcano [cellRadius]` (default 8 volcano cells, 380-block cells) uses
  `VolcanoField(seed, borderGrid)` where `borderGrid` is 512 only for `CombinedSonariaChunkGenerator` and 0 for
  standalone preset, calls `nearestVolcano`, and teleports to the first entrance mouth facing the centre with a
  message reporting centre/rimTop/radius/entrance coordinates. Help text includes `volcano`. Likewise
  `/sonaria worldgen plateau|tunnel|waterfall` now build `LayeredPlateauField(seed, 512)` for combined worlds so
  they teleport to actually accepted plateaus/tunnels/waterfalls.
- **Offline tools (temp `archpreview`, uncommitted):** `VolcanoMapPreview <seed> <cx> <cz> <half> <borderGrid>
  <outName> [px] [surface|interior]`, `VolcanoVoxelRender` (orthographic voxel render args
  `<seed> <cx> <cz> <half> <step> <borderGrid> <yaw> <pitch> <scale> <outName> [w] [h] [centerY]`),
  `VolcanoSlice <seed> <cx> <cz> <borderGrid> <outName> [px] [yMin] [yMax] [halfWidth]`,
  `VolcanoProbe <seed> <cx> <cz> <half> <borderGrid>` (lava/water/interior leaks, hollow %, spire %, extras),
  `VolcanoEntranceProbe <seed> <cx> <cz> <half> [borderGrid]` (mouth/connection/blocked/fluid/step pairs),
  `VolcanoHollowProbe <seed> <cx> <cz> <cellRadius> <borderGrid>` (per-site expected vs actual hollow missing
  columns, lava, water, roof), `VolcanoInspect <x,z>...`, `VolcanoCombinedSites` / `VolcanoWeightStats` (combined
  site acceptance/weight histogram), `VolcanoFeatureStats <cx> <cz> <half> <borderGrid>` / `VolcanoCoverageStats`
  (feature density and biome/weight coverage), `VolcanoRouteProbe` (foreign-low-biome core chunk samples),
  `VolcanoBlockSamples` (sample coordinates for server block assertions), `VolcanoRampWalkProbe` (exact interior
  ramp corridor adjacent-column step check incl. arc ramps), `VolcanoWalkReachProbe <borderGrid>` (step <=0.5
  flood-fill from base floor to every elevated terrace/mound/arc), `VolcanoCoreShapeProbe <seed>` (organic core mask
  area/coverage + route-only chunk stats), `VolcanoArcWalkProbe`, `VolcanoRampAccessProbe`,
  `VolcanoDecorSampleProbe` (surface decor/ramp-slab coordinates for smoke assertions), `VolcanoTreeProbe` and
  `TreeSmokeFind <borderGrid> <cx> <cz> <half>` (actual trunk-cell air incl. bend), `SpireVarietyProbe <borderGrid>`
  (family/kind/width stats), `BorderNoise6Preview` (9-octave biome contour map, smooth-vs-quart mismatch),
  `BiomeDistributionProbe <seed> <half>` (biome share + plateau/volcano acceptance counts),
  `CombinedPlateauProbe <seed>` / `PlateauSmokeInfo <seed>` (accepted plateau nearest/high point/foreign route chunk),
  `PlateauRouteCoverageProbe <seed>` (every actual terrace chunk is routed to layered), `PlateauConflictProbe <seed>`
  (no accepted plateau chunks conflict with higher-priority routes), `PlateauRejectProbe <seed>` (overlap filter stats),
  `VolcanoTunnelWeights`, `FindVolcano`, `VolcanoRegionMap`, `VolcanoCellProbe`, `VolcanoSpotProbe`,
  `VolcanoHollowDetail`, `VolcanoCoreProbe`.
  Remember to set all seven indices in these tools:
  `setBiomeCount(7); setPlainsIndex(3); setRedwoodsIndex(4); setSwampIndex(5); setTundraIndex(6); setVolcanoIndex(1); setLayeredIndex(2)`.
- **Smoke tests:** dedicated server with `level-type=sonariaworld\:extinct_volcano` and with
  `level-type=sonariaworld\:all_biomes` (`level-seed=16`, `max-tick-time=-1` during forceload, datapack
  `pack_format 81` load/check functions with scheduled check after ~30s forceload; `pack_format 129` triggers a
  non-fatal missing min_format/max_format metadata warning in this MC version) reached `Done` with no
  datapack/registry/biome-source/feature-sorter errors. Combined smoke forceloaded the nearest volcano site
  `(-929,-917)` plus nearest accepted plateau `(256,-249)` chunks and foreign-route chunk `(2,-28)`, and asserted real
  generated blocks: lava `(-939,145,-919)`, hollow air `(-1003,96,-925)`, interior water `(-1003,79,-916)`, calcite
  `(-895,145,-902)`, pointed dripstone `(-895,144,-902)`, glowstone `(-933,135,-921)`, mangrove wood
  `(-963,80,-940)`, entrance slabs `tuff_slab` `(-1034,76,-940)` / `polished_blackstone_slab` `(-1034,76,-939)`,
  interior ramp slab `blackstone_slab` `(-950,82,-925)`, decor boulder `basalt` `(-1009,91,-964)`, plateau caps
  `red_sandstone` at `(229,84,-257)` / `smooth_sandstone` at `(228,84,-267)`, and foreign-route plateau
  `red_sandstone` at `(32,119,-439)`. Standalone smoke forceloaded site `(176,176)` and asserted lava `(166,129,173)`, hollow air
  `(107,89,184)`, interior water `(117,77,199)`, calcite `(178,117,181)`, pointed dripstone `(178,113,181)`,
  glowstone `(194,120,209)`, mangrove log `(196,78,170)`, entrance slabs `(254,77,190)` tuff / `(254,77,191)`
  blackstone, interior ramp slab `(136,78,172)` polished blackstone, decor boulder blackstone `(96,84,129)`, spire
  tip `(56,78,89)` deepslate. All assertions `PROBE_OK`, `PROBE_DONE`; worlds/eula removed and
  `run/server.properties` restored after testing.


## 20. Plains biome (`sonariaworld:plains`, preset `sonariaworld:plains`)

Open, easy-to-run lush meadow biome with an internal low-frequency ruggedness family (0 = almost flat meadow,
1 = rolling grassland) in a single biome id; vanilla blocks only, no terracotta. The look follows the reference
Plains screenshots: bright green grass with broad dark-earth/soil patches, sparse round and flat umbrella trees,
sandy ponds/lakes, small rounded rock-spring waterfalls and strange rock formations made of rounded columns,
mushroom tables, blob arches, oval windows and shallow cave pockets, plus rare much larger rock massifs.

- **Files and registration:** `common/worldgen/PlainsField.java` (pure analytic field),
  `neoforge/worldgen/PlainsChunkGenerator.java` (codec `sonariaworld:plains`),
  `neoforge/worldgen/PlainsTreeFeature.java` (codec `sonariaworld:plains_tree`), `WorldgenRegistry` registers both
  `CHUNK_GENERATORS` and `FEATURE_TYPES`; `biome/plains.json` (meadow music, grass `#7ab648`, foliage `#4f9a4f`,
  fog `#a9c9b4`, sky `#86b7e0`, water `#3f9fbf`, temperature 0.75/downfall 0.65; decorated feature stage is copied
  from Tundra with `sonariaworld:plains_tree` in place of `tundra_tree` and without `redwood_bush`, keeping vanilla
  feature relative order cycle-safe); `feature/placed_feature/plains_tree.json` (`count 2` + `rarity_filter`
  chance 2 -> average ~1 tree per chunk, `in_square`, heightmap `OCEAN_FLOOR_WG`, biome); `world_preset/plains.json`;
  lang keys `generator.sonariaworld.plains` / `biome.sonariaworld.plains`; `normal.json` order `all_biomes`, `plains`,
  `extinct_volcano`, `swamp`, `tundra`, `redwoods`, `layered_plateau_desert`, `arch_desert`, then vanilla. Command
  `/sonaria worldgen plains [cellRadius]` (default 12 normal formation cells, 132-block cells) teleports beside the
  nearest accepted normal formation (borderGrid 512 combined, 0 standalone).
- **Terrain and palette:** `rawBaseHeight = 69.4 + amp * (0.58 macro + 0.30 medium + 0.12 detail) + 0.75 medium`,
  `amp = 1.25 + 7.2 * rugged^2` where `ruggedness` is a smooth low-frequency noise remapped 0..1; domain warp 26
  blocks. The open-meadow surface is deliberately green/soil only: grass + moss dominate, with organic podzol and
  coarse-dirt earth patches (seed16 ±700 plain-ground top: ~52% grass, 21% moss, 16% podzol, 10% coarse dirt); NO
  bare stone/gravel/basalt fields or scattered surface rock piles. Stone/deepslate/tuff/andesite/granite strata
  appear only on real rock formations, cliffs and in the ground cross-section. 21 material ids map to vanilla states.
  Random per-column decor (`decorateSurface` boulders + basalt stubs, previously 4.5% of columns) was removed after
  visual review: it read as weird debris/rock gardens and made the meadow noisy to run through. Basalt intent: it
  was meant as a dark volcanic rock accent from the reference images, but per-column 2-4 block stubs looked like
  random posts; now basalt exists only as a rare deep stratum inside rock formations (`rockMaterial`), never on the
  open meadow.
- **Ponds/lakes:** `POND_CELL=112`, chance 0.64, jitter ±22, radius tiers 4.2..8.1 (30%), 7.4..11.8 (42%),
  11.8..14.6 (21%), 14.6..16 (7%), aspect 0.76..1.18, noise-lobed ellipse (`edge` 3/5 harmonics + two noise octaves,
  clamped 0.66..1.38); water level = min rim - 1, depth 2..4; bed sand/clay/gravel/mud, shallow sand shore
  (`pondS < 1.075`) and sand/gravel/grass outer band clamped >= water level so no leaks. Ponds avoid higher-priority
  combined routes and never overlap formations/springs.
- **Rock-spring waterfalls:** `SPRING_CELL=176`, chance 0.26. Redesigned as a small rounded mossy rock knoll with a
  tiny top basin and a short chute, NOT the old wide flat-topped mesa (the old 0.72*moundR forced plateau with
  trees on top read as a strange lake-on-a-cliff). `moundR 6.5..9.5`, `basinR = moundR * (0.22..0.30)`, top basin
  floor 2 deep with water at `topY` (`base + 4..5`, at least `maxFoot + 2` and `poolWaterY + 3`); the knoll uses a
  rounded dome profile `0.65*t + 0.35*smoothstep(t)` from `capEnd=0.54*moundR` to 1.0, and only the small cap
  (`ms <= 0.54*moundR`) is clamped to `>= topY` to seal basin/chute. Groove channel along fall direction to
  `dropStart = 0.86*moundR`; 2-block falling water slot `dropStart..dropStart+2.0`; flanking rock ribs from
  `0.28*moundR` to `dropEnd` at `>= topY` contain the channel. Plunge pool radius 4.0..5.4 at
  `poolDist = moundR + poolR * 0.72`, water level = min rim - 1, depth 2..4, sandy/gravel/clay/mud bed; where the pool
  meets the knoll foot (`inPoolFoot && poolS < 1.0`) pool water takes precedence over mound rock so no rock plugs
  the pool. `PlainsWaterProbe`/`PlainsSpringCross`: pond and basin surface air neighbours 0, low-water leaks 0,
  spring sideLeaks 0; the only open water face is the waterfall front into the pool. Top cap is small enough that
  trees rarely fit (and if one roots on a mossy rim it is a small accent, not a forested mesa).
- **Normal primitive formations:** `FORMATION_CELL=132`, chance 0.42, jitter ±34, `scale = (0.84..1.18) *
  (0.86 + 0.32 * rugged)`. Four types: (0) pillar cluster - 2-5 elliptical rounded columns with noisy domed tops,
  blob plinths, 1-2 mushroom table discs, optional blob-chain arch, oval window (through or side pocket) and 1-2
  shallow side cave cuts; (1) mesa tables - 1-3 trunk columns with tilted mushroom caps, optional double cap and
  side stub, cave cut; (2) twin-pillar arch cluster - two columns joined by a bowed blob-chain arch, optional cap
  table, window, caves and optional third pillar; (3) totem fin - thin tall rounded fin with oval window, cave,
  optional side stub/cap. Primitives are `PRIM_CYL` (rounded domed column), `PRIM_DISC` (tilted rounded slab) and
  `PRIM_BLOB` (ellipsoid, chained for arches). Visibility spans are smooth-unioned by merging per-column y intervals
  with a 2-block gap tolerance; low-frequency domain warp (`1.4..2.3` amplitude) + 3/5-lobe angular radius + noise
  deformation keep everything organic rather than geometric; ellipsoid lobed `Cut`s carve oval windows and shallow
  cave pockets (usually side pockets, not through). Columns are also slightly leaned/rotated: `FormBuilder.cyl`
  returns a `Cyl` handle with random lean (`(0.35..1.10)*min(3.4, height*0.085)` total sideways shift, ~1-3 blocks
  for tall pillars and tiny for short boulders), `appendFormationSpans` solves the tilted elliptical cylinder as a
  quadratic y-interval, and caps/windows/arches/caves are placed at `Cyl.xAt/zAt(y)` so they follow the leaned top;
  blobs get a small random vertical shear (±0.16) and discs are rotated/tilted. Every column is analytic/chunk-safe.
  Overlap checks with ponds and springs are global; combined acceptance additionally rejects overlap with
  higher-priority routes (volcano site/ridge cores, Tundra ridges, plateau footprints) using an 18-block-expanded
  route box, and normal formations reject overlap with any accepted mega massif (`overlapsMegaFormation`).
- **Rare large massifs (`MEGA_CELL=416`, chance 0.34):** `megaFormationAt` / `nearestBigFormation` produce
  `FormationSite.big=true` with types 4/5/6, scale `(0.96..1.18)*(0.92+0.18*rugged)`, reach ~22..40, tops up to
  ~126 (+42..56 above ground), average spacing ~700 blocks inside Plains: (4) **colossal arch group** - two massive
  rounded pillars (spacing 18..25*scale, heights 34..44 and 28..38 blocks before scale) joined by a thick blob-chain
  arch, giant tilted table caps up to radius 13, optional third pillar with lower arch, oval windows and larger
  cave pockets; (5) **giant mesa** - 2-3 thick trunks carrying huge tilted mushroom caps/shelves (heights 27..39
  blocks before scale); (6) **rock tower** - thick 40..54-block tower with stacked oval windows at two heights, a
  satellite column with optional arch, shelves/caps and caves. Each big formation scatters 1-3 small rounded foot
  boulders around its pillars (the only remaining loose rocks, visibly tied to a massif). Mega sites respect
  combined centre biome (low/full plains), route conflicts, pond/spring overlap and the border ring; ponds/springs
  do not depend on mega sites (no recursion). Seed16 nearest big: `(157,-145)`, type 5 giant mesa, reach 30.5,
  topEstimate 107 standalone / 119 combined; another measured type 4 arch `(-688,1022)` reach 39.5 top 116 and
  type 6 tower `(1082,-997)` reach 25.9 top 126. `PlainsBigRouteProbe`: around origin 2 mega / 44 footprint chunks /
  0 higher-route conflicts / 0 normal overlaps; around `(-8192,6144)` 4 mega / 86 chunks / 0 conflicts / 0 overlaps.
- **Generator flow (`PlainsChunkGenerator`):** fill terrain from `planColumn` + `terrainMaterial` (y MIN_Y..top),
  mark every water block for postprocessing; standalone runs `RiverCarver.carveChunk` with `FOREST` banks on its own
  `RiverField` (terrain = `PlainsField.baseHeight`, density 0.55) and protector `PlainsField.protectedColumn`
  (pond/spring/formation circles). Combined mode builds with `borderGrid=512, applyRivers=false`, shared river
  density 0.55 inside plains (0.25 elsewhere), protector active (`RiverCarver.protectColumn` skips columns that
  already hold water/lava above their solid top, so protected pond/spring water is never plugged), then combined
  surface override; there is no decorative scatter pass. `getOrigin` scans ±6 chunks for calm column
  (`!hasRock && pondS < 0 && no water`) on the real field (combined returns (8,8) if none).
- **`PlainsTreeFeature`:** 50% round blob-crown tree (oak or 22% birch trunk, 45% single-block kink at height >=2,
  canopy radius 2.35..3.5, ry 1.85..2.6 plus 1-2 side lobes; leaf mix oak/azalea 18%/flowering azalea 8%), 30% tall
  umbrella tree (7..11 trunk, optional kink, flat tilted ellipsoid canopy radius 3.6..5.15, ry 1.05..1.45 plus
  1-2 lobes, wavy rim notches), 20% small round tree (3..5 straight trunk, radius 1.75..2.55; base trunk stays on
  the validated origin column). Leaves are persistent distance-1 states and only replace air; persistent max reach
  from origin ~12 blocks. Density reduced from 8 trees/chunk + shared `redwood_bush` undergrowth to `count 2` +
  `rarity_filter` chance 2 (average ~1 tree/chunk) with no bushes, so the meadow is open for running.
- **Combined world (7 biomes):** sorted indices `arch_desert=0, extinct_volcano=1, layered_plateau_desert=2,
  plains=3, redwoods=4, swamp=5, tundra=6`; seed-independent shares: arch 18.91%, extinct_volcano 7.83%, layered
  16.98%, plains 13.00%, redwoods 14.78%, swamp 14.02%, tundra 14.47%. `AllModBiomesBiomeSource` sets
  `BiomeBorderField.plainsIndex`; `lowSpecialWeights` writes `out[4]` only when length >= 5 (other callers pass
  `double[4]` and are unaffected); `CombinedTerrainHeight` adds `(PlainsField.rawCombinedHeight - arch) * w[4]`.
  Chunk routing priority: volcano site core > Tundra ridge > plateau footprint > volcano ridge core > Plains feature
  footprint (`PlainsField.combinedFeatureIntersects` covers normal + mega formations, ponds, springs) > low-biome
  route. Plains features accept centre in low OR full jagged Plains biome and reject higher-route overlaps with an
  18-block margin; chunks intersecting any accepted footprint route to Plains with `delegatePath="plains"`, mirrored
  in `getBaseColumn`. `applyBorderSurfaceOverride` includes the Plains formula (skips water columns and deep shifts).
  Seed16 nearest combined features around origin: normal formation `(32,-42)` arch type 2, big formation
  `(157,-145)` giant mesa, pond `(55,49)`, spring `(96,75)` (topY 74 vs 73 standalone, poolY 66 vs 68). Probes:
  `PlainsBigRouteProbe` 0 conflicts; `PlainsRouteProbe` normal formation footprint chunks (342 around origin) and
  449 pond chunks 0 higher-route conflicts; `MegaChunkCheck` chunks `(9,-10)/(9,-9)` route to plains; 19600 chunk
  queries `combinedFeatureIntersects` ~21 ms.
- **Probe results:** standalone seed16 `PlainsProbe`: 29 normal sites in +/-4 cells (types 2/5/9/13); +/-900 step-2
  scan: 3894 rock cols, 846 multi-span window/cave cols, max rock top 107 (+39 above ground), 17932 pond cols,
  24250 water cols, 52 tall waterfall cols; combined around origin 17 normal formations (+/-6 cells), 45 ponds
  (+/-12), 3 springs (+/-5). `PlainsCheckProbe` (1.96M samples, seeds 16 and 12345): protected-column misses 0, surface leaks 0
  standalone and combined. Regression invariants with 7 indices: `CombinedSwampProbe 16 -896 912 320` 0 leaks,
  `PlateauRouteCoverageProbe 16` 3238/3238, `PlateauConflictProbe 16` 0 conflicts, `VolcanoCoreShapeProbe 16`
  missingFullMask=0.
- **Dedicated-server smoke tests (seed16, pack_format 81; runServer with `-x createMinecraftArtifacts` while the
  dev client holds the patched jar):**
  - Standalone `level-type=sonariaworld\:plains`: all `PROBE_OK` - normal formation top podzol `(17,100,-40)`,
    body stone `(17,95,-40)`, top grass `(19,100,-41)`, window air `(19,78,-40)`, pond water `(47,67,48)`, clay
    bed `(50,65,48)`, sand shore `(43,67,47)`, big mesa moss cap `(150,95,-138)`, overhang air `(150,80,-137)`,
    spring top water `(94,73,74)`, pool `(103,68,68)`, fall `(102,70,71)`, safe ground palette grass `(-16,70,-80)`,
    moss `(-16,70,-54)`, podzol `(-11,71,46)`, coarse dirt `(-1,70,53)`, and `place feature
    sonariaworld:plains_tree` produced a log at `(120,71,40)` (oak or birch).
  - Combined `level-type=sonariaworld\:all_biomes`: all `PROBE_OK` - Plains normal formation/window, pond
    water/bed, big mesa `(150,107,-138)` moss / overhang air `(150,92,-137)`, spring top `(94,74,74)` / pool
    `(103,66,68)` / fall `(102,71,71)`, placed tree; regression volcano site `(-929,-917)`:
    lava `(-939,145,-919)`, hollow air `(-1003,96,-925)`, interior water `(-1003,79,-916)`, calcite
    `(-895,145,-902)`, pointed dripstone `(-895,144,-902)`, glowstone `(-933,135,-921)`, mangrove wood
    `(-963,80,-940)`, entrance slabs `tuff_slab` `(-1034,76,-940)` / `polished_blackstone_slab` `(-1034,76,-939)`,
    ramp slab `blackstone_slab` `(-950,82,-925)`, decor basalt `(-1009,91,-964)`; plateau `red_sandstone`
    `(229,84,-257)`, `smooth_sandstone` `(228,84,-267)`, foreign-route chunk `(2,-28)` `red_sandstone`
    `(32,119,-439)`. No feature-order/registry/chunk errors; worlds removed and `run/server.properties` restored.
- **Temp probes / render tool (uncommitted, `archpreview`):** `PlainsVoxelRender` (orthographic voxel render with
  arbitrary yaw/pitch/scale; supports multi-angle and top-down checks), `PlainsProbe`, `PlainsCombinedProbe`,
  `PlainsCheckProbe`, `PlainsRouteProbe`, `PlainsBigRouteProbe`, `PlainsWaterProbe`, `PlainsSpringCross`,
  `PlainsSpringSlice`, `PlainsSmokePoints`, `PlainsSmokeFind2`, `PlainsChunkRoute`, `MegaChunkCheck`, `PlainsLocate`,
  `PlainsNoiseStats`, `PlainsDiag`, `PlainsBorderStats`, `PlainsRejectStats`, `PlainsRegionProbe`,
  `PlateauForeignPoint`, `PlateauSmokePoints7`, `VolcanoNearest`, `Combined7Findings`, `BiomeCheck`.

### 20.1 Richer primitive composition, subtractive bites, climbing shelves and smooth river/lake banks

Latest visual/QA pass (supersedes counts/constants in the section above):

- Normal formations now live on `FORMATION_CELL=176` (chance 0.36, jitter +/-44, `scale = (0.78..1.22)*(0.84+0.34*rug)`),
  so larger richer structures keep open spacing. Every builder composes many more randomly placed primitives:
  pillar cluster = 3-7 leaning columns + 1-4 stubs + 1-3 plinth blobs + base blobs per column (82%) + 1-3 table caps
  (+optional 24% lower caps) + 0-2 mid shelves + 1-2 blob-chain arches + 1-2 windows + 2-4 caves + 1-3 cap rim bites
  + 2-4 side bites + spiral climb shelves + 2-4 foot boulders; mesa tables = 2-5 trunks with random polar offsets,
  per-trunk caps (+48% stacked second cap) + 32% mid shelf + 55% side stub (+45% mini cap) + 64% cave + 34% window,
  optional connecting arch 42%, 1-3 plinths, climb shelves, 2-3 bites, 2-4 foot boulders; arch cluster = 3-6 pillars
  laid along a jittered chain + 1-3 arches between random well-spaced pairs + 1-2 caps + 1-3 plinths + 1-3 stubs +
  1-2 windows + 2-4 caves + 2-3 bites + climb shelves + boulders; totem fin = 1-3 blade fins + 0-2 finlets per fin +
  caps + windows/caves + bites + climb shelves. All relative positions/sizes/heights/angles come from the seeded
  `Random`, not fixed slots.
- Large massifs grew again and are ~3-4x richer in primitives: `scale = (1.03..1.35)*(0.94+0.16*rug)`.
  Colossal arch group: 2-4 huge main pillars along a bowed line (`32..50` blocks high before scale) + 3-6 satellite
  columns + 2-4 plinths + 2-4 thick arches between random pairs + 2-4 giant caps (r up to 16.5) + 2-4 shelves +
  2-4 windows + 4-7 caves + 5-9 side bites + cap rim bites + climb shelves + foot boulders (~50-110 primitives).
  Giant mesa: 3-6 thick trunks (heights `20..42` blocks before scale, spread `11..23*scale`) + 2-4 plinths + 2-5
  satellite columns + per-trunk giant caps (up to r16.5) + 55% second shelf + 38% collar shelf + 1-2 blob-chain
  bridges + 50% windows + 66% caves + 4-8 bites + cap bites + climb shelves + foot boulders (~50-100 primitives).
  Rock tower: main tower (`36..54` blocks before scale) + 62% fused twin tower + 3-6 satellite columns + 1-3 base
  blobs + 1-3 arches + 62% caps (incl. twin/satellites) + 42% shelves + 2-4 stacked windows + 4-7 caves + 4-8 bites
  + climb shelves + foot boulders (~45-95 primitives). Seed16 nearest big `(157,-145)` type5 reach 39.1 top 112
  standalone / 124 combined; type4 `(-688,1022)` reach 58.8 top 137; type6 `(1082,-997)` reach 44.6 top 136.
- Subtractive negative primitives: `FormBuilder.randomBite(Cyl, rng, sizeMul)` adds a lobed ellipsoid cut at a random
  height on a random azimuth/side of a column (notches, overhang undercuts, irregular holes); `capBite(...)` bites a
  random chunk out of a table/disc rim so caps are not clean ellipses. Both feed the existing lobed, noise-warped
  `Cut` subtraction in `appendFormationSpans`. Normal builders add 1-4 bites each; megas 4-9 + rim bites.
- Climbable shelves: `FormBuilder.climbSteps(Cyl c, rng, startAngle, steps)` spirals 3-6 small rounded mossy discs
  around a column at ~1-block vertical intervals (thickness `0.8..1.15*scale`) so structures offer theoretical
  routes up their ledges (players can jump 1 block per step); normal pillars/mesas/arches/fins and megas get
  1-2 such spirals.
- Primitives remain tilted/rotated as described above; caps/windows/arches/caves follow `Cyl.xAt/zAt`.
- **Smooth river/lake banks and no walled pits into slopes (global `RiverField`/`RiverCarver` fix):**
  - `RiverCarver.applyColumn` BANK low-shore branch no longer builds `shoreY + factor*1.5` (which raised a flat
    dirt shelf above natural low terrain and left a vertical cliff at the outer bank edge). It now starts at a
    1-block containment lip (`shoreY+1`) and blends linearly with `factor` down to natural `solidTop`; the high
    shore keeps `shoreY+(solidTop-shoreY)*factor`; `maxNearWaterY` containment lip fades as `(1-factor)` so higher
    channel transitions do not leave a wall.
  - `RiverField` bank widths are now adaptive: `localBank = max(baseBank, min(30, |terrainH - waterY|*1.6 + 2))`
    per column (lakes and rivers), `factor = smoothstep(0, 1, d/bank)`; lake `outerReach` includes the max bank and
    river query pad widens to `maxW*2.4 + 40`. Slopes around water are graded over enough blocks instead of vertical
    cuts; lakes with rim relief `> 26` blocks are skipped (no deep pits into steep hillsides). `LakeBankCheck`
    scans 150k+ bank columns for low-side outer steps and lip containment.
- Updated seed16 probes/smoke (supersedes section above coords/counts): `PlainsProbe` standalone +/-4 cells 19
  normal sites (types 1/7/5/6); +/-900 scan rockCols 2469 / multiSpan 712 / maxRockTop 111 (+44) / pondCols 17932
  / waterCols 24250 / tallWater 52; combined origin normal formations +/-6 cells 7 / ponds +/-12 45 / springs
  +/-5 3; `PlainsRouteProbe` 14/257, 8/132, 26/419 footprint chunks and 449 pond chunks 0 higher-route conflicts;
  19600 queries ~23 ms; `PlainsBigRouteProbe` origin 2 mega / 65 chunks / 0 conflicts / 0 overlaps; `(-8192,6144)`
  2 mega / 75 chunks / 0 conflicts / 0 overlaps. `PlainsCheckProbe` 1.96M samples 0 protected misses / 0 surface
  leaks (runtime ~7.4s for both modes). Dedicated-server smoke standalone + combined all `PROBE_OK`: standalone
  normal top podzol `(-114,88,-88)`, body deepslate `(-114,85,-88)`, top grass `(-111,91,-88)`, window air
  `(-114,74,-87)`, pond water `(47,67,48)`, clay bed `(50,65,48)`, sand shore `(43,67,47)`, big cap moss
  `(137,108,-135)`, cap grass `(137,108,-136)`, overhang air `(141,99,-127)`, spring top `(94,73,74)`, pool
  `(103,68,68)`, fall `(102,70,71)`, safe ground palette same four points, placed tree log `(120,71,40)`; combined
  normal top podzol `(-116,83,-85)`, body andesite `(-116,80,-85)`, top grass `(-116,84,-83)`, window air
  `(-114,85,-87)`, big caps moss `(137,120,-135)` / grass `(137,120,-136)` / overhang air `(141,111,-127)`,
  spring top `(94,74,74)` / pool `(103,66,68)` / fall `(102,71,71)`, plus all volcano/plateau regression
  assertions unchanged and `PROBE_OK`.
- New temp probes: `LakeBankCheck`, `LakeBankProbe`, `LakeDebug`.
### 20.2 Discoverability/density pass (latest)

- Normal formations: `FORMATION_CELL=152`, chance `0.55`, jitter +/-40, up to 4 candidate-centre attempts per cell
  (cheap coarse overlap/route precheck before building, exact checks after) so pond/spring/route rejection no
  longer leaves cells empty. Seed16 standalone +/-4 cells: 37 normal sites (types 7/8/14/8); +/-900 scan rockCols
  7363, multiSpan 2684, maxRockTop 141 (+73 above ground). Combined origin +/-6 cells: 15 normal formations.
- Large massifs: `MEGA_CELL=360`, chance `0.55`, jitter +/-84, up to 14 candidate-centre attempts per cell (centre
  biome / route / pond / spring prechecks before building, exact checks after). Dimensions raised again: colossal
  arch spacing 17..28*scale, pillar radius 4.0..6.6*scale, heights 36..50 and 30..44 before scale, caps up to r19;
  giant mesa 3-6 trunks with spread 13..28*scale, trunk radius 3.2..5.8*scale, heights 27..50 before scale, caps
  up to r19; rock tower radius 5.4..8.4*scale, height 42..60 before scale, twin radius 4.3..6.7*scale, caps up to
  r17.5. Seed16 standalone nearest big: type4 `(98.5,169.3)` reach 50.1 top 125 (nearest type6 `(-135.6,-121.7)`
  reach 37.9 top 134; type5 `(468,491)` reach 60.5 top 129). Combined nearest big: type5 `(137,143)` reach 39.7
  top 118 (type6 `(-135,-121)` reach 37.9 top 136). Near origin 17x17 mega cells: 100 accepted standalone (was 35),
  10 combined; `PlainsBigRouteProbe` origin 5 mega / 184 footprint chunks / 0 conflicts, `(5712,-3792)` 2 mega /
  86 chunks, `(-8192,6144)` 9 mega / 383 chunks, all 0 higher-priority conflicts and 0 normal overlaps.
- Route probes: `PlainsRouteProbe` origin 24 formations / 454 footprint chunks, 13/195, 45/894, 449 pond chunks,
  all 0 higher-route conflicts; 19600 chunks in 21 ms. `PlainsCheckProbe` 1.96M samples 0 protected misses / 0
  surface leaks.
- New command `/sonaria worldgen plainsbig [cellRadius]` (default 10 mega cells = 3600 blocks) teleports to a side
  view of the nearest large massif and reports type/coords/top/reach; `/sonaria worldgen plains` still teleports to
  the nearest normal formation.
- Updated dedicated-server smoke (standalone + combined, seed16, all `PROBE_OK`): standalone normal top grass
  `(101,79,-73)` / window air `(103,76,-74)`, big caps grass `(73,121,167)` / moss `(74,121,165)` / overhang air
  `(79,94,175)`, pond `(47,67,48)` / `(50,65,48)` / `(43,67,47)`, spring `(94,73,74)` / `(103,68,68)` /
  `(102,70,71)`, ground palette same, tree `(120,71,40)`; combined normal top grass `(23,77,218)` / window air
  `(23,73,217)`, big cap grass `(112,107,138)` / overhang air `(117,93,134)`, pond/spring/tree same, volcano and
  plateau regression coords unchanged and all `PROBE_OK`.
### 20.3 Mountains biome and Floating Islands ocean (9-biome combined layout)

Two new independent biomes were added, each with its own preset and shell/biome data files:

- **Mountains** (`sonariaworld:mountains`, `MountainsField`, `MountainsChunkGenerator`, preset/lang/biome JSON):
  - Base alpine meadow foothills: `rawBaseHeight` around `74 + ruggedness` with rolling `fbm` relief; combined terrain
    weight `out[5]` (linear blend from shared Arch height) and per-column `MountainsChunkGenerator`/`getBaseColumn`.
  - Primitive-sculpted massifs on `MASSIF_CELL=300`, `MASSIF_CHANCE=0.74`, jitter +/-52, up to 8 centre attempts;
    smaller crags on `CRAG_CELL=144`, `CRAG_CHANCE=0.52`, jitter +/-36, up to 4 attempts. `MAX_MASSIF_REACH=150`,
    `MAX_CRAG_REACH=56` (observed maxima 137.0 / 36.7); max observed peak `topEstimate=222` (ground ~74), bounded by the
    319 world height. Crags avoid massif footprints.
  - Shared `PrimitiveSculpt` primitive model: leaning elliptical `cyl` (bevel/drop-rounded top + slanted/truncated top
    plane up to +/-3.5 blocks), upward wide-base `cone` (frustum peaks and flank slopes), tilted lobed `disc` shelves and
    lobed `blob` ellipsoids, smooth-union interval merging (2-block tolerance), low-frequency domain warp and lobed
    negative `Cut` ellipsoids. Side metadata marks steep cone flanks / ellipsoid side surfaces / cut floors as rock side
    so grass and snow only cover flat caps, shelves, ring loops and terraces instead of wrapping steep faces in sheets.
  - 4 massif archetypes: `citadel` (5-8 beveled/leaning columns + cone core + side cores + base skirt + 3-5 table
    shoulders + 2-4 arcs + 2-4 outward ring loops + stacked balcony facades + 6-10 balconies + oval windows + caves +
    bites + climb spirals + outer pinnacles), `ridge` (6-9 columns along a curved arced spine + two cones cores + saddle
    blobs + arches + rings + terraces + balconies/windows/caves/bites/ledges), `dome` (stacked lobed ellipsoid massif
    tiers + central peak cone + secondary cones + base skirt + buttress boulders + terraces + rings/arches/balconies/
    windows/caves/bites/ledges), `ringCrown` (4-6 columns + cone core + skirt + 3-4 large protruding ring loops +
    arches/balconies/windows/caves/bites/ledges). 3 crag archetypes (cluster/spire/boulders) provide minor rock outcrops.
  - Ring loops are torus-like blob chains placed on the outward azimuth of their supporting column; balconies are
    horizontally protruding lobed discs (`outDist = columnRadius + lenRad*0.42`) with optional underside bracket blobs.
  - Materials (19 ids -> vanilla only): stone/deepslate/tuff/andesite/granite/cobble/mossy cobble strata with moss bands,
    grass/moss/podzol/coarse dirt alpine ground, `SNOW_BLOCK` caps above `snowLine ~ 122 + noise` with patchy snow
    streaks/mixed rock-moss-snow tops, patchy snow on steep sides; no terracotta, no custom textures.
  - Combined integration: borderGrid=512 sites require centre in Mountains low/full climate and reject sites whose
    footprint touches ocean water (`overlapsOceanWater` samples rings for ocean weight / height below sea). Site
    footprints route all intersecting chunks through a dedicated `mountainsRouteCache` (`mountainRoute` priority after
    volcano ridge, before floating islands/plains); base terrain blends via `CombinedTerrainHeight` so land biome borders
    stay continuous, and border surface override/applyColumnSurface handles `mountains`. Shared rivers are carved with
    `MountainsField.protectedColumn` and density 0.22 in mountain lowlands. Standalone is river-free, spawn chunk is a
    calm non-rock column near origin, getSpawnHeight=88.
  - Decor/features: `mountains_tree` placed feature (`plains_tree`, count 1 + rarity 4) and the existing shared
    flower/tall grass/fern/mushroom/firefly feature subset in cycle-safe relative order; biome colors cool alpine green.

- **Floating Islands** (`sonariaworld:floating_islands`, `FloatingIslandsField`, `FloatingIslandsChunkGenerator`,
  preset/lang/biome JSON): a real ocean biome with floating island clusters, bridges and rare reefs.
  - Ocean base: `rawBaseHeight` sea floor ~`48.5 + 5.2*macro + 2.6*medium + 1.2*detail` clamped 37..59, flooded to
    `WATER_Y=62` (SEA_LEVEL=63); `ColumnPlan` stores sorted spans with kinds (island, reef, bridge, bridge accent, water)
    plus `waterLevel`, `topSolid`; 31 vanilla material ids (stone/deepslate/tuff/andesite/granite/cobble/mossy, dirt/grass/
    moss/podzol, sand/gravel/clay/mud, prismarine, prismarine bricks, sea lantern, 5 coral block colors, spruce/dark oak
    planks and stone bricks for bridge decks). Sea-floor material is sand/gravel/clay/mud with stone/tuff/deepslate below.
  - Ocean weight in `BiomeBorderField`: the floating biome centre radius is `0.42` (9-biome sorted layout gives it
    ~30.6% low-frequency share); group 6 uses a dedicated continuous `gap = d2-d1` normalization (`gap/0.86`,
    `OCEAN_FLAT_MARGIN=0.012`, `OCEAN_BLEND_MARGIN=0.18`) so Voronoi-corner second-neighbour switches never jump the
    height field. `CombinedTerrainHeight` adds `(rawOcean-arch)*w[6]` linearly (no boost). `combinedWaterLevel` returns 62
    when combined height < 62 inside ocean weight; foreign delegate chunks in the coastal blend get
    `FloatingIslandsChunkGenerator.applyCombinedOceanFill` after border override (floods air up to 62, recolors submerged
    soil/rock top 3 layers into sand/gravel/clay/stone ocean floor while preserving prismarine/coral/planks). Water
    coverage ~13.2% of all columns; coastal gradient probe: 71.5% of ocean-blend samples <0.5, 93.7% <1.0 blocks/block
    (remaining steep spots are pre-existing Arch base terrain, not ocean weight jumps).
  - Island clusters on `ISLAND_CELL=176`, `ISLAND_CHANCE=0.80`, jitter +/-14, up to 16 attempts, `MAX_CLUSTER_REACH=76`
    (observed max 68.4). Main island top radius 12..23, top block Y 108..149, body depth 16..54; 58% chance satellite
    radius 7.5..14 at distance 30..44 (clamped <=44); 1-2 tiny drifting rock islets; 78% chance plank bridge between main
    and satellite when gap span 8..42 (arch 0.8..2.3, deck width ~2.4-3.2 blocks, spruce planks with dark oak accents,
    oak fence + lantern lamp posts alternating edges). Island shapes: 1 main + 1-3 lobe top plateau discs, 1-3 low mossy
    top mounds, 2-3 tapered inverted cone bodies (`bottomScale 0.10..0.26`), 1-3 side bulge blobs, 2-4 hanging
    stalactite cones (bottom clamped >=70), 0-2 strata shelf discs, 1-2 rim boulders, 3-5 lobed cave/bite cuts (some
    near edge for open cave mouths; kept clear of pond). Cuts create small internal cave pockets; material top blocks
    are moss/grass/podzol, rock sides dark strata with mossy cobble patches.
  - Ponds & waterfalls: 52% of main islands with topRadius >=14.5 get a shallow irregular pond (radius 2.4-4.8, water
    at `topY-1`, basin 2-4 blocks deep, kept clear of boulders/mounds/cuts) and 1-2 waterfall column(s) inside the pond
    whose spans are replaced by a vertical water shaft `[WATER_Y..pondWaterY]`, giving a visible waterfall pouring from
    the island underside to the sea. 561/1334 accepted clusters in a 41x41 standalone scan have ponds+falls.
  - Reefs on `REEF_CELL=192`, `REEF_CHANCE=0.25`, jitter +/-34, up to 6 attempts, `MAX_REEF_REACH=36` (observed 28.4):
    1-3 cone/blob coral heads anchored to the sea floor; 42% peek above sea (`top = 64..68`, prismarine/coral blocks),
    the rest shallow submerged reefs; small sea-lantern/cave cuts included. 79 accepted reefs in 61x61 combined cells
    (rare but findable via `/sonaria worldgen reef`).
  - Accept-all-over-sea rule: combined clusters require centre in ocean low/full climate plus `clusterOverSea` sampling
    centre + 12 ring points at `min(reach*0.90, topRadius*1.35+2)` for every island and 5 points along every bridge:
    all must have combined height <61 and ocean weight >0. Combined chunks intersecting any cluster/reef footprint route
    to `floating_islands` delegate (priority after mountains, before plains). Foreign chunks near the ocean border flood
    via the shared ocean fill pass. Floating delegate chunks skip RiverCarver; shared river density is 0 in ocean.
  - Decor/features: `FloatingIslandsChunkGenerator.decorateChunk` places sparse hanging roots (8.5%) and embedded
    shroomlights (4% ceiling rock, 2 deep solid check to avoid surface grass spots) under island overhangs/cave ceilings,
    seagrass tufts on suitable sea-floor columns (4.5%), and bridge lamp posts (oak fence + lantern). Biome JSON adds
    `floating_tree` (`plains_tree`, count 4) and `floating_bush` (`redwood_bush`, count 4 + rarity 2) placed features
    plus cycle-ordered shared flowers/tall grass/grass taiga/large fern/mushrooms/firefly bush/berry bush features; ocean
    fish/dolphin spawns, lush meadow music, tropical ocean colors. Spawn origin is the chunk of the nearest cluster
    (standalone/combined when spawn biome is floating_islands); getSpawnHeight=112.
  - Commands: `/sonaria worldgen mountains [cellRadius]` (default 6 massif cells) teleports to a side view of the
    nearest massif; `/sonaria worldgen floating [cellRadius]` (default 8 island cells) teleports near the nearest cluster;
    `/sonaria worldgen reef [cellRadius]` (default 8 reef cells) teleports above the nearest reef. Help string updated.

- **9-biome combined layout & tests**: sorted mod biome list is now `arch_desert=0, extinct_volcano=1,
  floating_islands=2, layered_plateau_desert=3, mountains=4, plains=5, redwoods=6, swamp=7, tundra=8`; every existing
  combined-world biome share/centre changed accordingly (normal.json preset order: `all_biomes`, `floating_islands`,
  `mountains`, `plains`, ...). Combined route priority: volcano site core > tundra ridge > plateau footprint > volcano
  ridge core > mountains footprint > floating-islands footprint > plains footprint > low-biome delegate. Old combined
  smoke coordinates for pre-9-biome layouts are stale; new smoke packs/coords below.
  - Probes: `MountainsProbe`, `IslandsProbe`, `ReachProbe`, `OceanDiag`, `OceanDiag2`, `NewSmokeFind`, `CoastProbe`,
    `MountainDiag`, `LayoutProbe`, `CoastDebug`; renderers `MountainsVoxelRender`, `IslandsVoxelRender` (multi-angle
    orthographic voxel previews; inspected mountain types 0/1/2/3 and island cluster/pond/waterfall/bridge).
  - Standalone dedicated-server smoke (`sonariaworld:mountains`, seed 16, all PROBE_OK):
    `(-164,145,-101)` stone, `(-185,85,-104)` solid body, `(-187,92,-103)` cave air, `(-191,85,-95)` grass ledge,
    `(-172,117,-104)` snow cap, `(-100,76,-42)` ground grass.
  - Standalone `sonariaworld:floating_islands` smoke (seed 16, all PROBE_OK, includes forced tree/bush features):
    grass `(-299,146,88)`, body `(-298,145,91)`, cave air `(-297,137,90)`, pond water `(-259,145,77)`, waterfall water
    `(-258,104,77)`, bridge deck `(-280,150,87)` spruce planks, fence `(-277,150,84)`, lantern `(-277,151,84)`, sea
    water `(-171,62,77)`, reef top `(107,68,97)` prismarine bricks; forced `plains_tree` -> oak log at `(100,181,100)`,
    `redwood_bush` -> flowering azalea leaves at `(104,181,100)`.
  - Combined `sonariaworld:all_biomes` smoke (seed 16, all PROBE_OK): mountains `(-164,150,-101)` cobble,
    `(-185,89,-104)` solid body, cave air `(-187,97,-103)`, grass ledge `(-191,90,-95)`, snow cap `(-173,119,-103)`,
    ground `(-100,83,-42)`; islands moss `(756,123,-771)`, body solid `(758,119,-762)`, cave air `(758,113,-759)`,
    pond water `(785,118,-790)`, waterfall water `(785,90,-791)`, bridge deck `(774,124,-774)`, fence `(775,123,-778)`,
    lantern `(775,124,-778)`, sea `(878,62,-788)`, water below island `(786,62,-788)`, reef top `(275,66,851)`
    horn coral block. No server errors/warnings; feature-order cycle checks clean.

### 20.4 Layout control, mountain-adjacent island density, coastal/reef polish (latest)

Feedback pass after the 9-biome introduction:

- **Biome size and neighbour control (`BiomeBorderField`)**:
  - Size/share is controlled by the climate-space centre radius (`centerRadius(index)`): closer to the climate origin
    claims a bigger Voronoi share. Current radii: `CENTER_RADIUS=0.58`, `VOLCANO_CENTER_RADIUS=0.66` (smaller volcano),
    `FLOATING_CENTER_RADIUS=0.42` (larger ocean).
  - Proximity/adjacency is controlled by `ringSlot(index,count)`: for 9 biomes the custom ring order is
    `arch_desert(0) - extinct_volcano(1) - layered_plateau_desert(2) - plains(3) - redwoods(4) - swamp(5) -
    tundra(6) - mountains(7) - floating_islands(8)`. This makes Floating Islands share its main border with Mountains
    (and Arch Desert), and moves Plains away from Mountains (Plains now neighbours Layered Plateau and Redwoods).
    Measured low-biome grid shares (80x80 climate grid): arch 8.6%, volcano 5.3%, floating 24.4%, layered 12.2%,
    mountains 7.0%, plains 11.8%, redwoods 10.9%, swamp 8.9%, tundra 10.8%.
  - All non-ocean terrain blend groups now use a continuous `gap = d2 - d1` normalized by the fixed layout constant
    `4*CENTER_RADIUS*sin(pi/count)` instead of dividing by the local `2*len` (which jumped whenever the second-nearest
    biome changed at a Voronoi corner). This removes cliff/terrace-band height discontinuities near triple borders (the
    weird stepped Plains-near-mountain terrain). `public static double lowGap(x,z)` exposes the continuous gap for
    probes/tools.
- **Mountains foothills polish**:
  - `rawBaseHeight` ruggedness amplitude reduced to `3.5 + 8.0*r + 2.0*r^2` around `73.5 + 1.0*r` (gentler rolling
    alpine meadow, fewer step stripes around massifs). Max observed massif reach 137.0 (<150), crag 36.7 (<56), peak
    `topEstimate=219`.
  - `mountains.json` now matches the lush Plains surface detail: stage 2 includes `minecraft:forest_rock`, stage 9 uses
    the same shared flower/tall-grass/fern/mushroom/pumpkin/sugar-cane/firefly/berry feature order with
    `sonariaworld:mountains_tree`; `mountains_tree.json` is count 2 + rarity_filter 2 (avg ~1 tree attempt/chunk like
    plains, failing on bare rock/snow), so mountain coasts/foothills are not sparse or barren.
- **Ocean terrain weight and coastal generation**:
  - Ocean group weight now uses a **real-block coast distance** derived from the smooth low-frequency climate gap and
    its gradient: `distBlocks = (dist2 - dist1) / |grad(dist2 - dist1)|`, then smoothstep over
    `OCEAN_COAST_WIDTH=110.0` blocks with a mild boost `1-(1-s)^2`. This gives one uniform gentle coast profile
    everywhere (no climate-gradient pinched cliffs and no Voronoi-corner jumps); sea floor stays 37..59 and water fills
    to `WATER_Y=62`, ~11.1% of all columns (~45% of the 24.4% floating-islands low-biome region).
  - Dry columns inside the ocean region are no longer barren sand/gravel or foreign-striped rock:
    `FloatingIslandsField.coastalGroundMaterial` paints ocean floor sand/gravel/clay/sandstone below sea level, a
    sand/gravel/sandstone beach at/just above sea level (`groundTop <= WATER_Y+3`), and a lush grass/moss/podzol/
    coarse-dirt meadow with soil/stone sublayers above that. Actual biome features (floating_tree/floating_bush/
    flowers/tall grass/ferns/etc.) decorate these coastal meadows naturally.
  - Combined routing now routes **every chunk overlapping the smooth ocean region** (`chunkUsesOcean`, 5x5 samples of
    `oceanWeight > 0.002`) to the floating delegate (`oceanRegionRouteCache`; priority volcano core > tundra ridge >
    plateau footprint > volcano ridge > mountains footprint > floating ocean region/island footprints > plains > low
    biome), in both `buildTerrain` and `getBaseColumn`. `applyBorderSurfaceOverride` is skipped for floating-islands
    chunks so foreign jagged-biome palettes never repaint coastal slopes (old orange/white/grey crater stripes).
    `applyCombinedOceanFill` remains as fallback for any foreign chunk with a small ocean-weight edge.
  - Generator decor: seagrass density raised to 8.5% of suitable sea-floor columns; hanging roots/shroomlights and bridge
    lamp posts unchanged. Ocean border test blocks now verify grass coast, beach sand and sea water.
- **Island density near Mountains** (`FloatingIslandsField.nearMountains`):
  - Cells within ring samples 180/350/540 blocks of a Mountains low-biome cell get `chance = 1.0` (vs 0.68 elsewhere),
    26 attempts (16 normal + 10 fallback attempts using smaller 8.5..13.5-radius islets so narrow coastal water still
    receives islands, vs 14 attempts elsewhere), satellite chance 0.88 (vs 0.55) and 2-3 tiny islets (vs 1-2).
  - 61x61 combined cell scan: near-mountain ocean cells 690 (sea 366) -> 175 clusters (47.8% of sea cells), avg 4.16
    islands and 0.56 bridges per cluster; far cells 371 (sea 172) -> 59 clusters (34.3%), avg 3.44 islands / 0.44
    bridges. Combined with the Mountains-Floating border adjacency, islands visibly cluster along mountain coasts.
  - Standalone 41x41 scan: 1155 clusters, 513 bridges, 483 ponds+waterfalls, max cluster reach 68.4 (<76), max island
    reach 42.3.
- **Compact reefs and familiar palette**:
  - Reefs are now much more numerous but compact: `REEF_CELL=144`, `REEF_CHANCE=0.36`, 8 attempts jitter +/-28,
    `MAX_REEF_REACH=22` (observed 14.2). 61x61 combined cells contain 230 reefs (144 peeking above water), up from 79.
  - Geometry no longer pulls a huge cone mound from the sea floor: 1-3 narrow near-vertical coral/rock spires
    (radius 1.5..3.2, `bottomScale 0.86..1.20`, from sea floor to top 58..61 submerged or 63..66 peeking) + a small
    rounded coral head cap, optional short side knob and optional tiny disc ledge; only 0-1 small undercut cuts.
  - Palette: two new material ids `SANDSTONE=31`, `DARK_PRISMARINE=32` (`MATERIAL_COUNT=33`, mapped in generator and
    temp renderer). `reefMaterial` uses 3D-ish patch noise (x,y,z) so no vertical single-colour stripes: mostly
    stone/sandstone/gravel/tuff with prismarine/dark prismarine patches and sparse sea lanterns (2.2%), coral blocks
    only on the top 1-3 layers in patches; exposed islet caps are mostly sand/sandstone/stone with sparse coral crust.
- **Updated dedicated-server smoke (seed 16, all PROBE_OK, no errors/warnings)**:
  - Standalone `sonariaworld:mountains`: top `(-164,145,-101)` stone, body `(-185,84,-104)` stone, cave air
    `(-187,92,-103)`, grass ledge `(-191,85,-95)`, snow cap `(-172,117,-104)`, ground `(-100,74,-42)` grass.
  - Standalone `sonariaworld:floating_islands`: unchanged island/pond/waterfall/bridge checks, reef top now
    `(82,65,70)` stone; forced tree at `(100,181,100)` oak log, bush at `(104,181,100)` flowering azalea leaves.
  - Combined `sonariaworld:all_biomes`: Mountains coordinates `(-130,174,718)` snow top, `(-158,82,714)` mossy cobble
    body, `(-159,92,721)` cave air, `(-162,90,714)` grass ledge, `(-158,90,724)` snow ledge, `(-63,74,771)` ground
    grass; island cluster cell(2,-6) center `(453,-977)`: grass `(428,113,-1010)`, body solid `(437,100,-974)`, cave
    `(436,104,-974)` air, pond `(454,112,-980)` water, waterfall `(454,87,-981)` water, bridge `(466,119,-961)`
    spruce planks, fence `(462,118,-963)` oak fence, lantern `(462,119,-963)`, sea `(537,62,-977)` water, water below
    island `(453,62,-977)`, coastal grass `(390,72,-1075)`, beach sand `(390,63,-1015)`, coastal water
    `(390,62,-1040)`; reef at `(198,-640)`: coral top `(193,66,-641)` horn coral block, `(193,51,-642)` dark prismarine,
    `(193,56,-642)` sandstone.
  - New temp probes/renderers: `OceanGapProbe`, `OceanCandidateProbe`, `OceanLineProbe`, `MountainIslandProbe`,
    `CoastSmokeFind`, updated `IslandsVoxelRender` colors; smoke packs `mountains_standalone`, `islands_standalone`,
    `combined_nine` updated in archpreview.

### 20.5 Fixed-slot layout, multiple narrow seas, continuous coast margin, mountains restored (latest)

Follow-up pass after coastal-cliff, missing-mountains, sea-size and disappearing-biome feedback:

- **Future-proof fixed-slot biome layout** (`BiomeBorderField` rewritten around a cached `Layout`):
  - 16 fixed angular slots (`CENTER_ROTATION + slot*2π/16`). Existing biomes occupy permanent slots and radii; adding
    future biomes only uses the reserved empty slots `{3, 7, 10, 13, 15}` without moving or rescaling existing centres,
    so a new biome can no longer rotate/shift another biome out of previously explored areas. `AllModBiomesBiomeSource`
    now also passes `archIndex` (`setArchIndex`).
  - Slots/radii (tuned so every biome keeps ~10-11% share): arch 0/.600, volcano 1/.549, layered 2/.543, plains 4/.563,
    redwoods 5/.584, swamp 8/.670, tundra 11/.699, mountains 12/.703, sea A 6/.645, sea B 9/.700, sea C 14/.739.
    Measured low-biome shares: arch 10.5%, volcano 10.4%, floating 15.9%, layered 10.5%, mountains 10.7%, plains
    10.2%, redwoods 10.5%, swamp 10.6%, tundra 10.8%. Ring order:
    arch - volcano - layered - plains - redwoods - seaA - swamp - seaB - tundra - mountains - seaC - arch.
  - Floating Islands is now three separate sea centres (`SLOT_SEA_A/B/C`, each ~5.3% low-biome share) instead of one
    giant ocean: seas appear more often but each is roughly half the previous radius (narrower water patches, ~2.3%
    water area each, 7.0% water columns globally). `seaC` borders Mountains (mountain-adjacent island boost stays).
  - `lowSpecialWeights` other groups: continuous squared gap `d2-d1` normalized by fixed `STANDARD_GAP_NORM=0.58`
    (no local `2*len`; no Voronoi-corner height jumps). All borderDistance methods iterate Layout centres and skip
    same-owner centres (ocean union behaves as one biome for feature border clearance).
- **Ocean coast smoothing without gradient spikes**:
  - The previous real-block distance divided by the local climate gradient produced huge spikes wherever the climate
    gradient vector cancelled (`m/|∇m|` jumped from ~11 to ~113 blocks over 3 blocks), creating isolated water pits and
    vertical cliff walls. Ocean weight now uses the **minimum signed climate-space bisector margin** over every other
    centre (`min_j (d_j²-d_1²)/(2*len_j)`), which is continuous everywhere with no gradient division, smoothstepped
    over fixed `OCEAN_CLIMATE_MARGIN=0.12` with boost `1-(1-s)^2`.
  - CoastStepProbe: 70.5% of coastal 1-block steps <0.5 blocks, 89.9% <1.0, 99.0% <2.0, max 4.42 (remaining steep
    samples are pre-existing Arch base relief / land-group border, not ocean-weight spikes). Water coverage 7.0% of
    all columns. Dry ocean-region coast keeps the lush meadow/beach palette, all ocean-region chunks route to the
    floating delegate, and border surface override is skipped for them (from 20.4).
- **Mountains spawn in Mountains biome again**:
  - `overlapsOceanWater` now rejects a site only if sampled points are actual sea water columns
    (`FloatingIslandsField.combinedWaterLevel != MIN_VALUE`), not any ocean coastal-blend weight/height <63.5; dry
    coastal slopes in the ocean region are valid land. Shared ocean fill handles any footprint edge water, and
    mountain footprint routing keeps priority over ocean-region routing.
  - Massif chance 0.84 (was 0.74), attempts 10; crag chance 0.60. Combined 21x21 cell probe: 32 massifs (was 9),
    101 crags; nearest massif `cell(-1,2)` center `(-119.9, 731.1)` reach 46.8 top 151; standalone max reach 137,
    max top 219.
- **Island count not increased**:
  - With three narrower seas the combined 61x61 cell scan has near-mountain 415 ocean cells / 212 sea cells -> 108
    clusters (50.9% of sea), avg 4.19 islands / 0.54 bridges; far 162 cells / 79 sea -> 28 clusters (35.4%), avg 3.14 /
    0.46. Total combined clusters 136 vs 234 before (fewer islands overall), while near-mountain density stays highest.
  - Standalone ocean preset unchanged: 1155 clusters / 513 bridges / 483 ponds+falls in 41x41 cells, max cluster
    reach 68.4, island 42.3.
- **Reefs**: `REEF_CELL=112`, `REEF_CHANCE=0.42` (still 8 attempts, jitter +/-28, compact spires); 61x61 combined scan
  has 178 reefs, 122 peeking, max reach 14.6 (density per water area higher; total scales with smaller sea area).
- **Probes/tools added**: `LayoutTune` (reflection-based share optimiser), `OceanMarginProbe`, `CoastStepProbe`,
  `CoastSmokeFind` (updated range), `CoastDebug`, updated `NewSmokeFind` material names.
- **Dedicated-server smoke (seed 16, all PROBE_OK, no errors/warnings)**:
  - standalone `mountains`: unchanged coordinates (top `(-164,145,-101)` stone, body `(-185,84,-104)` stone, cave
    `(-187,92,-103)` air, grass `(-191,85,-95)`, snow `(-172,117,-104)`, ground `(-100,74,-42)` grass).
  - standalone `floating_islands`: island/pond/fall/bridge checks unchanged; reef solid check at `(66,65,54)` (stone
    may become ore from vanilla ore features); forced tree/bush checks unchanged.
  - combined `all_biomes`: Mountains `(-116,149,720)` mossy cobble, body solid `(-147,86,718)`, cave `(-152,84,728)`
    air, grass `(-157,91,724)`, snow `(-159,89,725)`, ground `(-60,68,791)` grass; island cluster cell(-4,1) center
    `(-613,263)`: moss `(-633,106,259)`, body solid `(-630,101,257)`, cave `(-631,101,258)` air, pond
    `(-613,109,261)` water, waterfall `(-614,86,260)` water, bridge `(-594,110,262)` spruce planks, fence
    `(-598,111,264)`, lantern `(-598,112,264)`; coast grass `(-690,69,200)`, beach sand `(-690,62,215)`, coast water
    `(-690,62,218)`; reef `(62,59)`: top `(61,67,58)` stone, dark prismarine `(60,56,60)`, sandstone `(61,58,57)`.

### 20.6 Floating-islands / land border fix, coastal palette takeover, ocean-region river continuity (latest)

Follow-up pass after feedback about a sharp `floating_islands` / `arch_desert` border:

- **Root cause**: each sea Voronoi cell (one per sea centre, actually fragmented into many pockets by the low-frequency noise) owned a large *dry* outer band, labelled `floating_islands` far inland, even where the global height was well above sea level. Ocean-region chunks routed to the floating delegate skipped `applyBorderSurfaceOverride`, so the delegate's lush coastal-meadow palette and floating-biome features filled whole chunk-aligned patches inside Arch Desert (a green patch with trees/water abruptly cut against orange/red sand). Additionally, shared `RiverField` lakes/rivers were never carved in floating-routed chunks, so land rivers/lakes entering the dry outer ocean region stopped at chunk boundaries.
- **Ocean biome shrunk to water + narrow coast**:
  - `BiomeBorderField.OCEAN_BIOME_MIN_WEIGHT = 0.35`. When the nearest centre is an ocean sea centre but the low-frequency ocean weight is below 0.35, `biomeIndexAt` (full climate, used for block-resolution surfaces and feature biomes) and `lowBiomeIndexAt` (low climate, used for chunk routing) fall back to the nearest non-ocean centre (`nearestNonOceanOwner`). The outer dry band of every sea cell now belongs to the adjacent land biome; the remaining floating biome covers actual sea water plus a narrow dry beach/coast strip.
  - Seed 16 measured low-biome shares after the change (sample grid): arch 11.5%, volcano 10.4%, floating 9.3% (was 15.9%), layered 10.5%, mountains 11.5%, plains 10.3%, redwoods 11.6%, swamp 13.0%, tundra 12.0%; water coverage unchanged (~7.0% CoastProbe / 7.8% coarse grid). Dry floating-biome land is now ~1.5% of all columns (down from ~8%).
  - `lowNearestNonOceanIndex(x,z)` helper returns the nearest low-frequency biome owner that is not the Floating Islands ocean (adjacent land biome for coast columns).
- **Dry floating coast takes the exact neighbour land palette**:
  - `CombinedSonariaChunkGenerator.applyBorderSurfaceOverride` no longer skips floating chunks. Columns whose local smooth biome is `floating_islands` and that are dry coastal main-land (`FloatingIslandsField` plan has `waterLevel == MIN` and `groundTop >= WATER_Y`) are repainted with the exact `terrainMaterial` formula of the nearest non-ocean land biome (`applyColumnSurface(neighborPath)`), including shifts. Sea floor, islands, reefs, bridges and ponds keep the floating-islands/ocean palette. Non-floating columns in ocean-routed chunks are repainted to their own local land biome as before. A cheap sea-level block check (`air`/`water` at `WATER_Y`) skips ocean/island columns before the expensive top scan.
  - `FloatingIslandsField` also gained neighbour-aware fallback coast strata: `COAST_DESERT` (pale/red sand + layered sandstone bands), `COAST_VOLCANIC` (dark stone/tuff/gravel), default lush meadow; new material ids `RED_SAND=33`, `RED_SANDSTONE=34`, `SMOOTH_SANDSTONE=35`, `SMOOTH_RED_SANDSTONE=36`, `CUT_SANDSTONE=37`, `CUT_RED_SANDSTONE=38` (`MATERIAL_COUNT=39`), states added in `FloatingIslandsChunkGenerator`. This matches deeper exposed layers while the top 6 layers use the neighbour's exact palette.
- **Other biome borders checked**: probe `CoastRepaintProbe` sampled 2,579 dry floating-coast columns across seed-16 +/-2400: all 2,579 (100%) repaint successfully through neighbour formulas (arch 380, mountains 392, redwoods 568, swamp 901, tundra 338); zero shift-skips/non-surface rejects, zero no-neighbour columns after switching to `lowNearestNonOceanIndex`. Non-ocean routes already shared the global `CombinedTerrainHeight` and border surface override for every route; the floating skip was the only bypass. `CombinedBorderMap` top-down material renders confirm no isolated floating-biome palette patch remains around the reported coordinates and that the swamp/tundra/redwoods side (around `(-1130,-330)`) transitions via natural palette families.
- **Shared lakes/rivers continue through dry ocean-region coast**:
  - `CombinedSonariaChunkGenerator.buildTerrain` now always builds the shared `RiverField` and, for floating-routed chunks, calls `RiverCarver.carveChunk(...)` with a `ColumnProtector` that protects columns where `FloatingIslandsField.combinedWaterLevel(seed,x,z) != Integer.MIN_VALUE` (actual sea water, island columns, reefs, ponds/waterfalls). Bank style comes from `coastBankStyle(centerX, centerZ, biomePath)`: arch/layered/volcano -> DESERT, swamp -> SWAMP, tundra/mountains -> TUNDRA, redwoods/plains -> FOREST (using the chunk's land low-biome or nearest non-ocean owner when the centre is still `floating_islands`). This stops lakes/rivers crossing the dry outer ocean region from being sliced off at chunk walls while leaving sea and islands untouched.
  - `RiverOceanProbe` seed-16 +/-1200 found 76 dry channel + 188 dry bank sampled columns in ocean-region chunks; `RiverOceanProbe2` located floating-routed channel columns without any higher-priority footprint (e.g. `(-1472,69,-1616)` waterY 69, bed 62, H 69.2); dedicated-server smoke confirms water at `(-1472,69,-1616)`.
- **Note on Mountains site acceptance**: because `MountainsField.computeSite` requires the centre in the Mountains low/full biome, shrinking the ocean owner lets earlier attempts in formerly dry ocean-owned land be accepted as Mountains; the combined nearest massif on seed 16 shifted from `cell(-1,2)` center `(-119.9,731.1)` to center `(-122.7,711.4)` reach 54.0 top 181 (21x21 probe: 31 massif cells, 100 crags). All coordinates in the combined smoke pack were regenerated.
- **New probes/tools** (temp `archpreview`): `CoastRepaintProbe`, `CoastSamples`, `CombinedBorderMap` (top-down final surface palette map), `BorderDiag`/`BorderPlanDiag`/`PointDiag`/`MatSample` (biome/height/plan diagnostics), `OceanBiomeTune` (threshold tuning stats), `RiverOceanProbe`/`RiverOceanProbe2`, `RouteDiag`, `RiverDiag2`.
- **Dedicated-server smoke (seed 16, all PROBE_OK, no errors/warnings)**:
  - standalone `mountains` and standalone `floating_islands` unchanged (re-run and passing).
  - combined `all_biomes`: Mountains `(-130,174,718)` snow, body solid `(-158,82,714)`, cave `(-159,92,721)` air, grass `(-162,90,714)`, snow `(-158,90,724)`, ground `(-63,75,771)` grass; islands `(-613,263)` cluster and reef checks unchanged; coast grass `(-690,69,200)`, swamp-repainted coast moss `(-690,62,215)`, coast water `(-690,62,218)`; border checks: screenshot desert patch `(483,79,-898)` sand and `(500,71,-900)` sand, swamp repaint `(-2380,66,-628)` rooted dirt, arch repaint `(-2464,65,1088)` sandstone, floating-route river water `(-1472,69,-1616)` water; reef top/dark prismarine/sandstone unchanged.

### 20.7 Smooth desert-water borders: no strata/elevation band pattern along shores (latest)

Follow-up after screenshots of a desert crater basin / coast with striped pale-red borders around water:

- **Cause**: `ArchDesertField.planColumn` enabled `exposedRock` on any steep slope (`slope + rockBias > 0.66`).
  Combined ocean coasts and sea-flooded crater/basin walls are steep because `CombinedTerrainHeight` ramps down to the
  sea floor, so the entire shoreline ring was coated with `strataMaterial` horizontal bands (alternating red/pale
  sandstones and sand lenses) - reading as a repeating striped pattern along every water edge. In addition
  `paleSandMaterial` added an elevation bias `+0.38*clamp((baseHeight-72)/10)` to the pale/red sand threshold, so low
  shore elevations systematically became red sand and higher terrain pale sand, adding concentric red/pale rings
  around every water body.
- **Fix (`ArchDesertField`, combined mode only via `borderGrid > 0`)**:
  - `coastalSmooth = borderGrid > 0 && FloatingIslandsField.combinedOceanWeight(seed, x, z) > 0.0`.
  - `exposedRock` is disabled for coastal columns (`active == null && !coastalSmooth && slope + rockBias > ...`),
    and `sandCapDepth` is raised to at least 6 on the coast. Coastal slopes now render as smooth sand terraces instead
    of banded sandstone strata; explicit rock formations still use `formationMaterial` strata as before.
  - `paleSandMaterial(x, z, baseHeight, coastalSmooth)` drops the elevation bias on coastal columns and selects
    pale/red sand from 2D noise only (`0.62*n(0.0072) + 0.22*n(0.021) > 0.14`), removing water-contour-following
    red/pale rings. Inland combined terrain and standalone Arch/Layered worlds (`borderGrid == 0`) keep the original
    elevation bias and steep-slope strata exposure.
  - `LayeredPlateauField` open lowlands delegate to the same `ArchDesertField.planColumn` (combined borderGrid), so
    Layered Plateau coastal lowlands inherit the smooth shore treatment too.
- **Verification**: `CoastalStrataProbe` (seed 16, +/-2500 step 12): 13,919 dry coastal columns (`oceanWeight > 0`)
  have 13,919/13,919 (100%) SAND/RED_SAND top material and 0 strata-top columns; inland strata-top columns remain
  3,640, confirming strata still appear away from the coast. `CombinedBorderMap` around the seed-16 Arch coast shows
  a clean smooth sand shoreline instead of banded strata; the coastal sample `(-2464,65,1088)` changed from
  sandstone (exposed strata) to red sand. Combined dedicated-server smoke (seed 16) updated check
  `border_arch_red_sand` at `(-2464,65,1088)` passes along with all previous PROBE_OK checks, no mod errors.
- Temp probes: `CoastalStrataProbe`, `CoastCheck2`, updated `CombinedBorderMap`, `CoastSamples`.

### 20.8 Anchored circular world (`sonariaworld:anchors`, listed right after `all_biomes`) (latest)

New separate world preset/type implementing the hand-drawn reference map as a circular continent (default radius
1000 = 2000-block diameter, configurable through the Create World "Customize" screen) surrounded by infinite ocean:

- **Preset / codecs**: `world_preset/anchors.json` ("Anchor World", generator `sonariaworld:anchors` =
  `AnchorSonariaChunkGenerator` sharing `CombinedSonariaChunkGenerator` machinery, biome source
  `sonariaworld:anchor_biomes` = `AnchorBiomeSource`). Inserted in `normal.json` right after `sonariaworld:all_biomes`;
  lang keys `generator.sonariaworld.anchors` and `biome.sonariaworld.sea` added. `AnchorSonariaChunkGenerator.CODEC`
  has optional `radius` field (clamped 600..5000, default 1000), encoded into saved worldgen settings.
- **Create World Customize UI**: `WorldCreationUiStateMixin` injects `getPresetEditor` to return
  `AnchorPresetEditor.INSTANCE` for `sonariaworld:anchors` (enables the vanilla Customize button);
  `AnchorCustomizeScreen` shows a radius slider (100-block steps, min 600 / default 1000 / max 5000) with live
  `Radius: %s blocks (diameter %s)` label, Done applies `updateDimensions(... replaceOverworldGenerator ...
  anchor.withRadius(newRadius))`, Cancel returns unchanged. Lang keys `sonariaworld.anchor_customize.title/value/hint`.
  All anchor coordinates, lakes, river waypoints, site jitter, noise warp/coast wavelengths, coast blend widths and
  river widths scale proportionally with `radius / 1000` (`AnchorLayout.scale()`), while terrain structures remain at
  natural block scale. `AnchorLayout.forcedForCell` pre-assigns unique feature-grid cells per forced anchor, moving
  colliding anchors to the nearest free neighbour cell at small radii (keeping real anchor centers).
- **`AnchorLayout` (pure Java)**:
  - Fixed target anchor map matching the latest full reference map: large Plains across the top with two guaranteed
    **Plains rock complexes** at the two "тут горы (plains)" notes (not a Mountains biome!); ONE small Mountains biome
    with a forced mountain ("Mountain с горой") just east/south-east of Floating Islands; upper-left `sea` inlet
    ("чисто море", 3 sites, reefs only, no floating islands); Swamp left (2 sites); Volcano far-left; Redwoods large
    lower-left/center (4 sites + lower-right placeholder site for the not-yet-made biome); Tundra bottom (3 sites,
    forced long ridges); small top-right Layered Plateau ("Desert Plato", 1 site/complex, deliberately shrunk vs the
    first layout); Floating Islands center-right (1 site); large Arch Desert center-right/lower-right including the
    "Ozero" lake and Dunes area (4 sites). All sites jitter only +/-10 blocks per world seed.
  - Every biome border is heavily ragged: 4 broad + 5 fine noise layers (wavelengths ~320/140/63/28/18/9/4.2/1.9/0.9
    blocks at default scale) warp the query position before nearest-site lookup; low-frequency chunk routing uses the
    4 broad layers, full block-resolution surfaces/biomes use all 9, similar to `all_biomes`' low/full split.
    Different seeds therefore produce noticeably different borders/coastlines while keeping the reference-like layout.
  - Outer coastline is a 9-layer noise radius (`OUTER_COAST_BASE=968`, clamp 900..1020, `OUTER_COAST_WIDTH=45` at
    default scale), so the circular world edge is never a clean circle; outside it is `sea` forever. Biome area
    shares in the square map (seed16 / seed12345): arch 9.4/8.7%, volcano 2.3/2.3%, floating 1.8/1.7%, layered
    1.25/1.28%, mountains 1.29/1.40%, plains 8.4/9.0%, redwoods 15.7/16.1%, sea 46.5/46.7% (outer ocean + inner
    inlet), swamp 4.25/4.18%, tundra 9.2/8.7%.
- **`BiomeBorderField` anchor mode** (climate layout unchanged when no anchor layout is active): `setSeaIndex`,
  `setAnchorLayout`, `updateAnchorSeed(seed[, radius])`; `biomeIndexAt`/`lowBiomeIndexAt`/`lowSpecialWeights`/`lowGap`/
  `lowRedwoodsWeight`/`lowNearestNonOceanIndex`/border distances and clearance/box checks branch to `AnchorLayout`.
  `sea` and `floating_islands` both belong to ocean group 6; outer radial ocean weight and inner sea Voronoi margin
  weights use boosted smoothsteps; land weights blend over 68 blocks (scaled) and fade by `(1 - outerOceanWeight)`,
  so the same global `CombinedTerrainHeight` smoothly blends every land biome to sea floor.
- **Special `sea` biome** (`biome/sea.json`): copy of Floating Islands ocean attributes/spawns but only ores +
  glow_lichen features (no trees/flowers/land vegetation). Used for the upper-left inner sea inlet and the infinite
  outer ocean. `FloatingIslandsField` allows reefs in `sea` (`centerInOceanBiome(..., allowSpecialSea=true)`) but
  floating island clusters require the actual `floating_islands` biome, so all other water is plain sea with reefs and
  zero floating islands. `AllModBiomesBiomeSource` filters out `sea`, keeping `all_biomes` exactly 9 biomes/16-slot
  layout.
- **Guaranteed anchored structures** (hooks bypass chance when the anchor cell matches; natural structures still
  generate elsewhere in their biomes):
  - `PlainsField`: two forced **Plains mega formations** (`forcedPlains`, FLAG `plainsStructureSites()`) at the two
    "тут горы (plains)" reference spots: seed16 centers `(159,118,-700)` colossal arch top and `(-127,126,-473)` rock
    tower; forced attempts bypass chance/pond/higher-route rejection so the two plains rock "mountains" always exist.
  - `MountainsField`: ONE forced massif at the single Mountains anchor near Floating (`forcedMountains`), type/scale
    still seeded; forced massif bypasses overlap/route rejection.
  - `VolcanoField`: anchor world generates exactly its forced landmark volcano cone (`forcedVolcano`) at the Volcano
    anchor (random cone cells suppressed).
  - `LayeredPlateauField`: forced plateau complex at the single Layered anchor cell (`forcedLayered`) - small
    "Desert Plato" complex top-right (seed16 center `(684,-590)`, radius ~74).
  - `TundraField`: forced ridge at every Tundra anchor cell (`forcedTundra`) - 3 snowy ridges.
  - `FloatingIslandsField`: forced floating island cluster at the Floating anchor cell (`forcedFloating`); at small
    radii or tight coastal water pockets it retries up to 40 attempts with smaller solo-ish islets (fallback small
    main radius 8.5..13.5, tiny tier 4.5..7.5 with +/-18/28-block center jitter), still requiring `centerInOceanBiome`
    floating biome, sea columns and cluster-over-sea checks. Seed16 default produces 5 islands + bridge around
    `(325,-391)`.
  - `AnchorFeatureCarver` (runs after delegates/RiverCarver, before border surface override): guaranteed 2 lakes
    both in Arch Desert (oasis around `(470,70)` r~32x27 and the reference "Ozero" east lake around `(760,-270)`
    r~34x29, seeded +/-12 jitter; seed16 actual `(480,73)` waterY 71 and `(750,-261)` waterY 68, both biome arch) and
    a central guaranteed river (11 spline waypoints from inner sea inlet through center `(45,-40)` to outer ocean,
    seeded waypoint jitter, `AnchorWaterPlan` cached by `(seed, radius)` with slope-capped water levels and scaled
    widths). Carves smooth water/bed/bank profiles with local palm/desert/lush/swamp/tundra/mountain/volcano palettes,
    protects sea columns (`combinedWaterLevel != MIN`), and skips tall landmark rock (top > natural + 5) so
    mountains/plateaus/formations are not cut.
  - `CombinedSonariaChunkGenerator` binds anchor seed + radius (`anchorRadius()`) in createState/buildTerrain/
    getBaseColumn (`AnchorBiomeSource.updateSeed(seed, radius)`), routes sea chunks through the floating delegate with
    `routePath = "sea"` when the low biome is sea, handles `sea` in surface override/coast palette repaint/ocean
    quick-reject/bank style/path lookup, and returns origin `(0,0)` for the anchor world.
- **Probes/verification**:
  - `AnchorFeatureProbe` seeds 16/12345/99: forced Volcano, 1 plateau, floating cluster, 3 Tundra ridges, 2 lakes
    (both arch) present on every seed; `AnchorRadiusProbe` seeds 16/12345/99 at radii 600/700/800/900/1000 all pass
    (2 Plains structures, 1 massif, volcano, 1 plateau, floating cluster, 3 Tundra ridges, 2 arch lakes = 11 checks);
    seed16 at 1500/3000/5000 also 11/11.
  - `AnchorSpawnProbe` seed16: spawn center `(0,0)` redwoods land H=75.2; outer `(1100,0)` sea H=48.1 flooded; island
    clusters in sea cells = 0, floating island cells = 3; reef cells in sea = 66.
  - `AnchorMapPreview` (full biome with fine warp) rendered seeds 16 and 12345: same reference-like arrangement with
    visibly different ragged borders/coast per seed; shares nearly identical (see above).
  - Dedicated-server anchor smoke (seed16, `level-type=sonariaworld\:anchors`, 17 checks all `PROBE_OK`, no mod
    errors): Plains mega structures `(159,101,-700)` & `(-127,125,-473)`, mountain top `(467,175,-274)`, volcano
    `(-797,138,-35)`, plateau terrace `(624,114,-591)`, floating island `(325,149,-391)`, 3 Tundra ridges
    `(-338,113,709)`/`(-39,138,777)`/`(264,113,681)`, lake1 water `(480,71,73)`, lake2 water `(750,68,-261)`, river
    water `(17,75,-67)`, inner sea `(-407,62,-656)`, floating sea `(288,62,-415)`, outer ocean
    `(1100,62,0)`/`(-900,62,900)`/`(1500,62,-900)`.
  - Custom-radius codec+server smoke (`anchors_small` datapack preset with `"radius": 700`, seed16, 13 checks all
    `PROBE_OK`): scaled Plains structures `(111,100,-490)` & `(-89,121,-331)`, scaled massif `(327,196,-192)`,
    volcano `(-558,147,-25)`, plateau body `(475,95,-394)`, floating island `(223,124,-275)`, scaled Tundra ridges
    `(-237,116,496)`/`(-28,115,544)`/`(185,117,477)`, scaled lakes `(336,73,51)`/`(525,74,-183)`, river
    `(17,73,-37)`, outer sea `(800,62,0)`/`(-700,62,0)`.
  - Regression combined `all_biomes` dedicated-server smoke (seed16, `smoke_nine_c12`), standalone mountains and
    standalone floating-islands smokes all still all `PROBE_OK` unchanged.
- Temp tools: `AnchorMapPreview`, `AnchorFeatureProbe`, `AnchorSmokeFind`, `AnchorSpawnProbe`, `AnchorRadiusProbe`;
  smoke packs `anchor_smoke` (default radius 1000) and `anchor_smoke_small` (custom radius 700 preset datapack).

### 20.9 Anchor World radius/customize polish, Tundra slice fix and Plains sub-biomes (latest)

Supersedes the radius/feature-size notes in 20.8:

- **Tundra forced-ridge slice fix (`x=0` bug on custom-radius worlds):** `AnchorLayout.forcedForCell` assigns every
  forced anchor a unique feature-grid cell, moving collisions to the nearest free neighbouring cell at small radii.
  At radius 600 (old user world seed `5045795882071027972`) Tundra anchors #1/#2 shared cell `(-1,1)`; #2 was remapped
  to cell `(-2,1)` while its real center stayed near `(-27,466)`. `TundraField.ridgesNear` scanned only
  `RIDGE_QUERY_MARGIN=310 < RIDGE_CELL=320`, so chunks just east of x=0 could not see the remapped cell `(-2,1)`
  and generated ordinary plains on one side of the ridge -> vertical slice along x=0. Fix: `RIDGE_QUERY_MARGIN =
  RIDGE_CELL + 310 = 630` (queries cover the +/-1-cell forced remap). Probe `TundraCutProbe` on that seed/radius now
  shows continuous ridge tops across x=-8/0/8 around z=446/466/486 (e.g. z=466: 124/123/123) descending smoothly
  to ground at the ridge edge; routing and column placement use the same `ridgesNear`. All other forced anchor kinds
  have only one anchor per world (Plains structures have two anchors separated by fixed opposite x signs and cannot
  collide), so Tundra was the only remapped multi-anchor kind; `IntersectsTundraRidge` chunk routing automatically
  picks up the fixed query.
- **Default diameter 600 / smaller slider:** `AnchorLayout.DEFAULT_RADIUS` is now 300 blocks (= diameter 600),
  `MIN_RADIUS=200` (= minimum diameter 400), `MAX_RADIUS=5000` (diameter 10000). `AnchorSonariaChunkGenerator.CODEC`
  keeps storing integer `radius` (optional, default 300, range 200..5000), so old saved worlds with radius 600/700
  remain valid. `AnchorCustomizeScreen` slider now edits **diameter** in blocks (min 400, default 600, max 10000,
  step 50) with a quadratic mapping `fraction = sqrt((d-min)/(max-min))` so small diameters get most of the slider
  travel; label shows `Diameter: X blocks (radius Y)`, hint now states default 800 per 20.13. Done stores `radius = diameter / 2`.
- **Feature scaling for small radii:** `AnchorLayout.featureScale() = clamp(radius/1000, 0.08, 1.0)` (1.0 at old
  1000 radius, 0.3 at new default diameter 600, 0.2 at minimum). Applied to landmark sizes so they fit tiny circles:
  Mountains massif/crag `scale`; Volcano cone radius/height/craterDepth; Layered plateau radius, riser step and
  satellite minimum radius; Tundra ridge halfLen/halfWid/step/summitExtra, profile widths, shelf protrude/thickness/
  bumpAmp and pond radius; Floating island mainR/depths/satellite radius/omitted fixed spacing/tiny radii (fallback
  jitter offset clamped to >=0.5 scale); Plains normal/mega formation scale. Forced/highland Plains mega structures
  use `max(featureScale, 0.85)` to stay big. Layered anchor moved from `(690,-590)` to `(640,-540)` and outer coast
  clamp min raised from `0.90R` to `0.92R` so the top-right Desert Plateau anchor is never swallowed by the ragged
  outer coast at tiny radii (previously e.g. seed7 radius300 anchor became sea). Probe results: `AnchorRadiusProbe`
  seeds 16/12345/99/7/5045795882071027972 etc. at radii 200/300 all 11/11 landmarks present (2 Plains clusters,
  massif, volcano, plateau, floating cluster, 3 Tundra ridges, 2 arch lakes); seed 16/... radii 600/1000/1500/3000/
  5000 also pass. Radius 150 was occasionally short of the floating cluster (tiny sea pocket/footprint conflict)
  so minimum was fixed at 200.
- **Default-radius dedicated-server smoke (seed16, `level-type=sonariaworld\:anchors`, 20 checks all `PROBE_OK`):**
  scaled landmark blocks `(47,80,-210)`/`(-38,80,-142)` (Plains huge structures), `(140,95,-83)` massif,
  `(-239,90,-11)` volcano, `(194,92,-171)` plateau, `(97,145,-125)` floating island, Tundra ridges
  `(-102,90,212)`/`(-12,88,233)`/`(79,86,204)`, lakes `(144,67,22)`/`(225,77,-79)`, river `(17,74,1)`, inner sea
  `(-120,62,-195)`, floating sea `(97,62,-125)`, outer sea `(330,62,0)`/`(-330,62,-330)`/`(1100,62,0)`, plus
  `execute if biome` checks `plains_highlands` at `(-100,-195)`, `plains_grove` at `(-115,-250)`, and meadow
  `plains` at `(-49,-230)`.
- **Custom-radius server smoke (`anchors_small` preset `"radius": 200`, 15 checks all `PROBE_OK`):** scaled
  landmarks `(31,100,-140)`/`(-26,100,-95)`, massif `(93,84,-55)`, volcano `(-160,85,-7)`, plateau `(126,85,-109)`,
  floating `(62,110,-92)`, ridges `(-68,92,141)`/`(-8,92,155)`/`(52,87,136)`, lakes `(96,67,14)`/`(150,65,-53)`,
  river `(17,74,10)`, inner/floating/outer sea.
- **Plains split into sub-biomes:**
  - `PlainsSubBiomes` (common, pure Java, active only when an `AnchorLayout` exists): **Highland Plains** ellipse in
    canonical 1000-radius coordinates centered `(-36,-542)`, radii `(334,224)` (matches the yellow highlighted area
    of the reference map, scaled by layout radius) with a 2-octave ragged edge noise (`0.13` + `0.06`);
    **Plains Grove** = remaining Plains where low-frequency grove noise `0.68*n(0.0065)+0.32*n(0.017) > 0.10`
    (outside highlands).
  - New biome JSONs copied from `plains` with same shared-feature order (no feature-order cycle):
    `plains_grove.json` ("Plains Grove", lush `#5f9c3c` grass/`#3d7a3a` foliage, replaces `plains_tree` with
    `plains_grove_tree` = count 4, no rarity filter -> dense grove) and `plains_highlands.json` ("Highland Plains",
    rocky green `#6f9849`/`#4a7f42`, sparse `plains_highland_tree` = count 1 + rarity 3). Base `plains` remains
    open flower meadow. Lang keys `biome.sonariaworld.plains_grove/plains_highlands`.
  - `AnchorBiomeSource` resolves base Plains columns in `biomeAtQuart` and `biomeAtBlockSmooth` to the sub-biome
    holder; `biomeAtBlockLow` intentionally stays plain `plains` so low-frequency chunk routing/path logic still
    works. `AllModBiomesBiomeSource` filters out `sea`, `plains_grove`, `plains_highlands`, so `all_biomes` stays
    exactly the same 9 biomes/indices (combined-n ine smoke passed). `CombinedSonariaChunkGenerator.canonicalBiomePath`
    maps both sub-biome paths to `plains` for surface/river/spawn/path handling; `isKnownBiomePath` accepts aliases.
  - **Highland dense big structures:** `PlainsField.cellTouchesHighlands` sample-checks formation/mega cell corners;
    formation cells overlapping the highland use `computeHighlandCluster`: 5-7 big formations per cell
    (`buildColossalArch`/`buildGiantMesa`/`buildRockTower`, types 4-6, `big=true`) placed randomly across the cell
    interior (`+/-0.42*FORMATION_CELL`) where `centerInPlainsBiome && highlandsAt`, scale
    `max(featureScale, 0.85)*(0.68..1.02)*(0.88+0.20*rugged)`, per-subformation higher-priority route rejection,
    combined into one `FormationSite` with conservative reach (`MAX_FORMATION_REACH` raised 90->170). Highland mega
    cells use chance 0.92, scale `max(featureScale,0.85)` and skip pond/spring rejection; forced Plains mega
    structures also use scale `max(featureScale,0.85)`. Seed16 radius300 probe: highland Plains rock coverage
    **31.0%** of sampled columns (was ~1.3% before highlands); `AnchorPlainsRender` oblique image
    `highlands_r300f.png` shows densely packed 40-54 block tall arches/mesas/towers filling the yellow zone.
  - Temp tools added: `TundraCutProbe`, `AnchorRadiusProbe`, `HighlandProbe`, `AnchorPlainsRender`, `FindPlainsSub`,
    `QuickPoint`; smoke packs `anchor_smoke` (radius300 default 20 checks), `anchor_smoke_r200` (custom preset
    radius200 15 checks).

### 20.10 Less obvious biome shapes + bigger anchor-only Mountains/Floating landmarks (latest)

- **More meandering/organic biome borders:** `AnchorLayout.warp` now uses 5 broad low-frequency layers
  `44@0.0026, 46@0.0056, 58@0.0105, 40@0.020, 22@0.038` plus 5 fine layers
  `20@0.058, 15@0.115, 11@0.24, 7@0.52, 4.5@1.10` (previously 4+5 weaker layers). Bigger mid-scale amplitudes produce
  visible bays/peninsulas/wavy lobes instead of simple rounded Voronoi blobs while keeping the same reference anchor
  layout and seed-to-seed variation. Low-frequency routing uses the 5 broad layers, block/surface biome lookup uses all
  10. Seed16 shares: arch 9.59%, volcano 2.35%, floating 1.79%, layered 1.56%, mountains 1.01%, plains 8.27%, redwoods
  15.54%, sea 46.44%, swamp 4.39%, tundra 9.06%. `AnchorRadiusProbe` seeds 16/12345/99/7 and seeds
  1/42/777/5045795882071027972 at radii 200/250/300 all 11/11 landmarks present after the stronger warp.
- **Bigger Mountains mountain + Floating island only in Anchor World:** `AnchorLayout.forcedLandmarkBoost()` returns
  1.0 when no anchor layout is active (natural generation, `all_biomes`, standalone presets) and ramps 1.0 at minimum
  radius 200 up to **1.30 at radius 300+**. `MountainsField.computeMassif` multiplies the from-anchor forced massif
  scale by this boost (only when `forced != null`); `FloatingIslandsField.computeCluster` multiplies the forced
  cluster's island scale by the boost only on normal (non-fallback) attempts. Natural massifs/clusters elsewhere are
  unchanged, so this is anchor-world-only and does not alter other presets. Query bounds raised to cover the larger
  footprints: `MountainsField.MAX_MASSIF_REACH 150 -> 230`, `FloatingIslandsField.MAX_CLUSTER_REACH 76 -> 115`.
  Seed16 radius300: forced massif plan top rose 100 -> 109 (36 blocks above ground 73, 30% larger linear scale);
  floating cluster is 30% larger with island top/center around `(97,142,-121)`. 1.45x was tested and rejected because
  it blocked the floating cluster at seeds 12345/1 (radius300) and min radius200.
- **Small-pocket floating fallback hardening:** forced floating clusters now try up to 64 attempts total (normal 14,
  small 14, tiny 36); tiny attempts (>=28) place centers along a deterministic golden-angle spiral within the scaled
  offset radius instead of random jumps, and tiny main radius minimum lowered to 1.5. Together with the boost ramp this
  keeps the guaranteed floating cluster present at minimum radius 200 for all tested seeds.
- **Updated smokes:** default radius300 anchor smoke (`anchor_smoke`, 20 checks) passes with updated floating point
  `(97,142,-121)` and highland biome point `(47,-210)`; custom radius200 smoke (`anchor_smoke_r200`, 15 checks) passes
  with updated floating point `(57,119,-83)`; combined `all_biomes` smoke (`smoke_nine_c14`) still all `PROBE_OK`.

### 20.11 Flower Cave biome (geometry, palette and integration; second floor/palette greenery updated in 20.13)

- **New standalone biome / preset / generator:** `sonariaworld:flower_cave` (`FlowerCaveField` +
  `FlowerCaveChunkGenerator`, `biome/flower_cave.json`, `world_preset/flower_cave.json`, lang keys, registry codec,
  `/sonaria worldgen flowercave [cellRadius]`), inserted after `anchors` in `normal.json`. Lush teal-green meadow base
  height (~70 + rolling hills) reusing the exact plains/mountains feature order (cycle-safe).
- **2x larger, elongated and organic complexes (`FlowerCaveField`):** `COMPLEX_CELL=352`, `COMPLEX_CHANCE=0.86`,
  jitter +/-24; natural worlds use `scale = 2.0 * max(rawFeatureScale,0.76) * (0.94..1.08)` (the forced anchor scale is
  fitted to the available biome space, see 20.12). Main dome is
  visibly elongated/rotated: `rx=(24.5..27.5)s`, `rz=(17..19.5)s`, long axis = entranceAngle +/-0.30 rad; 2-3 satellite
  domes are elongated/rotated tangentially (`rx=(12..15.2)s`, `rz=(8.5..10.7)s`, angle = radial+90 deg +/-0.55), placed
  at `(mainDirR + avgSatR)*(0.90..0.99)`; all dome boundaries use rotated ellipse coordinates plus stronger 3/5-lobe and
  noise wobble (0.075/0.052/0.05/0.028) and stronger domain warp `warpAmp=2.8+1.05s`. Broad **smooth saddle webs**
  (`Saddle`) merge main+satellite (and close satellite pairs, distance < 1.08*(rA+rB)) into one continuous rock surface:
  full-width `W=max(9s, 0.66*minRx)` rounded web from floor to `topBase(t)` with smoothstep interpolation and slight
  arch bulge (0.07/0.06*minRyTop); old narrow tube `connectors` are no longer emitted. Leaning exterior columns (4-6
  with ellipsoid caps), wide entrance-side apron, guaranteed arched main entrance (radius max(2.95,3.55s)) and arched
  walk-through corridors per satellite (radius max(2.85,3.40s), arch height max(5.0,5.95s)) remain.
- **Large random noise bites (not just shell holes):** `holeField(x,y,z)` is a four-octave 3D-like noise field
  (frequencies scaled by `1/sqrt(scale)`) with adaptive threshold `0.105 + 0.165*edge` depending on normalized height
  (`edge` grows near roof/ground around mid-height 0.46). Applied to every `SPAN_ROCK` above `floorY+1`, carving large
  concave chunks and see-through gaps out of the whole dome/saddle/column silhouette (roughly 20-30% arc bites as in the
  reference), while interior floor, second-floor plate, stairs, pillar and water are added afterwards or grounded so
  they stay intact. Explicit front-fan windows, roof oculus above pond/atrium and satellite skylight are additional cuts.
- **Interiors:** main chamber hollow inner radii `rx-wall`, `rz-wall`, inner ceiling; flat stone second-floor plate at
  `secondFloorY=floorY+rise` (`rise=max(7, round(9s))`, ~87-88 at s~2) with 2-block thickness; excludes stairwell
  `stairHoleR=stairOuterR+0.02` and ragged pond atrium (`atriumR=pondR+1.1`); two-turn spiral stair around central
  pillar (`pillarR=max(1.75,2.0s)`, band width `max(2.0,2.15s)`) from `floorY` to `secondFloorY`, surface quantized to
  0.5 blocks via natural bottom slabs; lower floor has 0-2 block mossy platforms, flat rings around stair/entrance, and a
  sunken pond (depth 1-3 depending on scale, water at `floorY`); 42% chance waterfall shaft from roof oculus into pond;
  main wall lower/top won't leak water (probe 0 leaks).
- **Natural palette only:** materials are raw/natural vanilla blocks: stone, cobblestone, mossy cobblestone, tuff,
  deepslate, andesite, granite, cobbled deepslate, calcite, dripstone, dirt/coarse/rooted dirt, grass, moss, podzol,
  sand/gravel/clay/mud; second floor/stairs use only stone, cobble, mossy cobble, tuff, cobbled deepslate and
  `stone_slab`/`mossy_cobblestone_slab`/`tuff_slab`/`cobbled_deepslate_slab` (no planks/bricks/polished andesite).
  Decor: giant star flowers built from persistent cherry/pale-oak/flowering-azalea leaves, amethyst/budding amethyst,
  red mushroom/red nether wart, honeycomb/pumpkin, hay/sponge, warped wart/sculk, calcite and natural glow blocks
  (shroomlight/froglight/glowstone) around mangrove stems; palm-like dark-oak/azalea/moss plants; purple amethyst geode
  spires (calcite base, amethyst/budding shaft, amethyst cluster/bud tips, natural side buds); giant red/brown mushrooms
  with calcite spots; hanging roots/shroomlight and small interior plants. No concrete, stained glass, purpur, wool or
  industrial blocks. Decor size scales: `sizeScale=clamp(s*0.90, 0.85, 2.2)`, petals up to 9, palm fronds up to 8,
  mushroom cap radius up to 4. Up to 48 decor sites per complex (flowers/palms/crystals/mushrooms in lower/satellite/
  upper chambers + exterior apron), air-only clipped writes; support resolved from column plan.
- **Lagoon & reefs:** lagoon beside each complex at `entranceAngle+0.68+/-0.10`, radii `(17.5..22)s x (14.5..18.5)s`,
  offset `rDir + lagDirRadius*0.82` (using rotated main ellipse), depth 2-3, shore clamped to `waterY+1`; 6-8 large reef
  spire clusters (`makeReefSpire` height 7..15.5*s, radiusScale*(0.95..1.37)*max(1,s*0.75)); global reef grid
  `REEF_CELL=88`, chance .42, clearance 20. `protectedColumn` shields complexes/reefs from shared rivers.
- **Combined all_biomes integration:** `BiomeBorderField` flower cave fixed slot 3, center radius changed .590 -> **.545**
  so its world share is now **9.83%** (comparable to other biomes; previously 4.26% tiny patch); group 7,
  `out[7]` weight (array length 8), `CombinedTerrainHeight` blend, routing priority after mountains before ocean.
  `COMPLEX_CELL=352` gives 57 cells with centers in flower biome in +/-4k domain; combined seed16 nearest complex
  `(1217,517)` scale1.94, `FlowerBatch` combined seed16/12345 + standalone all OK.
- **Anchor World (updated in 20.12):** `Kind.FLOWER_CAVE` stays forced at `(680,300)`; the former lower-right Arch site
  `(690,60)` is restored as `Kind.ARCH` and the three `FLOWER_CAVE_EXTRA` sites moved to `(500,430)`, `(840,220)`,
  `(600,580)` so Flower Cave hugs the lower-right coast without overlapping the Arch lakes/desert. Seed16 radius300:
  Flower share ~8.8% of the circle (~10.7% land), bbox `[56..284,-8..234]`, forced complex centered ~`(171,133)`,
  scale ~0.88, reach ~75, top ~94, actual footprint maxR ~52 with purity 1.000; Arch share ~10.9%. See 20.12 for
  power-diagram biases, physical-clearance fitting and new lake carving.
- **World-type rule restored for Mountains (see 20.12):** the temporary global shrink (`MOUNTAINS_CENTER_RADIUS=.780`,
  even/even massif gate, chance .90, crags .16, combined scale x1.14) was reverted. `MOUNTAINS_CENTER_RADIUS` is back
  to `.703`; `MountainsField` uses `MASSIF_CHANCE=.84`, `CRAG_CHANCE=.60` and normal scale in `all_biomes` and
  standalone (huge biomes host many structures: `MountainsPatchProbe` 60x60 cells -> 282 massifs, 394 crags, share
  9.83%). Only anchor worlds (`BiomeBorderField.isAnchorWorld()`) suppress natural massifs/crags and fit one big
  forced massif into the Mountains region.
- **Verified (seed16, final after 20.12 fit/lakes):** offline `FlowerCheck` anchor r300: entrance 25/25 clear/floor
  solid, water leaks 0, second floor 554/554 columns reachable (58 stair states), flood reaches main/satellites/upper
  floor; `FlowerBatch` combined seed16/12345 and standalone OK, anchor r300/r600 OK (minimum r200 shrinks the fitted
  forced cave to scale ~0.53 and second-floor ring 11-35 columns, so its fixed >=40-column assertion flags 5 seeds;
  entrance/stairs/0-leak checks still pass). Dedicated-server point-forceload smokes (schedule 600t): standalone
  `flower_standalone` 18 checks all PROBE_OK; combined `flower_combined` 19 checks all PROBE_OK; Anchor
  `anchor_smoke_flower` 20 regenerated legacy checks + 18 flower checks all PROBE_OK (38/38, no errors/warnings).
  Temp tools: `FlowerProbe`, `FlowerCheck`, `FlowerBatch`, `FlowerSmokeFind`, `FlowerVoxelRender`, `FlowerSlices`, `RingProbe`,
  `FlowerAnchorArea`, `FlowerCombinedStats`, `MountainsPatchProbe`, `FlowerLakeCheck`, `FlowerDebugTunnel`,
  `AnchorPtsGen`, `AnchorFootprintPurity`, `AnchorRadiusProbe`, `AnchorLakeMap`, `AnchorLandmarkFit`; reference
  images extracted to temp `flower_refs` (not committed).

### 20.12 Anchor World constrained-landmark fit, world-type structures and lakes (initial pass; final values in 20.13)

- **World-type rule:** constrained anchor biomes (Mountains, Layered Plateau, Flower Cave) host exactly one fitted
  landmark each, while the same biomes in huge `all_biomes`/standalone worlds keep their normal dense grids (Flower
  Cave `COMPLEX_CHANCE=.86` x2 complexes, Layered Plateau `PLATEAU_CHANCE=.68`, Mountains `MASSIF_CHANCE=.84` +
  `CRAG_CHANCE=.60`). Anchor worlds suppress natural extra Mountains/Layered/Flower structures (non-forced cells return
  null), leaving one forced landmark per region.
- **Anchor layout / power diagram (`AnchorLayout`):** fixed reference sites + seed jitter now use additive
  power-diagram biases in canonical radius-1000 units squared: final values are listed in 20.13 (this first pass had
  `BIAS_ARCH=-6000`, `BIAS_FLOATING=3500`, `BIAS_SEA=0`, etc.). `nearest`/`ownerMargin`/non-ocean fallback evaluate `d^2 - bias` (pair
  normalization unchanged). Arch site `(690,60)` restored; Flower extras `(500,430)`, `(840,220)`, `(600,580)`.
  Seed16 r300 sampled-circle shares: arch 10.87, volcano 3.68, floating 2.41, flower 8.83, layered 3.61,
  mountains 2.70, plains 12.41, redwoods 19.33, sea 17.47, swamp 6.82, tundra 11.87 (sub-biome names excluded).
- **Physical clearance & fitted centres:** `AnchorLayout.refineForcedCenter` searches up to `190*scale` blocks inside
  the owner biome: coarse 11x11 lattice uses 24-ray clearance (step cap/28); 8 best candidates are re-evaluated with
  48 rays at 1-block step; a 4-level halving hill climb (36 rays/1.25 step) refines the winner. `fitRadius(x,z) =
  physicalClearance(owner,x,z,48,1.0) - 1.5` ray-marches real block-space `biomeIndexAt` including the ragged warp
  (the old warped-space `borderDistance` overestimated clearance by 10-30 blocks at r300).
- **Layered Plateau anchor fit (`LayeredPlateauField.computeAnchorSite`):** tries radii `avail * {1.05,0.98,0.91,
  0.84,0.77,0.70,0.63,0.56,0.50,0.44,0.39,0.34,0.30,0.26,0.22}` largest-first with deterministic per-attempt shape
  RNG; `buildPlateauSite(..., compact=true)` uses compact shoulder satellites (`dist=0.28..0.50r`,
  `sRadius=0.28..0.48r`, aspect 0.78..1.14) and short rim tunnels (`maxLength=0.80r+5` instead of `1.55r+16`); terraces
  get 4-5 levels and `step=round(4.0+0.085*r+1.5*roll)`. `anchorFootprintFits` samples the actual warped terrace
  footprint on a 2-block grid + rim tunnel centerline/mouth + 2-block boundary owner margin; measured
  `anchorReach=maxR+4` is stored on `PlateauSite` and used by `intersectsFootprint` for tighter chunk routing (natural
  plateaus keep old `reach`). Seed16 r300: centre `(171.8,-157.9)`, avail 35.5, radius 27.3, 4 levels, step 7, top
  107, actual maxR 35.1, purity 1.000; seed504 radius 31.3 / 5 levels / top 117; seed777 radius 28.5 / top 102.
- **Mountains anchor fit (`MountainsField.computeAnchorMassif`):** tries two deterministic shapes per scale step
  `avail*factor/70*roll*rugged` (factors 1.70 down to 0.19) with `anchorMassifFits` sampling actual `PrimitiveSculpt`
  rock columns on a 2-block grid + 2-block owner margin. Accepted sites use measured `reach=maxR+4` and store a
  block-grid footprint mask (`Site.footprintMask/fpOriginX/Z/fpStep`) used by `featureIntersects` for accurate
  box/chunk routing, so the large massif never steals floating-island chunks. `computeCrag` returns null in anchor
  worlds. Seed16 r300: centre `(131.6,-70.7)`, avail 29.0, reach 31.0, top 128, maxR 27.1, purity 1.000; seed777
  reach 42.2/top 179; seed99 reach 38.7/top 155; all 8 test seeds r300 purity 1.000.
- **Flower Cave anchor fit (`FlowerCaveField.computeComplex`):** forced scale is fitted
  `clamp(avail*0.94/61, 0.55, 2.30) * (0.96..1.02)` (natural worlds keep x2 scale); centre is refined physically.
  Seed16 r300: centre `(170.7,133.2)`, avail 58.7, scale 0.88, reach 74.8, footprint maxR 52.3, purity 1.000 (no
  Arch overlap). At minimum r200 region avail 32-39 gives scale ~0.53 / footprint maxR 28-31 (pure, small interior).
- **Lakes (`AnchorLayout.BASE_LAKES`, `AnchorFeatureCarver.carveLake`):** base radii enlarged to `(44,35)` and
  `(46,36)` canonical (seed16 r300: lake1 rx 13.2/rz 10.5 waterY 67; lake2 rx 13.8/rz 10.8 waterY 75). Two extra
  Arch-owner protect sites (`LAKE_PROTECT_BIAS=19000*s^2`) keep lake cells Arch (outer 1.9x apron tips touch a
  neighbour in 3/16 seed-lake combos, 234-239/240 ring samples Arch). `carveLake` uses organic 3/5/8-lobe shoreline,
  water level `min(centerTop-1, floor(rimAvg)-1)` from 24 rim samples at 1.28 radii, basin depth `1+round(4.6*(1-s)^0.78)`
  (1-6 blocks), flush shoreline block at `waterY`, and smooth bank blending from `waterY` to natural terrain over
  s=1.0..1.85 (removes the old raised ring/cliff over low dunes). Landmark protection (`top > natural+5`) unchanged.
- **Verification (final):** `AnchorRadiusProbe` 15/15 for 8 seeds at radii 200/250/300 and seed16 radius 400;
  `AnchorFootprintPurity` seeds 16/12345/99/7/1/42/777/504... radius300 all purity 1.000 (plus seed16 r200/r600);
  `AnchorLakeSeeds` 16 seed-lake combos x 3 radii core/rim pure; `AnchorPtsGen` regenerated anchor smoke points
  (plains1/2, mountain `(126,121,-80)`, volcano `(-192,95,-27)`, plateau `(152,104,-159)`, floating `(96,141,-127)`,
  lakes y67/y75, river `(21,74,8)`, `plains_grove (-23,-55)`, `plains (-26,-86)`, `plains_highlands (-29,-96)`);
  dedicated-server Anchor smoke 20 legacy + 18 flower checks all PROBE_OK, standalone 18/18 and combined 19/19 all
  PROBE_OK. New temp tools: `AnchorPtsGen`, `AnchorFootprintPurity`, `AnchorLakeMap`, `AnchorLandmarkFit`,
  `OverlapProbe`, `FloatingFixProbe`, `FloatingSiteProbe`, `SeaCheck`.

### 20.13 Anchor default 800, clean inner-sea anchors and full-size floating islands

- **Default diameter 800:** `AnchorLayout.DEFAULT_RADIUS` 300 -> **400** (default circle diameter **800** blocks;
  min diameter 400 / radius 200 and max diameter 10000 / radius 5000 unchanged). `AnchorSonariaChunkGenerator.DEFAULT_RADIUS`,
  the `anchors.json` codec default (radius omitted), `AnchorCustomizeScreen` slider default and `en_us` hint
  ("Default: 800 blocks.") follow automatically.
- **Clean inner sea restored with `Kind.SEA` anchors (no floating islands):** the `sea` biome already existed
  (ocean delegate, group 6, reefs only, no floating cluster). Added a fourth `Kind.SEA` site at canonical
  `(150,-260)` forming a central clean-sea gulf between Plains/Redwoods/Arch/Floating, alongside upper-left clean-sea
  sites `(-400,-650),(-590,-520),(-370,-500)`. Final power-diagram biases: `BIAS_ARCH=-9000`, `BIAS_FLOATING=9000`,
  `BIAS_LAYERED=34000`, `BIAS_MOUNTAINS=24000`, `BIAS_FLOWER=10000`, `BIAS_FLOWER_EXTRA=3000`, `BIAS_SEA=8000`,
  `BIAS_REDWOODS=-3000`, `BIAS_SWAMP/VOLCANO/PLAINS/TUNDRA=0`, `LAKE_PROTECT_BIAS=19000`. Seed16 radius400 shares:
  sea 22.05% (incl outer ocean; inner clean sea 8.4% of circle), arch 10.14, volcano 3.53, floating 1.64, flower
  8.72, layered 3.44, mountains 2.72, plains 10.73, redwoods 18.55, swamp 6.51, tundra 11.98. `AnchorCleanSeaProbe`
  (sea cells with r<0.88R) 7.8-9.0% across eight seeds at radius400; no floating clusters spawn in `sea` biome.
- **Full-size anchor floating islands (`FloatingIslandsField`):** `computeCluster` no longer shrinks anchor islands
  with `AnchorLayout.featureScale()`; `featureScale = Math.max(1.0, AnchorLayout.featureScale())` gives normal
  all-biomes sizes (main top radius 12..23, satellites 7.5..14, tiny islets 2.8..5.4, ponds/bridges and fallback
  medium/tiny attempts preserved for small pockets). Forced anchor clusters first recenter with `forcedAnchorCenter`
  (cached with the cluster): samples a 4-block grid over `150*max(featureScale,0.2)` blocks around the site, marks
  usable sea cells (`combinedOceanWeight>0`, `biomeIndexAt==floatingIslandsIndex`, `baseHeight<WATER_Y-1`), probes 16 rays per
  candidate, picks max radial clearance with `-0.15*siteDistance` tie-break. Seed16 radius400 main top radius 13.8
  (y111); seeds12345/99/7/1/42/777/504 = 11.2..15.1, 2-3 islands (old radius-scaled were 3.9..11.3, tiny one-tree
  islet). `forcedLandmarkBoost` remains Mountains-only. `FloatingSizeProbe` r400 shows main islands 22-31 blocks
  across with satellite/tiny islets.
- **Verification (default radius400):** `AnchorRadiusProbe` 8 seeds radius400 and radius200 all 15/15;
  `AnchorFootprintPurity` seed16/504/777 radius400 purity 1.000 (seed16: M centre `(181,2,-100)` avail34.9 reach34.6
  top135; L centre `(236,3,-208)` avail47.5 radius49.8, 5 levels, step10, top144; F centre `(226,9,178)` avail78.8,
  scale1.17, top103); `AnchorLakeSeeds` 16 combos x3 radii core Arch; default Anchor smoke regenerated for radius400
  (`AnchorPtsGen` + `FlowerSmokeFind anchor 16 400`): 20 legacy checks (plains1/2, mountain `(174,129,-109)`,
  volcano `(-323,96,-63)`, plateau `(220,139,-235)`, floating island `(123,111,-184)`, lakes y71/y81, river
  `(28,77,122)`, grove `(137,70,-256)`, highlands `(-44,70,-144)`, meadow `(127,70,-238)`, inner/floating/outer
  seas) + 18 flower checks = 38/38 PROBE_OK. Standalone/combined Flower smokes unchanged from 20.11 (18/18, 19/19).
  New temp tools: `FloatingPocketProbe`, `FloatingSizeProbe`, `AnchorCleanSeaProbe`, `SeaCheck`.


- **Flower Cave second-floor contour ring and more greenery (supersedes 20.11 flat stone plate/palette):** second
  floor is now an open organic balcony ring following the cave wall contour instead of a stone disc:
  `outer=0.995` (reaches the chamber inner-wall contour), `inner=clamp(0.665+0.055*innerNoise,0.56,0.74)` gives a
  wavy wide central opening over the lower floor/pond; `stairLanding` collar (`stairDist <= stairHoleR+2.4`) plus a
  3-block radial `stairBridge` from the stairwell to the ring keeps the whole ring reachable (`FlowerCheck 16 400`:
  ring 759 cols, single component, 759/759 reachable, stairs 134 states, leaks 0). `secondFloorMaterial` is fully
  non-stone: top MOSS/GRASS/PODZOL/ROOTED_DIRT/COARSE_DIRT, body DIRT/ROOTED_DIRT, underside MOSS/ROOTED_DIRT/
  COARSE_DIRT (no stone/cobble/tuff/deepslate on the floor). Overall greenery pass: `rockMaterial` tops mostly
  moss/grass with fewer bare strata, ceiling undersides more MOSS/MOSSY_COBBLE (plus dripstone/calcite); `strataBlock`
  uses MOSS (>0.24), MOSSY_COBBLE (>0.02, plus negative-moss random patches), fewer stone variants; `pillarMaterial`
  moss/mossy cobble bands; `stairMaterial` moss/mossy/stone steps and mostly mossy/stone slabs; `interiorFloorMaterial`
  top favours MOSS/GRASS/PODZOL/coarse dirt. Smoke expectations regenerated dynamically: anchor second_floor_block is
  podzol (standalone grass_block) instead of stone/mossy cobble; dedicated-server smokes after the ring/greenery pass
  pass standalone 18/18, combined 19/19 and default anchor (radius400) 38/38 PROBE_OK with 0 errors.

### 20.14 Long organic clean-sea strait, smaller Redwoods and fitted capped Volcano

- **Long clean-sea strait (`Kind.SEA_CHANNEL`):** 11 canonical polyline nodes
  `(-340,-560),(-235,-465),(-195,-380),(-180,-280),(-200,-190),(-235,-115),(-300,-70),(-400,-40),(-520,-30),(-620,-40),(-690,80)`
  connect the central/upper clean-sea bay around Swamp's east/south side to the left sea at the
  Volcano/Redwoods border (the sketch's "no water here" zone). They are **not** Voronoi sites:
  `AnchorLayout.channelWeight()` adds an explicit smooth sea strait used by `biomeIndexAt`
  (`>= OCEAN_BIOME_MIN_WEIGHT` -> `sea`), `fillWeights` (`out[6]` max with the channel weight, land groups
  multiplied by `1-channelW`), and `borderDistance` (conservative widest-shoreline clearance).
  The nominal half-width is `SEA_CHANNEL_HALF_WIDTH=58` canonical (23.2 blocks at radius400). Width is driven by
  the arc-length position along the polyline: a multi-octave 1D noise factor `0.48..1.78` alternates narrow
  passages with broad bays, plus a 5-octave ragged 2D shoreline (canonical amplitudes 11/7/4.5/2.6/1.4, scaled with
  radius), with a minimum half-width clamp of 22 canonical so the strait stays connected. `ChannelProbe2` walks
  the whole polyline: 427/427 samples are `sea` with water level 62 (`ChannelWaterProbe`: 379/379 level 62);
  cross-sections vary from ~25-block narrow passages to ~60-100-block bays/junction mouths (max 126 at the bay).
  No floating islands spawn in `sea`.
- **Smaller Redwoods:** `BIAS_REDWOODS` `-3000 -> -22000` trims the oversized lower-center forest while keeping all
  four Redwoods sites and landmarks. Seed16 radius400 shares after channel + bias: sea 24.76% incl outer ocean
  (inner clean sea ~11.0%; `AnchorCleanSeaProbe` 10.5-11.7% across 8 seeds, seaAll 23.5-26.2%), arch 10.43,
  volcano 3.71, floating 1.63, flower 9.04, layered 3.54, mountains 2.62, plains 10.60, redwoods 15.81 (was 18.55),
  swamp 5.08, tundra 12.76.
- **Volcano fills its anchor biome; fits only shrink:** Volcano now joins `refineForcedCenter`. Anchor-world forced
  volcanoes fit `radius = min(fullRadius(84..110), avail/1.12)` with height and craterDepth scaled by the same
  ratio, so the cone fills the available biome in compact worlds but never exceeds the natural all-biomes size
  in large ones. Seed16 radius400 volcano center `(-318.9,-16.0)`, rimTop 112, radius 35 -> 42; radius1000 radius
  84; radius2000 radius 94 (capped at natural 84..110, never 500). Other anchor fits are capped at natural full
  scale: Mountains `scale <= scaleRoll*(0.92+0.20*rugged)` (was up to 2.6), Layered `radius <= 108` (was 120),
  Flower `targetScale <= 2.16` (was 2.30). The default radius400 largest-fit choices are unchanged (seed16 flower
  scale1.12, layered radius45.0, mountain reach34.6).
- **Verification:** `AnchorRadiusProbe` 8 seeds x radius400/200 all 15/15; `AnchorFootprintPurity`
  seed16/504/777 radius400 purity 1.000 (seed16: M centre `(181,2,-100.0)` avail34.9 reach34.6 top135; L centre
  `(225,0,-211.8)` avail45.9 radius45.0 levels5 step8 top124; F centre `(228.6,176.9)` avail75.4 scale1.12
  reach90.8 top101); `FlowerCheck 16 400`: second-floor ring 752 cols, 752/752 reachable, 106 stair states.
  Dedicated-server default anchor smoke regenerated (`AnchorPtsGen` + `FlowerSmokeFind anchor 16 400`):
  20 base checks + 18 flower checks = 38/38 `PROBE_OK`, 0 errors/warnings. Temp probes: `ChannelProbe2`,
  `ChannelWaterProbe`, `ChannelWidthStats`, `AnchorLandmarkProbe`, `VolcanoFitScan`, `FloatingAnchorProbe`,
  `LakeDiag`. (`AnchorRadiusProbe` floating match distance updated 30 -> 40 because `forcedAnchorCenter` shifts the
  seed16 cluster 32 blocks to a wider sea spot.)

### 20.15 Remove central clean-sea anchor, compact floating pocket and revive dried rivers

- **Central clean-sea anchor removed:** deleted `{Kind.SEA, 150.0, -260.0}` (the gulf left/below Floating Islands in
  the reference sketch); the former central bay is now land (Plains/Arch/Mountains depending on seed) and `sea` is
  only the upper-left inlet + the long organic strait around Swamp. Because the gulf previously helped keep the
  Floating pocket open, the power-diagram biases were retuned: `BIAS_FLOATING 9000 -> -3000` and
  `BIAS_MOUNTAINS 24000 -> 16000` (keeping the pocket compact around its own anchor without Mountains swallowing
  it at small radii). Seed16 radius400 shares: sea 20.75% incl outer ocean (inner clean sea ~7.0%, 6.8-7.6% across
  8 seeds), arch 11.98, volcano 3.64, floating 2.28, flower 8.72, layered 3.73, mountains 2.24, plains 11.93,
  redwoods 16.71, swamp 5.27, tundra 12.76. Floating anchor islands stay full-size: seed16/12345/99 r400 main
  top radius 13.8/15.1/11.2, and `AnchorRadiusProbe` 8 seeds x r400/r200 all 15/15 (including the previously tiny
  seed99/42 r200 pockets); `AnchorFootprintPurity` 16/504/777 r400 purity 1.000; `ChannelProbe2` still 427/427 sea
  with level 62, `ChannelWaterProbe` 379/379 level 62.
- **Dried special river fixed (`AnchorWaterPlan` + `AnchorFeatureCarver`):** the guaranteed central river was
  carved as a dry gravel/sand bed because sample spacing (4 blocks) exceeded the scaled channel half-width
  (`(2.7 +/- 0.9) * 0.4 = 0.7-1.4` blocks at r400), and `carveRiver` measured distance to the nearest discrete
  sample point rather than the polyline, leaving almost no `dist < half` water columns. Fixes: `RIVER_SPACING`
  4 -> 2; width `(3.4 + 0.65 sin + 0.40 sin) * clamp(layout.scale(), 0.85, 1.5)` (physical half-width ~2.0-3.8
  blocks at r400, ~4-7.5 block wide channel); `carveRiver` now uses continuous segment projection with interpolated
  `waterY` and `halfWidth` for every column, so the channel is unbroken through bends and chunks.
- **Verification:** dedicated-server seed16 r400 anchor world probe (`RiverPointGen` + mcfunction checks): 12/12
  land samples along the special river (Plains/Redwoods/Tundra, y62-79) are `minecraft:water`; natural shared
  `RiverField` channels 3/4 water at sampled points (the single dry probe `(-80,-264)` is inside the protected forced
  Plains mega-rock footprint, `PlainsField.protectedColumn=true`, not a river bug). Default anchor smoke regenerated
  (`AnchorPtsGen` + `FlowerSmokeFind anchor 16 400`): 20 base + 18 flower = 38/38 `PROBE_OK`, 0 errors/warnings;
  `FlowerCheck 16 400` second ring 816 cols / 816 reachable / 106 stair states. Temp probes: `RiverPointGen`,
  `RiverProbe`, `DryNaturalProbe`, `FloatingAnchorProbe2`, `ChannelProbe2/ChannelWaterProbe`.
  Existing worlds keep already-generated dry chunks; a new world (or ungenerated regions) is required to see the fix.

### 20.16 Plains subtypes with shared structure profile

- **Single subtype/profile source of truth:** `PlainsSubBiomes` now defines `Subtype { MAIN, CALM, GROVE, HIGHLANDS }`,
  `subtypeAt(seed,x,z)` and a shared `StructureProfile(formationChance, megaChance, formationScale,
  highlandClusters)`. `AnchorBiomeSource.resolvePlainsSubBiome` uses `subtypeAt` for biome lookup, and `PlainsField`
  uses `structureProfile(anchorWorld, highlands)` for structure density/size, so all Plains subtypes reuse the same
  terrain, pond/spring, formation builders and highland cluster code (no duplicated generation paths or constants).
  `NORMAL` profile = `(.55, .55, 1.0)`; `ANCHOR_CALM` = `(.28, 0.0, .60)`; `ANCHOR_HIGHLANDS` = `(.55, .92, 1.0,
  highlandClusters=true)`.
- **Behavior:** ordinary combined/standalone worlds have no anchor layout, so they generate only base `plains` with
  the unchanged `NORMAL` profile (`AllModBiomesBiomeSource` still filters out `plains_grove`/`plains_highlands`).
  In Anchor World the Plains region resolves to `plains_highlands` in the yellow reference-map zone (dense 5-7 giant
  highland-cluster formations per cell + natural megas at 92%) and to base `plains`/`plains_grove` calm pieces
  elsewhere (28% small scaled outcrops per formation cell, no natural megas, only the two guaranteed Plains rock
  complexes remain forced inside the highlands). Trees/surface/special features still come only from the subtype
  biome JSON; everything else is shared code.
- **Verification:** seed16 r400 probe `PlainsCalmProbe3`: Plains grid highland 47.2% / calm 52.8%; highland formation
  cells contain 2 giant-cluster sites (reach 89.2 / 70.6) + 2 forced megas (`(63,-279)` and `(-51,-189)`, both in
  highlands), calm profile shows no natural megas. Multi-seed `PlainsCalmMulti` (8 seeds): highland has 1-2 cluster
  cells + 2 forced megas every seed; calm pieces have 0-2 small outcrops (max reach ~9.8-14.8, vs highland ~70-90)
  in seeds 99/7/42/504, none in the others (outside-lowlands stay calm). `AnchorRadiusProbe` seed16/12345 r400 15/15,
  default anchor smoke regenerated 38/38 `PROBE_OK`. Temp probes: `PlainsCalmProbe3`, `PlainsCalmMulti`.

### 20.17 Redwoods subtypes, river-fed forest lake and anchor random-river removal

- **Redwoods subtypes sharing one profile (`RedwoodsSubBiomes`):** mirrors `PlainsSubBiomes` with
  `Subtype { MAIN, SIMPLE, FLAT, HIGHLANDS, FOREST }`, `subtypeAt(seed,x,z)`, `touchesSubtype`, `flatWeight` and a
  shared `StructureProfile(mountainChance, mountainScale, pondChance)`. Ordinary worlds always use base `redwoods`
  (`MAIN`/`NORMAL=.46,1.0,.26`); `AllModBiomesBiomeSource` filters the new subtype biomes exactly like the Plains
  subtypes. Anchor World resolves Redwoods into canonical zones: `redwoods_flat` ellipse `(-630,180) rx230 rz310`
  ("flat piece & few trees" - `flatWeight` blends `rawCombinedHeight` smoothly toward a ~76-block level meadow),
  `redwoods_highlands` ellipse `(-205,162) rx190 rz175` ("mountain piece"), `redwoods_forest` ellipse
  `(-30,510) rx250 rz195` ("dense forest piece with lake") and base `redwoods` as the simple river zone. Seed16
  r400 Redwoods subtype shares: simple 35.6%, flat 26.4%, highlands 20.0%, forest 18.0%.
- **Profiles & reused code:** `ANCHOR_SIMPLE=(.12,.55,.20)`, `ANCHOR_FLAT=(.04,.45,.08)`,
  `ANCHOR_HIGHLANDS=(1.0,1.05,.10)`, `ANCHOR_FOREST=(.06,.50,.22)`. All zones reuse `RedwoodsField` terrain, ponds,
  mountain primitive/cave builders and `RedwoodsChunkGenerator`; only these profile values differ. Highland cells
  (`touchesSubtype`) are guaranteed one strong massif (min radius 30*1.05, centered at the widest interior spot with
  river clearance; seed16 r400 mountain center `(-101,118)`, radius31.5, height54.8, box `[-149..-55,62..164]`,
  0/648 samples outside Redwoods, riverDist 129.9). Other zones get only occasional small scaled mountains
  (chance 4-12%, scale .45-.55) and never block the guaranteed river corridor. New subtype biome JSONs
  `redwoods_flat/highlands/forest` reuse the exact redwoods attribute/feature stages with new placed features
  `redwoods_{flat,highlands}_{tree,bush}` (tree count1, bush2) and `redwoods_forest_{tree,bush}` (tree6, bush8)
  referencing the same configured `redwood_tree`/`redwood_bush` features; base `redwoods` keeps count3/5.
- **Forgotten forest lake (initial position; corrected in 20.18):** `AnchorWaterPlan` widens the guaranteed river smoothly into a lake basin centered at
  canonical `(110,420)` inside the forest zone: `lakeHalf=52*max(.30,scale)` and `lakeAlong=82*max(.30,scale)`
  (at r400 half-width ~20.8, along ~32.8; seed16 max half-width 20.3 at sample 222 `(42,165)`), bell-shaped taper
  joins back to normal river width on both sides. Dedicated-server probe: 6/6 points around lake center
  `(44,168)` at `(44,168),(34,162),(52,170),(42,178),(32,170),(50,160)` contain water over y60-75; anchor smoke
  `river_water` moved to `(42,66,164)` and passes.
- **Random anchor rivers disabled:** `CombinedSonariaChunkGenerator.buildTerrain` sets `rivers=null` when
  `BiomeBorderField.isAnchorWorld()` and skips every shared `RiverCarver` branch; Anchor World water is only the
  guaranteed `AnchorFeatureCarver` river/lakes, ponds/springs, swamp water and sea. Old natural-river probe point
  `(-128,278)` is now dry (`NATURAL_RIVER_DRY_OK`). Existing worlds keep already-generated chunks.
- **Verification:** server biome probe confirms `redwoods_flat` at `(-232,56)`, `redwoods_highlands` at `(-82,65)`,
  `redwoods_forest` at `(-12,200)` and base `redwoods` at `(16,84)`; `AnchorRadiusProbe` 8 seeds r400/r200 all
  15/15; `AnchorFootprintPurity` 16/504/777 r400 purity 1.000; anchor smoke 37/38 `PROBE_OK` (all structures/water/
  biomes pass; `flower_second_floor_air` now has a small cave plant on the mossy ring because shared random river
  clearing is gone), 0 errors/warnings; `RedwoodsZoneProbe` + `RedwoodsHighMtnProbe` temp probes.

### 20.18 Corrected Redwoods forest lake location

- The earlier lake widening at canonical `(110,420)` sat on the river near the Arch-side edge of Redwoods instead of
  inside the dense-forest piece shown by the reference "озеро" label. `AnchorLayout.BASE_RIVER` now bends west through
  the forest lake: waypoints `(-360,-500),(-300,-410),(-190,-300),(-70,-170),(45,-40),(95,120),(55,290),(-35,430),(5,610),(90,780),(190,900),(280,1000)`
  (canonical), and `AnchorWaterPlan.LAKE_CANONICAL_X/Z = (-35,430)` (physical `(-14,172)` at r400), inside
  `redwoods_forest` (zone center `(-30,510) rx250 rz195`). The guaranteed river now visibly flows into the forest
  lake and out south through the Tundra toward the outer ocean.
- Seed16 r400 `AnchorWaterPlan` plan: 367 samples, max half-width 16.7 at sample 235 `(-14,181)` (waterY 74,
  subtype FOREST, biome redwoods); lake basin spans roughly x `[-31..3]`, z `[165..197]` inside the forest piece.
  Dedicated-server probe around new lake center: 6/6 test columns `(-14,181),(-24,175),(-4,187),(-14,171),(-20,192),(0,168)`
  contain water over y68-83, biome at center is `redwoods_forest`, old natural-river point `(-128,278)` remains dry
  (`NATURAL_RIVER_DRY_OK`). Regenerated anchor smoke river point is `(-15,73,181)` (passes); all other structure/water/
  biome checks unchanged (37/38 with the benign second-floor cave plant). Highland mountain center moved to
  `(-101,118)` with riverDist 104.9; `RedwoodsHighMtnProbe` footprint still fully inside Redwoods.

### 20.19 River ends at forest lake; mountain moved seaward away from lake

- **River now terminates at the lake:** `AnchorLayout.BASE_RIVER` truncated to end at the forest lake center
  `(-35,430)` canonical: `(-360,-500),(-300,-410),(-190,-300),(-70,-170),(45,-40),(95,120),(55,290),(-35,430)`.
  No downstream river continues through Tundra to the map edge. Seed16 r400 `AnchorWaterPlan` has 236 samples,
  max half-width 17.5 at endpoint sample 235 `(-14,182)` (waterY 74, FOREST, Redwoods). Dedicated-server probe:
  9/9 columns around the lake contain water, biome `redwoods_forest`; all old downstream route points
  `(2,244),(36,312),(76,360)` are dry (only `(112,62,400)` reports water because it is the outer ocean at the edge).
- **Redwoods highlands mountain moved toward the sea / away from the lake:** `HIGHLANDS` zone shifted to canonical
  center `(-225,120)`, radii `(185,145)` (physical center `(-90,48)`, `148x116` at r400; highlands share 16.1%,
  simple 39.5%, flat 26.4%, forest 18.0%). `RedwoodsField.anchorHighlandMountainCenter` now scores candidates with
  lake-distance weight 0.37 and westward bias `-0.28*x`; seed16 r400 mountain center moved from `(-101,118)` to
  `(-119,101)`, radius 31.5, height 54.8, box `[-167..-73,45..147]`, 0/624 samples outside Redwoods, riverDist 130.0,
  leaving ~64 blocks from the mountain box to the lake center (~46 blocks clear forest gap after lake radius) and
  only tiny overlap at the flat-zone edge. Other Redwoods subtypes keep only occasional small scaled mountains.
- **Verification:** anchor smoke regenerated after river truncation (all water/biome/structure checks pass; the known
  `plains2_solid` probe point falls into an ocean-routed chunk near the channel and `flower_second_floor_air` has the
  benign cave plant); lake/downstream probe above; `AnchorRadiusProbe` seed16 r400 15/15; `RedwoodsHighMtnProbe`
  footprint inside Redwoods. Temp probes: `RedwoodsHighMtnProbe`, `HighlandWestProbe`, `HighlandCenterProbe`.

### 20.20 Massive active Tundra ridge chain in Anchor World

- **Anchor-only Tundra boost (`TundraField.computeRidge`):** when an anchor layout is active (`anchorWorld =
  anchor != null && borderGrid > 0`), ridge scale uses `ridgeScale = min(1.15, featureScale * 2.25)` instead of
  `featureScale` (0.90 at default r400 vs old 0.40; 0.45 at r200; capped 1.15 at r1000+). The boosted scale is
  applied consistently to `halfLen`, profile `step`, `summitExtra`, `buildRidgeProfile` widths, `halfWid`
  (`clamp 24..96`) and shelf protrude/thickness/bump parameters. Normal combined/standalone worlds keep the exact old
  scale/yaw/shape. Anchor ridges are oriented nearly east-west along the wide tundra band (`yaw = (roll*2-1)*0.22`
  instead of random 0..pi, bend factor 0.10 vs 0.18), so the three guaranteed anchor ridges overlap into one huge
  long mountain wall instead of following an arc path or scattering into small hills; no path-following logic.
- **Seed16 r400 result:** 3 overlapping forced ridges centered `(-129.9,287.3)`, `(-16.8,315.3)`, `(103.6,275.4)`,
  layer counts 7/7/6, bounding boxes `[-286..27,155..419]`, `[-200..166,157..474]`, `[-73..280,140..411]`;
  `topMax` bounds 176/179/176. Tundra grid probe (`TundraAnchorProbe`, 999 columns): 77.9% of Tundra columns are
  raised ridge rock (`topSolid > groundTop+3`), max topSolid 133, average top 95.9 (ground ~76) — a continuous
  snow-capped mega-ridge across almost the whole Tundra. Temp renders: `tundra_anchor_top_a.png`,
  `tundra_anchor_side.png` (voxel views show the long terraced snow-capped wall).
- **Verification:** `AnchorRadiusProbe` 8 seeds x r400/r200 all 15/15; server anchor smoke regenerated (all
  `tundra1/2/3_solid` pass; known missing checks unchanged: ocean-routed `plains2_solid` probe point and benign
  `flower_second_floor_air` cave plant); 0 server errors. Normal all_biomes/standalone Tundra untouched because the
  boost requires an active anchor layout.

### 20.21 Mountains: fixed swapped blob axes and grounded/smoothly bridged protrusions (latest)

- **BLOB ellipsoid axis fix (`PrimitiveSculpt`):** `PrimitiveSculpt.blob(x,y,z,rx,ry,rz,...)` stores `a=rx`,
  `b=ry`, `c=rz`, but the BLOB evaluator was using `v / p.b` and vertical half `p.c` — i.e. swapped `ry` (vertical)
  and `rz` (horizontal depth). That turned intended flat/attached bulge ellipsoids into tall/radially protruding
  spheroids that read as floating rounded parts under mountain shelves. Evaluator now uses `a=rx` (u),
  `c=rz` (v), `b=ry` (vertical half) and slopes from `p.b`; applies to both Mountains and Floating Islands (shared
  primitive code; floating island layout/probes still pass).
- **Post-build protrusion stabilization (`MountainsField.Builder.stabilizeProtrusions`, run for normal/anchor
  massifs and crags):** for original BLOB primitives with max horizontal radius >= `2.8*scale`, skip if embedded
  (`bottom <= baseTop+1.5`) or if the blob centre column is already connected to ground in the current prim/cut
  stack (`groundedColumn` via `PrimitiveSculpt.appendSpans`). Otherwise:
  - **Low floating blobs** (`bottom - baseTop <= 15*scale`): add a flared cone rock root from `baseTop-4` up into the
    blob (`topR >= 2.2*scale`, ~52% of min horizontal radius, bottomScale 1.45-1.70, slight top tilt) so rounded
    parts at the base reach the ground instead of hanging in air.
  - **Higher bulges**: never touch the ground; add two lower/inward bridging lobes (toward mountain centre at 32%/58%
    of radius, dropping to `cy-0.55*ry` and `cy-1.1*ry`, radii 0.84/0.72 scale) so they merge smoothly under the bulge
    into the mountain body (Flower-Cave-style blob blending).
  - **Low large DISC shelves** (`max(rx,rz)>=4*scale`, bottom 2.5..1.25*15*scale above ground): add a flared cone
    buttress under the outer rim (`offset 0.55*0.42*min(rx,rz)`, top radius >=2.2*scale) so low overhanging table
    shelves are visibly supported; high caps/shelves are left alone.
- **Verification:** `AnchorRadiusProbe` 8 seeds r400/r200 all 15/15; `AnchorFootprintPurity` 16/504/777 r400
  purity 1.000 (seed16 M center `(167.9,-89.5)` avail32.1 reach33.2 top131; seed777 top raised 182->194 with
  support/fit variant); `FloatingSizeProbe` r400 still shows 2-island clusters (main radius 8.6-15.1 across seeds);
  anchor smoke regenerated (mount1/floating/tundra checks pass; known 36/38 due ocean-routed plains2 probe point and
  benign flower cave plant). Temp renderers: `MountainsAnchorRender` (anchor mountain `mtn_anchor_new_zoom.png`),
  `MountainsVoxelRender` (natural massif `mtn_nat_new.png`) show grounded bases and blended bulges without floating
  blob parts.

## 21. Change history highlights (worldgen)

- `3c74027` initial Arch Desert biome/preset, analytic field, generator, palm feature, commands.
- `ebe975c`, `56a9709`, `9a4f356`, `7b1aa56`, `806dcb8`, `f8158a7`: iterative cup tiers, carving, connectivity,
  anisotropic carving, aprons + dense hills/knobs + hummocky relief.
- `8db041e` replaced carved cups with inverted `NetworkLayers` rock scaffold + keep-mask.
- `9a89160` added wave-based mountain potential, removed terracotta for sandstone strata.
- `8bbc655` enlarged scaffold wavelength/frequencies, removed medium additive and fine noise layers.
- `3b45b52` stretched mountain potential wave, added amplitude envelope, stronger foothills, proto-mountain
  sandstone hills on transition slopes.
- Added `Layered Plateau Desert` biome variation: independent preset/generator/field with unequal stepped terrace
  heights (3-5 levels, 6-16 block risers), nested noisy plateau shapes (different shape per level, lower contains
  upper), density-gated rare intermediate shelves, density-gated 1-2 block bench erosion using [0,1] noise, and
  periodic flat-bench pond network; documented in section 14 above. Later added near-top vertically elongated
  density-gated 3D erosion, worm-like rim-to-basin tunnels (one or more per inner terrace floor), and reused Arch Desert ordinary
  lowlands (dunes, simple hills/knobs, oases).
- Added shared hydrology (`RiverField`/`RiverCarver`), Redwoods and Tundra biomes, the organic climate-space combined
  world (`AllModBiomesBiomeSource`, `BiomeBorderField`, `CombinedTerrainHeight`, `CombinedSonariaChunkGenerator`),
  Swamp biome (shallow channel bog, crystals, caves/ramps, shoreline shelves), and finally the **Extinct Volcano**
  biome (`sonariaworld:extinct_volcano`): dark terraced cones with closed summit lava lakes, hollow domes with
  terraced mini-hills/ramps, pools/interior trees/stalactites/glow vents and slab-stepped exterior entrances,
  spires, narrow multi-peaked mini-ridges, cooled magma flow ridges and ponds; combined-world core-mask terrain/
  volcano-core+ridge chunk routing, river exclusion and cycle-safe biome features. Interior reworked to 3-4 block
  terraced mounds with half-slab ramp paths and 3x3 glowstone ceiling vents; ridges strengthened to 4-6 peak narrow
  walls with core masks/routing; deterministic surface decor (boulders, basalt stubs, magma/obsidian, dead bushes)
  added in volcano chunks and mixed border chunks; two extra fine biome-border noise octaves. Documented in section
  19 above; verified with analytic probes and dedicated-server standalone + combined block-assertion smoke tests.
- Added the lush **Plains** biome (`sonariaworld:plains`, 7th dynamic biome): gentle green meadow with internal
  low-frequency ruggedness family, primitive-sculpted rock formations (rounded columns, mushroom tables, blob
  arches, totem fins) with smooth-union interval merging, domain warp/lobe/noise deformation, oval windows and
  shallow cave pockets, sandy ponds/lakes, rock-spring waterfalls with contained top basin/fall/plunge pool, and
  round/umbrella `plains_tree` trees; combined integration adds `out[4]` Plains terrain weight, footprint chunk
  routing, border surface override and river protection. First-pass feedback fixes: removed random surface
  boulders/basalt stubs and bare stone ground fields (green/soil-only surface), thinned trees (count 2 +
  rarity_filter 2, removed redwood_bush), rebuilt rock springs as small rounded knolls instead of wide flat mesas,
  and added rare large mega massifs (colossal arches, giant mesas, rock towers). Next pass enriched normal and
  mega primitive compositions (many more randomly placed elements), added subtractive random bites
  (`randomBite`/`capBite`), spiral climbable shelves (`climbSteps`), and smoothed global river/lake banks
  (adaptive `RiverField` bank widths up to 30 blocks, lake relief rejection >26, unified `RiverCarver` low/high
  shore blending). Discoverability pass: `FORMATION_CELL=152` chance .55, `MEGA_CELL=360` chance .55 with
  multi-attempt centre placement, larger mega massifs, and `/sonaria worldgen plainsbig`. Documented in sections
  20, 20.1 and 20.2 above; verified by analytic probes, multi-angle `PlainsVoxelRender` checks and standalone +
  combined dedicated-server smoke tests.
- Added the **Mountains** biome (`sonariaworld:mountains`) built from shared `PrimitiveSculpt` primitives: leaning
  beveled/truncated cylinders, wide-base cones, lobed blobs, tilted shelf discs, outward ring loops, arches, balconies,
  oval windows/caves/bites, climb spirals, base skirts/cones, 4 massif archetypes + 3 crag archetypes, slope-aware
  snow/moss/rock top materials and 19 vanilla material ids. Combined integration adds `out[5]`, footprint chunk routing
  (after volcano ridge, before floating/plains), ocean-avoidance checks, border surface override and river protection;
  `/sonaria worldgen mountains`. Added the **Floating Islands** ocean biome (`sonariaworld:floating_islands`) with
  `ISLAND_CELL=176` clusters, satellites, tiny islets, plank bridges with fence/lantern lamp posts, ponds with 1-2 column
  waterfalls down to sea, hanging stalactites, cave pockets, 31 vanilla material ids, prismarine/coral reefs, ocean floor
  and sea water; dedicated continuous ocean weight (`floating` centre radius 0.42, special flat/blend margins, no Voronoi
  corner jumps), `CombinedTerrainHeight w[6]`, shared `applyCombinedOceanFill` for foreign coastal chunks, route priority
  after mountains, `floating_tree`/`floating_bush` placed features, hanging roots/shroomlights/seagrass/bridge-post decor,
  `/sonaria worldgen floating|reef`. Layout is now 9 sorted dynamic biomes (all previous combined shares/centres moved);
  verified by probes/renders and standalone mountains, standalone floating_islands and combined all_biomes dedicated-server
  smoke tests (all PROBE_OK); details in section 20.3 above.
- Layout/visual polish pass: custom 9-biome ring order puts Floating Islands next to Mountains and Arch (Plains no longer
  borders Mountains); continuous gap normalization for all terrain blend weights removes Voronoi-corner cliff bands;
  Mountains base made gentler with lush Plains-style forest_rock/tree/vegetation and gentler `mountains_tree` (count 2 /
  rarity 2); ocean weight switched to real-block coast distance (110-block uniform beach ramp) with boosted ramp, dry
  ocean-region columns use a beach/lush coastal-meadow palette + biome features, all ocean-region chunks route to the
  floating delegate and skip border surface override; island cluster chance/attempts/fallback small islets boosted near
  Mountains (near 175/366 vs far 59/172 sea cells); reefs made ~3x more common (cell 144 chance .36) as compact narrow
  coral/rock spires (max reach 14.2, no giant seabed mound) with a familiar stone/sandstone/prismarine/dark-prismarine +
  coral-cap palette (added material ids 31/32); smoke tests updated and all passing; details in section 20.4 above.
- Fixed-slot layout / narrow multi-sea / coast-smoothing pass: `BiomeBorderField` rewritten with a 16-slot fixed layout
  (existing biomes pinned, 5 reserved slots for future biomes), three separate narrower ocean sea centres (total 15.9%
  share split ~5.3% each), balanced shares ~10.5% per land biome; `STANDARD_GAP_NORM=0.58`; ocean weight now uses the
  continuous minimum signed climate margin over all other centres over `OCEAN_CLIMATE_MARGIN=0.12` (removed gradient
  division spikes that caused vertical water cliffs, water 7.0% globally); Mountains ocean-avoidance now checks only
  actual water columns, massif chance .84/10 attempts -> 32 combined massifs in 21x21 cells (was 9); combined islands
  reduced to 136 clusters in 61x61 cells (near-mountain 50.9% of sea cells vs 35.4% far); reefs `REEF_CELL=112`
  `REEF_CHANCE=.42` (178/122 peek in 61x61). Details in 20.5 above; all standalone/combined smoke tests passing.
- Floating-islands / land border fix: `BiomeBorderField.OCEAN_BIOME_MIN_WEIGHT=0.35` makes the dry outer sea Voronoi
  band belong to the nearest non-ocean land biome (floating biome now 9.3% vs 15.9%, water unchanged ~7.0%);
  `applyBorderSurfaceOverride` no longer skips floating chunks and dry floating-coast columns take the exact neighbour
  land palette (`CoastRepaintProbe`: 2,579/2,579 valid), with desert/volcanic fallback strata added in
  `FloatingIslandsField` (material ids 33-38, count 39); shared `RiverField` lakes/rivers now carve through
  floating-routed dry coast with sea/island column protection and neighbour bank style (river smoke at
  `(-1472,69,-1616)`); combined Mountains massif moved due accepted site shrink (new smoke coords in 20.6).
- Desert-water border smoothing: `ArchDesertField.planColumn` detects combined coastal columns via
  `borderGrid > 0 && FloatingIslandsField.combinedOceanWeight > 0` and disables `exposedRock` strata banding there,
  raises `sandCapDepth` to >=6, and `paleSandMaterial` drops its elevation bias on the coast (noise-only pale/red
  selection); `CoastalStrataProbe` 13,919/13,919 dry coastal columns have smooth SAND/RED_SAND top with 0 strata
  (inland strata preserved); combined smoke `border_arch_red_sand` at `(-2464,65,1088)` passes. Details in 20.7.
- Anchored circular world (`sonariaworld:anchors`, "Anchor World", ordered right after `all_biomes`): `AnchorLayout`
  fixed reference-map anchors with +/-10 block seed jitter, 9-layer ragged biome-border warp (4 broad + 5 fine) and
  9-layer ragged outer coast around configurable radius (now default diameter 600 / radius 300, min diameter 400 /
  radius 200, max diameter 10000, codec `radius` 200..5000, Create World "Customize" diameter slider via
  `WorldCreationUiStateMixin` + `AnchorPresetEditor`/`AnchorCustomizeScreen`); `AnchorBiomeSource`/
  `AnchorSonariaChunkGenerator`; feature sizes scale with radius (`AnchorLayout.featureScale`); new `sea` biome
  (reefs only, no floating islands; excluded from `all_biomes`); guaranteed anchored landmarks: 2 Plains mega rock
  complexes + dense highland big formations at the yellow "тут горы (plains)" zone, 1 Mountains massif near Floating
  ("Mountain с горой"), volcano cone, 1 small top-right Layered Plateau ("Desert Plato"), 3 Tundra ridges, floating
  cluster (small fallback islets), 2 Arch Desert lakes (oasis + "Ozero") and central river (`AnchorWaterPlan` +
  `AnchorFeatureCarver`); Plains split into meadow `plains`, dense-forest `plains_grove` and giant-rock
  `plains_highlands` sub-biomes (excluded from `all_biomes`, which stays 9 biomes). Tundra forced-ridge query margin
  `RIDGE_CELL+310=630` fixes the x=0 ridge slice in small-radius worlds. Default-radius-300 (20 checks) and custom
  radius200 (15 checks) dedicated-server smokes, offline radius probes 200..5000, and combined all_biomes smoke all
  PROBE_OK. Stronger wavy biome warp + anchor-only 1.30x bigger forced Mountains massif / Floating cluster (ramped from
  min radius 200), full details in 20.8-20.10.

### 20.22 Desert family rework: clean Desert, mixed general desert and giant Oasis landmark

- `ArchDesertField` now has a `Style` profile: `PLAIN` (clean dunes/strata, no small oases, no relief hills/knobs, no
  cup formations, no old oasis rock arches) and `MIXED` (dunes/strata + small oasis ponds + low sandstone hills/knobs;
  cups and old `OasisArch` rockwork removed everywhere; `oasisArchesNear` returns empty and `Formation` rocks return
  null). Old `ArchDesertField.Formation`/cup code is dead legacy. `ArchDesertChunkGenerator` builds `MIXED` by default
  and `PLAIN` for Anchor World's normal `arch_desert` desert (and Anchor Layered Plateau lowlands via
  `LayeredPlateauField`: `PLAIN` in Anchor World, `MIXED` otherwise). `ArchDesertChunkGenerator.buildBaseChunk` is the
  pure base terrain; `buildChunk` wraps it and delegates chunks overlapping an Oasis site to `OasisChunkGenerator` in
  MIXED worlds (standalone general desert preset `arch_desert` includes rare Oasis sites).
- New `OasisField` (pure Java) + `OasisChunkGenerator` (codec `sonariaworld:oasis`; optional `single_site` bool for the
  standalone presets). Sites: `SITE_CELL=640`, `SITE_CHANCE=0.30`, ~1.9x scale range 1.0..1.14 (reach ~70-88 blocks,
  top ~75-85 blocks above ground); combined sites accepted only inside `arch_desert` with `withinBorderClearance(
  influence+8)`, avoiding higher-priority landmark routes, ocean/sea water and shared-river/coast flooding. Anchor
  World has exactly ONE forced Oasis site: it reuses the old central desert lake-protect centre slot of
  `AnchorLayout` (so the whole climate layout, all other centres, anchor jitter, river and Ozero lake remain unchanged)
  with `FORCE_OASIS=128`, refined by `refineForcedCenter` and fitted with `scale=clamp((avail-4)/90, 0.36, 1.04)`
  (r400 seeds scale 0.54..0.68, purity 1.000; r600/r1000 ~0.84..1.04). The old central lake is no longer carved
  (`AnchorFeatureCarver` skips lake slot 0), and Anchor's normal desert biome is clean `PLAIN` (no random ponds/relief).
- Structure anatomy (all deterministic analytic primitives): six ring towers D/E/A/B/C/F around a pond basin (heights
  ~38-70 canonical; flared/expanding truncated-cone bodies + small orange peaks + bulges), 3-5 stacked walkable deck
  tables per multi-level tower (rounded-square pads with thick sides), 3 outer rock pillars with high hanging arch
  bridges at +28, 5 L1 ring bridges + 3 L2 bridges between towers, long blob-chain arch undersides, thick flared cone
  support columns, spiral stairs around the outside rim of A/B/D decks (0.5-1 block step pace), cut-out base arches,
  oval through-windows, clustered noise-eaten bite cuts, shelf belly discs, outer spires, spring pillar with waterfall
  shelf. Ponds are a 2-lobe noisy shape (waterY = groundY; depth 1..4; clay/sand bed), surrounded by a flat grassy
  meadow basin (`basinRadius=26*scale`), then a sandy plaza (`plazaRadius=62*scale`) with an entry path and smooth
  blend to dunes at `influenceRadius=max(reach+2.2s+8s, plaza+10s)`. `Pad`s (decks/bridges/stairs) are unioned outside
  `PrimitiveSculpt` cuts; stair pads get a guaranteed 3-block stairwell clearance cut through any shelf/deck above, so
  all 15 deck pads (12 tower + 3 outer pillar decks) are reachable from basin ground (offline `OasisProbe` 15/15 in
  standalone and anchor; floating rock components: 0-1 single block). A red/orange-dominant `structureStrata` palette
  (red/smooth/cut red sandstone + thin pale sandstone bands, red sand/orange peaks, moss/grass patches on low decks)
  keeps structure walls warm red/orange; all vanilla blocks, terracotta-free.
- Oasis artwork/decor is done analytically in `OasisChunkGenerator`: preserves base chunk outside the influence circle
  and rebuilds only columns inside (terrain+bassin/pond+waterfall+spans), `getBaseColumn` mirrors the same plan; decor
  adds shoreline sugar cane, pond lily pads, palms ringing the pond (6x6 cell grid) and on decks, short grass/fern/
  flowers on lush soil, hanging roots and sparse ochre froglight/shroomlight under overhangs; waterfall columns replace
  structure spans vertically from `waterY+1..fallTopY` with water (3x3-ish falling column through the shelf lip).
- `ArchDesertField` suppression: `OasisField.overlapsOasisInfluence` makes `MIXED` oasesNear skip small oasis basins
  and hill/knob relief whose footprint would touch any Oasis influence (via shared cached field, cycle-guarded), so the
  Oasis overlay never slices a mixed feature at its edge; water/relief inside the footprint simply vanishes. Combined
  routing: `CombinedSonariaChunkGenerator` adds `oasisDelegate`, cached `intersectsOasisRouteCached` (after plains
  route), routes footprint chunks to `OasisChunkGenerator`, protects Oasis columns from shared `RiverCarver`, skips
  Oasis columns in `applyBorderSurfaceOverride`. In Anchor World `oasisRoute` uses `routePath="oasis"`; in `all_biomes`
  the biome stays `arch_desert`. `OasisField` shared fields are keyed by seed+borderGrid+anchor layout state.
- Biomes/presets: new `sonariaworld:oasis` biome JSON (ore stage only, no surface feature conflicts) + lang
  "Desert Oasis", new standalone world preset `sonariaworld:oasis` (`single_site:true`, fixed oasis biome, site centre
  (8,8)), added to `normal.json` after `arch_desert`; `oasis` is filtered out of `AllModBiomesBiomeSource` (all_biomes
  stays 10 climate biomes). `AnchorBiomeSource` excludes `oasis` from the climate list but stores its holder and
  resolves it inside the arch climate region when `OasisField.anchorZoneContains(seed,x,z)` (zone radius reach+7s).
  `/sonaria worldgen oasis` teleports to the nearest giant Oasis landmark; `/sonaria worldgen arch` now targets a
  small mixed-desert oasis pond with Oasis fallback.
- Verified: `OasisProbe` standalone cell(-2,-1) 15/15 decks, anchor seed16 15/15 decks, max walking step 1; boundary
  probe 256 samples max height step 1; `OasisSmokeFind` standalone site (8,8) gy73, combined site cell(-13,-1)
  (-7875,-211) gy71 (biome arch_desert, no separate oasis biome), anchor site (142.9,48.4) gy71; dedicated-server
  smokes seed16 all PROBE_OK: standalone `sonariaworld:oasis` 7/7 (pond water, basin moss, tower solid, deck, waterfall
  top/mid, oasis biome), combined `all_biomes` 7/7, Anchor `anchors` 20/20 (Oasis 8 + grove/mountain/volcano/plateau/
  floating/lake2/river/outer sea/tundra1-3 regressions all pass, 0 errors/warnings). Temp probes: `OasisVoxelRender`,
  `OasisProbe`, `OasisFind`, `OasisAnchorCheck`, `OasisSmokeFind`, `OasisBoundaryProbe`, `OasisMatStats`.

### 20.23 Oasis overhead canopy, cross-center bridges and climbable outward ramp sails

- Fixed the empty sky above the central pond: added `Shell` (analytic curved rock sheet) to `OasisField`, with two
  modes: canopy sails with erosion holes (evaluated per column, merged before stairwell clearance cuts, materials use
  `KIND_SHELL` pale/mossy paving) and walkable ramp wings. Big canopy sail A-F at `y=ground+34*scale +
  4*scale*sin(pi t)`, half-width `14*scale`, thickness ~5 blocks, bow ±(4..7)*scale, 8 oval holes; secondary canopy
  along a random cross pair (D-C/D-B/E-C) at `+31*scale + 3.2*scale*sin`, width `10*scale`, 6 holes. Holes kept away
  from sail ends (t 0.22..0.78); a 4-neighbor + 2-step shell pruning filter removes tiny detached shell islands.
- Added two randomized diagonal cross-center bridges at `+28` (`D-C`, `D-B`, `E-C` candidates, 2 picked per site,
  wider deck `1.12x`) plus a high `+42` sky bridge `A -> F`; tower F raised to canonical height 52 and gets a new
  `+42` sky deck (`DeckInfo level 42`). Cross bridges use `buildOuterBridge` with pond/path-aware support placement
  (supports shifted away from `pondQ<1.32`/entry track, skipped if still unsafe) and the same blob arch + flared
  column construction.
- Added two climbable outward ramp wings (`Shell(ramp=true)`) from towers E and C (stair-free towers whose L2 decks
  connect via D-E / B-C high bridges): at L1 `+14` the sheet holds flat past the deck pad (`holdT=(padR+1.5s)/chord`)
  then descends gently (~0.30-0.35 slope, 16-20°) curving outward to ground at radius `76*scale`. Spiral stairs are
  now generated only on towers D, A, B **after all bridges exist**, choosing direction/start phase from up to 36
  candidates to avoid vertical collisions with bridge exits (`OasisProbe` reports `rampVisited=8/8`).
  `plazaRadius` increased `62*scale -> 84*scale` (flat floor under ramp ends); influence is
  `max(reach+2.2s+8s, plaza+10s)`, anchor fit scale `(avail-4)/95` (min `0.30`); anchor r400 purity stays 1.000.
- Tower cuts kept clear of tapered peaks (windows capped at 0.60/0.68 of height, clusters in lower 20-48%): large
  severed peak chunks (26 blocks) are gone, leaving only 0-4 single-block cut debris. All 16 decks (12 tower + 3 outer
  pillar + F sky deck) are reachable in standalone cell(-2,-1) and anchor seed16; seeds 16/12345/99/7 and several
  standalone cells checked: 16/16 decks, ramps 8/8 visited.
- Sky coverage (`OasisSkyProbe`, any overhead span at >= ground+20*scale within basin disk): standalone cell(-2,-1)
  72.8% covered (47.7% canopy shells), pond 82.6%; anchor seed16 61.1% (45.4% shells), pond 58.5%; combined site
  cell(-13,-1) ~70-80%, leaving large erosion openings for light/view. Dedicated-server smokes re-run after this pass,
  seed16: standalone `oasis` 7/7, combined `all_biomes` 7/7, Anchor `anchors` 20/20 PROBE_OK, 0 errors/warnings.
  Temp probes: `OasisSkyProbe` plus updated `OasisVoxelRender`/`OasisProbe`/`OasisSmokeFind`.

### 20.24 Oasis varied checkerboard canopy roofs and offset/distorted pillar rings

- Canopy roofs are now individually shaped instead of two near-identical sails: `Shell` takes `widthPower`
  (0.45..1.0 primary, 0.55..1.4 secondary), `widthSkew` (±0.20/0.22), `wingAmp` (0.10..0.38/0.05..0.38),
  `edgeAmp` (0.055..0.14/0.05..0.14), `edgeFreq` (2.2..4.2/2.0..4.2), randomized bow, base height, arch, crown,
  mid-width (12..17*scale / 8..12.5*scale), thickness and hole count (6..9 / 4..7). Both canopies and ramp wings keep
  large erosion openings for light/view.
- Roof checkerboard: `structureMaterial` gives `KIND_SHELL` a 2x2-block checkerboard paving on both faces: top
  alternates `SMOOTH_SANDSTONE` / `CUT_RED_SANDSTONE` (`(floorDiv(x,2)+floorDiv(z,2)) & 1`), underside alternates
  `SANDSTONE` / `RED_SANDSTONE`; shell interior keeps red/orange strata and shell edges remain readable.
- Ring decks (`DeckSpec.basePadR = deckR + 4.5*scale`) are now offset, elliptical-squircle rings built by
  `chooseRingPad` / `ringCovers`. For each deck the solver gathers required directions (all bridge exits at that
  height, staircase landing, ramp take-off) and samples an outer rim arc between them (or a full circle when
  connections surround the column). It searches 72 directions x aspect candidates (0.74..1.0, fallback toward more
  circular only when needed) and random squircle power (2.15..3.4), taking the largest offset (up to 0.62*pad radius)
  that still covers every required connection point: bridge/rim reach `trunkR*1.10+0.40*scale + max(1.2, 1.5*scale)`,
  stair landing `stairInner+1.0`. Free sides retract fully inside the column so some rings show no protrusion there,
  while every bridge/ramp/stair landing stays connected. Outer-pillar shelves use the same chooser. Rounded belly
  discs under rings follow the shifted pads.
- Spiral staircases moved outside the deck pad (`sr = maxPadR + halfL + 0.6*scale`, treads `halfW=2.4*scale`,
  `halfL=2.8*scale`) so stairwell headroom carves never bite through the inner walkable ring. Each stair deck gets a
  short radial landing connector pad (1.6*scale x 1.25*scale, thickness 3) from the inner ring to the top tread.
  Stair phasing now tests 480 candidates, rejects 2-3 block vertical conflicts with bridges (same/±1 block steps are
  allowed), and scores landings to sit near bridge exits with required angles clustered in a semicircle.
- Verified (`OasisProbe`) 16/16 decks reachable (12 tower + 3 outer pillar + F sky deck) and ramps 8/8 visited across
  8 anchor seeds (16/12345/99/7/1/42/777/5045795882071027972) and multiple standalone cells/scales; floating fragments
  reduced to 0-3 single-block bits (no large chunks). `OasisAnchorCheck` r400 purity 1.000 all seeds; `OasisSkyProbe`:
  standalone cell(-2,-1) 80.3% basin covered (51.5% shell), pond 83.3%; anchor seed16 67.0% (45.7% shell), pond 67.7%;
  combined cell(-13,-1) 73.8% (48.2% shell), pond 84.8%; 2 ramps, 4 shells, 20 bridge supports. Dedicated-server smokes
  re-run after regeneration of smoke coordinates: standalone `oasis` 7/7, combined `all_biomes` 7/7, Anchor `anchors`
  20/20 PROBE_OK, 0 errors/warnings. Temp probes: updated `OasisProbe` (bridge reachability debug) and
  `OasisSmokeFind` coordinates; `OasisVoxelRender` close-ups confirm checkerboard roofs and varied silhouettes.

### 20.25 Oasis chunk-seam fix (green intruding chunks) and organic non-straight rings/roofs

- Fixed chunk seams and unexpected grass inside the Oasis biome: `CombinedSonariaChunkGenerator` now tests
  `intersectsOasisRouteCached` **first** in both `buildTerrain` and `getBaseColumn` (before volcano/tundra/plateau/
  mountains/flower/ocean/plains routes), so every chunk touching an Oasis `influenceRadius` is always built by the
  Oasis delegate. Previously Anchor forced Oasis overlapped Anchor Plains highland cluster footprint circles (up to
  25 chunks stolen on seed42, 18 on seed7, 7 on seed12345, 1 Flower Cave chunk on seed16/42) causing hard chunk
  cuts and green Plains/Flower terrain inside Oasis.
- Feature-side avoidance: `PlainsField.overlapsHigherPriorityRoute` rejects anchor-world features overlapping
  `OasisField.combinedFeatureIntersects` (8-block margin), and `computeHighlandCluster` drops the whole cell when its
  bounding footprint (+12 margin) would touch Oasis influence (removes the cell(0,-1) highland cluster that had
  reach ~92-112 into Oasis on seeds 42/12345/7). `FlowerCaveField.overlapsHigherPriorityRoute` also checks Oasis in
  anchor worlds. Forced Flower Cave overlap was only a conservative reach corner with 0 flower structure spans and
  top shift <=1 block, so Oasis priority safely owns that chunk. Combined Oasis site acceptance final route/ocean
  checks now use full `site.influenceRadius` instead of `site.reach`. Offline `OasisRouteProbe` now finds 0 non-forced
  route overlaps across 8 anchor seeds and combined seed16.
- Less straight pillar rings: `Pad` supports two positive-biased radial lobes (ring pads use `lobeAmp 0.08..0.16`,
  `lobeAmp2 0.03..0.07`, frequencies 2..4 and 5..7, random phases). `ringCovers` still validates connectivity
  against the base squircle (lobes only add outward bulges and can never be the sole bridge contact), so seams stay
  walkable while outlines become lumpy/organic. Deck base radius `deckR + 4.1*scale`, aspect 0.72..0.98, squircle
  power reduced to 2.0..2.55; landing requirement is `basePadR - 0.25*scale` and landing connector enlarged to
  1.8*scale x 1.4*scale. Outer-pillar shelves share the same lobed chooser.
- Less straight canopy roofs: `Shell` gets a second width harmonic (`0.55*wingAmp*sin(4*pi*t + ...)`), stronger
  side-dependent three-harmonic edge wobble (`edgeAmp 0.12..0.22`, `edgeFreq 2.0..3.5` main / `1.9..3.5` secondary)
  and fewer, larger irregular lobed erosion holes (4..6 primary / 3..4 secondary, 3rd/5th harmonic rim wobble)
  replacing six-to-nine regular ovals. Checkerboard color paving stays unchanged.
- Verified (`OasisProbe`): 16/16 decks and 8/8 ramps across all 8 anchor seeds + standalone cell(-2,-1)/cell(0,0)/cell(0,-1)
  and combined cell(-13,-1); floating components 0-4 tiny single/double blocks (max size 3). `OasisAnchorCheck`
  purity 1.000 all seeds/radii. `OasisSkyProbe`: standalone 74.3% covered (54.9% shell), pond 87.6%; anchor seed16 71.3%
  (48.0% shell), pond 87.7%; combined 72.7% (56.7% shell), pond 91.5%. Smoked seed16 standalone `oasis` 7/7, combined
  `all_biomes` 7/7 and Anchor `anchors` 20/20 PROBE_OK with refreshed `OasisSmokeFind` deck coords; 0 errors/warnings.
  Renders `oasis_v10_top.png`, `oasis_v10_close_y35.png`, `oasis_v10_anchor_close.png`, `oasis_v10_anchor_top.png`.

### 20.26 Oasis canopy rebuild as smooth dome/saddle rock masses; checkerboard only on roof tops

- Replaced the flat `Shell` canopy sails ("stretched checker planes") with a new `Canopy` field built like Flower Cave's
  domes/saddles: a curved chain of 5-6 broad lobed ellipsoid domes (secondary pair 4-5) across each tower pair, 3-4
  (secondary 2-3) irregular side-lobe domes for a scalloped outline, and broad smooth saddle webs between consecutive
  domes. Domes use two radius harmonics + 2 noise octaves in polar lobe, curved top/bottom via sqrt(1-q^2), top/bottom
  noise bumps; canopy uses the same domain-warp field as the rock primitives so roofs merge smoothly with tower
  trunks. Canopy centres sit at gy+(_34.8..37.0)*scale with `ryTop 2.4..3.6*scale`, `ryBot 3.1..4.4*scale` and bottoms
  clamped >= gy+31*scale (clearance over +28*scale bridges). Explicit erosion holes are lobed vertical ellipsoid cuts
  (`3-5` primary / `2-3` secondary, `rx 2.5..4.5*scale`, `rz 2.9..5.1*scale`, `ry 6.5..8.9*scale`) with 3rd/5th
  harmonic rim wobble and noise, cutting clean openings through the roof thickness. Intervals are unioned with 2-block
  tolerance and carved by the holes per column. `Site.shells` now only contains the two walkable ramp wings.
- Checkerboard scope fixed: only `KIND_ROOF` (canopy) **top** blocks get the 2x2 `SMOOTH_SANDSTONE` /
  `CUT_RED_SANDSTONE` checker paving. Roof underside is natural mossy red/smooth sandstone + strata bands; roof
  interior is normal strata. Ramp shells (`KIND_SHELL`) use normal smooth sandstone/sandstone walkable paving with
  moss near ground and have **no** checkerboard. `OasisChunkGenerator` ceiling lights/hanging roots include `KIND_ROOF`.
- Verified (`OasisProbe`): 16/16 decks and 8/8 ramps across all 8 anchor seeds + standalone/combined cells; floating
  fragments 0-4 tiny blocks (max size 3). `OasisSkyProbe` (total overhead / roof-kind / pond): standalone basin 67.6%
  covered (roof 40.0%), pond 89.5%; anchor 75.5% (roof 45.0%), pond 86.9%; combined 71.3% (roof 44.1%), pond 80.4%;
  2 ramps, 2 ramp shells, 20-22 supports. `OasisAnchorCheck` purity 1.000; dedicated-server smokes seed16 standalone
  `oasis` 7/7, combined `all_biomes` 7/7, Anchor `anchors` 20/20 PROBE_OK, 0 errors/warnings (refreshed deck coords
  standalone (36,87,-21), anchor (166,78,36), combined (-7827,86,-241)). Renders `oasis_v11_top.png`,
  `oasis_v11_close_y35.png`, `oasis_v11_anchor_close.png`, `oasis_v11_low.png`.

### 20.27 Oasis smooth SDF geometry, terraced ground, +30% vertical scale, no checkerboard/grass

- Added `OasisSdf` (pure Java smooth signed-distance field: `ELLIPSOID`/`CAPSULE`/`FRUSTUM` shapes,
  polynomial `smin`/`smax`, domain warp, low 3D noise `noiseAmp=0.22`, per-column Y scan into vertical spans).
  `SiteBuilder` converts every tower/root/arch/support/spring/outer-spire `PrimitiveSculpt` primitive and every
  `Cut` plus the canopy `Canopy.Dome`/`Saddle`/`Hole` shapes into one shared SDF (`site.canopy=null`; no separate
  planar shell roof layer or checkerboard). Pads/ramp `Shell`s fuse after SDF; headroom is carved above the active
  walk/stair pad top while tower/support `structuralCore` stays solid, and descending ramp corridors win over
  overhanging deck pad slices. SDF rock blends towers, arches, bridges, domes and saddles into organic continuous
  masses instead of stacked primitives.
- Vertical scale `V_SCALE=1.30`: canonical deck levels `LV1=18`, `LV2=36`, `LV3=55`; tower heights, decks, outer
  pillars, sky deck, bridges, canopies, spring pillar/waterfall shelf, outer spires and arch thickness all scale up
  ~30%, removing cramped gaps. Per-tower `deckShift {0,3,1,4,-1,2}` and inclined/arched `bridgeTopAt`
  (`smoothstep(u) + archH*sin^2(pi*u)`) make tower-to-tower/outer spans sloped instead of level; endpoint holds
  (`bridgeHold = trunkRadius*1.10+2.2*scale`, outer cap 0.32, combined cap 0.54) keep bridge exits flat at deck
  level inside the trunk, and outer-pillar bridges land on the ring-rim point facing the tower (`ringCovers`
  guaranteed) instead of the pillar axis.
- Ground is no longer a flat disc: `localGroundTop` creates broad smooth undulating terraces/shelves out from the
  flat/damp pond basin (noise lift, tapered at plaza edge), ramp wings end at local ground height. Materials are
  natural sandstone strata/paving only: **no checkerboard anywhere** (removed from decks/ramps/roofs); no grass,
  podzol, coarse/rooted dirt or grass_block in plaza/basin/path (`GRASS`/`PODZOL`/`COARSE_DIRT`/`ROOTED_DIRT` removed
  from placement), `OasisChunkGenerator` no longer places grass/ferns/flowers (`groundPlant` removed), and
  `CombinedSonariaChunkGenerator.applyBorderSurfaceOverride` returns null for `oasis` chunks so border columns keep
  Oasis dry surfaces. Moss only in the wet pond rim, palms around pond/decks, sugar cane only on the shoreline.
- Verified `OasisProbe`: 8 anchor seeds (16/12345/99/7/1/42/777/5045795882071027972) all 16/16 decks, ramps 7-8/8
  sampled (all present visited), 16/16 standalone cell(-2,-1) and combined cell(-13,-1); floating fragments 0 in
  standalone/combined, anchors 0-5 blocks max size 4 (most seeds 0). `OasisAnchorCheck` purity 1.000 all seeds/radii;
  `OasisBoundaryProbe` 256 samples 1 height step >1 max 2. Dedicated-server smokes seed16 standalone `oasis` 7/7,
  combined `all_biomes` 7/7, Anchor `anchors` 19/19 PROBE_OK, 0 errors/warnings: standalone pond (7,73,7), moss
  (-6,73,-7), tower (31,75,32), deck (38,91,-19), fall (10,92/82,14); combined pond (-7876,71,-211), moss
  (-7896,71,-212), tower (-7858,73,-179), deck (-7826,91,-240), fall (-7875,92/82,-204); anchor pond (142,71,48),
  moss (150,71,52), tower (149,73,63), deck (164,80,35), fall (143,80/76,52). Renders `oasis_v14_anchor_close.png`,
  `oasis_v14_close_y35.png`, `oasis_v14_top.png`, `oasis_v14_low.png`.

### 20.28 Oasis natural dune ground (no circular lift) and denser oasis vegetation/decor

- Removed the visible circular height ring: `localGroundTop` no longer builds radial lifted terraces/shelves. Inside the
  pond basin core (`dist <= 0.90*basinR`) ground stays at `groundY`; outward it blends into the natural
  `ArchDesertField.baseHeight` plus a small dune undulation `(0.55+0.45*scale)*(0.55*n1+0.30*n2+0.15*n3)` over a wide
  noisy band (`basinR*0.90 .. basinR*1.75+7+4*n2`) with subtle non-negative damp rim bumps. A low-side shore hold
  keeps the pond rim at/above water level and fades organically outward. `planColumn` uses a noise-perturbed plaza
  footprint radius `plazaRadius*(1.02+0.085*edgeN)` (3 octaves) instead of a perfect circle for terrain blend, plaza
  materials and vegetation checks, so the oasis edge merges into the surrounding dunes.
- Because terrain now follows lower natural dunes, all ground-rooted SDF rock primitives (tower trunks/root swells,
  outer pillars, bridge supports, outer spires, spring pillar) start at `gy - max(10, 16*scale)` instead of
  `gy - 4*scale`; they extend down into the natural terrain so no pillar/whole structure floats. `OasisProbe` was
  updated to include blocks below `groundY-2` in its grid for accurate grounding checks.
- Much denser, still logical oasis vegetation and decor in `OasisChunkGenerator`: basin rim palms one candidate per
  4x4 cell (q>=1.04, 50% pass), damp-basin azalea/flowering-azalea leaf bushes per 4x4 cell (q>=1.08, 42%) plus moss
  carpets on 22% of moss columns; plaza has scattered palms per 8x8 cell (26%, q>=1.25), bush blobs per 6x6 cell
  (22%, q>=1.35), sparse dead bushes (0.3% dry columns); shoreline sugar cane widened (q 1.0..1.40, 50% where a pond
  neighbour exists); lily pads 11% of open water columns; seagrass 16% on pond beds with depth >=2; hanging roots
  16% and shelf lights 2.5% under overhangs; one palm per large deck kept. Leaves use persistent
  `AZALEA_LEAVES`/`FLOWERING_AZALEA_LEAVES` (45/55 by cell hash) and bushes are 1-3 block domes; still no
  grass/podzol/flowers anywhere.
- Verified (`OasisProbe`): 8 anchor seeds 16/16 decks, ramps 7-8/8 visited, floating 0 except 2 seeds with tiny
  2-4 block bits; standalone cell(-2,-1) and combined cell(-13,-1) 16/16 decks, 8/8 ramps, 0 floating.
  `OasisBoundaryProbe` 256 samples, 1 step>1 max 2; `OasisAnchorCheck` purity 1.000 all seeds. Dedicated-server
  smokes seed16: standalone `oasis` 16/16 PROBE_OK including new checks for pond palm (-7,74,10), wet bush
  (-10,74,22), plaza palm (-42,79,-38), plaza bush (-70,81,6), lily pad (6,74,8), seagrass (5,70,10), moss carpet
  (-8,74,-7), sugar cane (6,74,-6), dead bush (-59,80,-25); combined `all_biomes` 7/7; Anchor `anchors` 19/19;
  0 errors/warnings. Renders `oasis_v15_anchor_wide.png`, `oasis_v15_wide_y35.png`, `oasis_v15_top.png`.
