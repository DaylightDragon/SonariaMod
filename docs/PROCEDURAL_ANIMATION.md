# Procedural creature animation layer

Overlay on top of normal Bedrock/GeckoLib clips (`idle`, `walk`, `attack`, ...) for creature models.
It gives every creature a smooth lateral body bend during TANK steering and a clamped, smoothed head
look-at driven by the player's camera. No baked bend/look clips in Blockbench and no per-species numbers
or bone lists are required: the rig is derived automatically from the model's rest skeleton and cube
bounds. The exact same bone rotation deltas are applied to the client render and to the server
`SkeletonPose`, so bone-attached hitboxes stay aligned with the visible pose.

## Files

| Area | File |
| --- | --- |
| Automatic rig + rotation fields | `common/creature/pose/ProceduralRig.java` |
| Shared pose state / input / smoothing | `common/creature/pose/ProceduralPoseState.java`, `ProceduralPoseInput.java`, `ProceduralPoseController.java` |
| Model cube bounds (AABB) | `common/core/animation/GeoModel.java` (`geometryMin/Max`, `readGeometryBounds`) |
| Server hitbox pose + runtime | `common/core/animation/SkeletonPose.java` (additive rotation overload), `common/creature/CreatureRuntime.java` |
| Server input derivation + sync | `common/creature/CreatureRuntimeManager.java` (`poseInputFor`, `syncSecondaryPose`) |
| Network payload | `common/network/payload/SecondaryPosePayload.java`, registered in `neoforge/network/NeoForgeNetwork.java` |
| Client mirror + interpolation | `client/ClientSecondaryPoseService.java`, `client/mixin/LivingEntityRendererMixin.java` |
| Client GeckoLib render hook | `client/render/CreatureEntityRenderer.java` (base class of species renderers) |

## Automatic rig (`ProceduralRig`)

All math is in model space (blocks): forward = `-Z`, creature right = `+X`, up = `+Y`.
For every bone with cubes, `GeoModel` stores the approximate rest AABB of its cubes (pixels / 16,
X mirrored like pivots; cube rotations/inflates are ignored because this is only used for rig analysis).

1. **Torso anchor**: the lowest common ancestor of the head-most and tail-most mesh-bearing bones
   (the torso in ordinary rigs). If that hub has no cubes of its own, the mesh-bearing descendant
   closest to the head-tail midpoint is used instead. Fallback: bounds centre.
2. **Head assembly**: starting at the head-most mesh bone, walk up through mesh-bearing ancestors in
   the front quarter that have at least two mesh-bearing direct children (a skull with jaw/eyes/crests).
   The head assembly root and all its descendants share `s = +1`, so the whole head turns rigidly
   (no shear between skull, jaw and eyes). If the heuristic cannot guess correctly, set optional
   `"head_bone": "<bone name>"` in `data/sonariaworld/creatures/<id>.json` to force the head assembly
   root explicitly (unknown names log `(override '...' not found, auto)` in `debugSummary` and fall
   back to automatic detection). Current species set it explicitly (`olatua` -> `head`,
   `lissiceous` -> `Head`).
3. **Longitudinal coordinate `s`**: anchor is `0`, the head-assembly root's mesh centre is `+1`,
   the tail-most mesh centre is `-1`, normalised separately front/tail so a long asymmetric tail
   still reaches full bend strength.
4. **Pivot sanity**: a bone is excluded if its rest pivot is farther than `0.45 * pivotScale` from
   its own mesh centre (or, for cube-less joints, from its subtree mesh centre), where
   `pivotScale = max(frontExtent, min(tailExtent, 2 * frontExtent))` (catches stray cubes and broken
   pivots like a tail bone pivoting at the model origin without being fooled by a very long tail).
   Excluded bones inherit their parent's rotation (no local delta) and their children compensate.
   **Meshless chain joints**: a cube-less bone that is a descendant of the torso anchor with a valid
   pivot and mesh descendants (e.g. `lissiceous` `Neck`) is animated too, using its pivot Z as `s`;
   it is evaluated in topological order before its children, so its partial rotation carries the
   neck/head pivots with it and reduces gaps between body and head. Broken-pivot helpers such as
   `NeckLower` remain excluded and now inherit `Neck`'s partial rotation.
   **Explicit root list**: `data/sonariaworld/creatures/<id>.json` can list temporary explicit roots
   via `"head_neck_roots": ["..."]` (current: `lissiceous` -> `Neck`, `olatua` -> `neck_start`). Those
   roots are always eligible for the hierarchy-ordered field (even cube-less ones or outside the
   anchor-descendant rule); future models are expected to expose proper names so this list can be
   removed and detection can rely on names instead.
