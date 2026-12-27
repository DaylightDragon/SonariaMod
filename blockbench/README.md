# Blockbench source models

Put editable Blockbench projects here as `<species>.bbmodel` (for example `lissiceous.bbmodel`).

## Hitbox marker cubes

Create hidden cubes inside the bone/group they should follow. Supported prefixes:

- `hb_<id>` or `bh_<id>` — HURT hitbox.
- `atk_<id>` — ATTACK hitbox.

The parent group name is used as the runtime `bone` (e.g. `Torso`, `Head`).

At build time (`processResources`):

1. `blockbench/<species>.bbmodel` is read and all marker cubes are extracted into the runtime
   `data/sonariaworld/creatures/<species>.json` copy (`hitboxes` array:
   `id`, `bone`, `origin`, `size`, `rotation`, optional `pivot`, `kind`).
2. The matching marker cubes are removed from the exported `*.geo.json` copy that GeckoLib loads,
   so they never render as visible model parts.

Base species settings (model/animation paths, default/walk/attack animation names, dimensions) stay in
`src/main/resources/data/sonariaworld/creatures/<species>.json`. If the species JSON has
`"attack_animation": "attack.bite"`, extracted ATTACK hitboxes get that animation and default
`damage = 8.0`, `active_from = 0.15`, `active_to = 0.45`; an existing hitbox with the same `id` keeps its
custom damage/active window values.

So when updating a species, replace the exported `.geo.json`, animation JSON, texture and the
`blockbench/<species>.bbmodel`; hitboxes will be transferred automatically on the next build.