5. **Field -> local delta**: every modifier computes a desired global/model-space rotation `F(s)`
   for the bone. The local delta relative to the parent's field orientation is conjugated by the
   parent's rest-world rotation and converted to raw Bedrock/GeckoLib rotation-channel degrees
   (`X/Y` negated, `Z` positive). The server uses these degrees as additive clip rotation channels;
   GeckoLib snapshots store radians, so `CreatureEntityRenderer` converts with the same X/Y negation.
6. **Limbs stay rigid**: mesh branches hanging below the body anchor and laterally offset from the
   spine (detected automatically, e.g. `FrontLeftUpperBone->Torso`, `BackLeft/BackRight->EndBody` for
   `lissiceous`, `leg_*->front/center` for `olatua`) are not twisted by the field. Their top limb bone
   is attached to the nearest non-limb trunk bone's full bend transform (rotation + pivot movement)
   via additive rotation degrees and additive position pixels (`PoseDeltas.translations`); all limb
   descendants receive no local delta, so the whole leg moves rigidly with the body segment it sits on.

Current fields in `ProceduralRig.computeFieldRotation`:

- **Steer bend**: signed region weight `ProceduralPoseController.steerWeight(s)` sampled once per
  bone from the editable control curve `STEER_WEIGHT_CURVE` (`{s, weight}` pairs from `s=-1` tail
  tip through `s=0` torso anchor to `s=+1` head end, smoothly interpolated between points).
  `steerYaw = -steer * MAX_STEER_BEND_DEGREES * steerWeight(s)`; `steer > 0` bends the whole body
  to the creature's right (tail and head ends move to the same side, forming a C arc) with the
  torso anchor staying straight. Uses yaw only.
- **Head look**: `lookWeight` is `1` on the head assembly and `smoothstep(LOOK_START, 1.0, s)` on
  the rest of the front body (so the neck follows partially while torso/tail stay put). Yaw and
  pitch (camera X rotation: positive = look down) are applied as
  `Ry(steerYaw + lookYaw) * Rx(lookPitch)`. While steering, the controller suppresses camera yaw
  look-at (`STEER_LOOK_YAW_SUPPRESSION`) so it cannot cancel the body bend; look pitch stays active.

Reference rigs (seed for regressions): `lissiceous` anchor = Torso, head assembly = Head,
front = 0.74, tail = 4.67; `olatua` anchor = center, head assembly = head, front = 1.28, tail = 1.25.
`ProceduralRig.debugSummary()` prints anchor, head root, extents, excluded bones and every included
bone's `s` value.

## Limits and smoothing (`ProceduralPoseController`)

Global tuning constants in `ProceduralPoseController` (edit only here for creature-wide feel):

- `MAX_STEER_BEND_DEGREES = 30` (bend at `steerWeight = 1` and steer input `1`)
- `STEER_FULL_TURN_SPEED_DEG_PER_SEC = 120` (body turn speed where turn-rate steer reaches input `1`;
  120 deg/s = default 6 deg/tick), `MAX_STEER_INPUT = 4.0` (steer input cap; default max bend is
  `30 * 4 = 120°` at 480+ deg/s; 20 deg/tick = 400 deg/s gives steer ~3.33 -> ~100° during a
  sustained turn, raise/lower to taste)
- `STEER_WEIGHT_CURVE = { -1.00,-1.00, -0.70,-0.78, -0.40,-0.58, -0.32,-0.48, -0.26,-0.42, -0.19,-0.34, -0.11,-0.24, 0.00,0.00, 0.45,0.30, 0.70,0.68, 1.00,1.00 }`
  — signed weights by body region from tail tip (`-1`) to head (`+1`); change any pair to make that
  region bend more/less. Trunk bones sit close to `s=0` in a long-tailed creature, so the curve boosts
  them near the middle: for `lissiceous` at steer `1` (30°) the head end is `30°`, neck ~`19°`, middle
  body ~`7°`, end body ~`10°`, pre-tail ~`13°`, tail root ~`14°`, mid tail ~`19°`, tail tip `30°`;
  at steer `3.33` (~100°) all of those scale ×3.33. Add intermediate points freely, keep `s` sorted.
- `LOOK_START = 0.30` (neck look blend start), `MAX_LOOK_YAW_DEGREES = 65`,
  `MAX_LOOK_PITCH_DEGREES = 40`
- `STEER_LOOK_YAW_SUPPRESSION = 1.0`, `STEER_LOOK_SUPPRESS_FULL = 0.25` (steer magnitude at which
  yaw look-at is fully hidden)
- `STEER_IN_RATE = 12.0`, `STEER_RETURN_RATE = 5.0` (1/s)
- `LOOK_IN_RATE = 9.0`, `LOOK_RETURN_RATE = 5.0` (1/s)

`ProceduralPoseState` holds the smoothed values in degrees/`[-1..1]`; `ProceduralPoseInput` holds raw
targets. `tick` clamps the targets, suppresses yaw look-at while steering, uses the faster rate while
building up and the slower rate while returning or crossing zero, and snaps to the target inside
`1e-4` so an idle creature settles to exactly `ZERO`.

## Inputs (`CreatureRuntimeManager.poseInputFor`)

Derived on the server from already-synchronized player state (no extra input packet):

- `lookYaw = wrapDegrees(cameraYaw - bodyYaw)`, `lookPitch = player.getXRot()` (clamped by controller).
  In `UNCHANGED` / `FALLBACK` the body yaw equals the camera yaw, so yaw look is zero there while pitch
  look still works; in `TANK` / `HYBRID` the body yaw is independent, so the head tracks the camera.
- `steer` is only non-zero in `TANK`, scaled by `clamp(horizontalSpeed / 0.8, 0, 1)`, and picks the
  stronger of two signals (both positive = bend right):
  - lateral movement input relative to the camera from `ServerPlayer.getLastClientInput()`, using the
    same target convention as `TankMovementController`: `-sin(atan2(left, forward))` (D -> `+1`,
    A -> `-1`, W+D -> `+0.707`, W/S only -> `0`), so holding sideways gives a persistent bend;
  - actual body angular speed `wrapDegrees(bodyYaw - previousBodyYaw) / dt / STEER_FULL_TURN_SPEED_DEG_PER_SEC`,
    not normalised to the creature's own turn stat and not clamped here (controller clamps to
    `[-MAX_STEER_INPUT, MAX_STEER_INPUT]`), so holding W and turning the camera bends the body into
    the turn and higher `turn_speed` (including profile overrides) gives a stronger bend:
    6 deg/tick -> 30°, 12 deg/tick -> 60°, 20 deg/tick -> ~100° in a sustained turn, capped at 120°.
- Mobs currently pass `ProceduralPoseInput.ZERO` (future AI can supply look targets here).

## Sync and rendering

- `CreatureRuntime` keeps the smoothed pose and recomputed per-bone deltas on the server, passes
  rotations + translations (`PoseDeltas`) to `SkeletonPose.evaluate(...)` and rebuilds hitboxes from
  that pose.
- `CreatureRuntimeManager.syncSecondaryPose` broadcasts `SecondaryPosePayload(entityId, steer, lookYaw, lookPitch)`
  to tracking players and self when the pose changed, on first tick, and once per second while held
  non-zero (so late observers catch up). `lastSyncedSecondaryPose` avoids resending stable zero poses.
- `ClientSecondaryPoseService` stores a target per entity id and linearly interpolates over 50 ms
  (one server tick) from the sample at arrival.
- `LivingEntityRendererMixin` attaches the pose to the dummy morph render state via
  `RENDER_POSE_TICKET`; `CreatureEntityRenderer.adjustModelBonesForRender` adds the deltas to GeckoLib
  `BoneSnapshots` (called by GeckoLib after `applyAnimationControllers` and before drawing):
  rotation degrees -> radians with X/Y negation, position pixels added directly to snapshot translate.
- When a player unmorphs, `NeoForgeNetwork.handleMorphSync` removes the client entry; a world change
  clears the cache in `ClientEvents`.

New species only need a `CreatureDefinition` model with sensible rigid bone segments/pivots and normal
clips; their renderer must extend `CreatureEntityRenderer<SpeciesEntity>` so the pose hook is used.

## Adding a new modifier (flight bank/pitch, IK, tail lag, ...)

1. Add target component(s) to `ProceduralPoseInput`, clamped/smoothed value(s) to `ProceduralPoseState`
   (and its `lerp`/`isZero`), and rate/clamp constants to `ProceduralPoseController`.
2. Extend `SecondaryPosePayload` fields and `STREAM_CODEC` (keep server/client in sync) and
   `NeoForgeNetwork.handleSecondaryPose` (the payload exposes `state()`).
3. Feed the target in `CreatureRuntimeManager` (player input or per-entity logic).
4. Compose the field in `ProceduralRig.computeFieldRotation` (or split into per-modifier helper methods
   returning quaternions and multiply them in a documented order). Remember the head assembly shares
   `s = 1`, and a field is a model-space rotation for the bone, not a local offset.
5. Because the server `SkeletonPose` and client `BoneSnapshots` both consume the computed deltas,
   hitboxes follow automatically; no extra hitbox code is needed.
