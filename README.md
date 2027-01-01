# SonariaWorld

NeoForge 26.4 mod for creature morphs, movement modes, procedural creature animation, world generation and future persistent creature/player progression.

## Player identity (`PlayerId`)

All player-scoped server data (profiles, sessions, morph/movement state, spawn points, debug subscriptions and future persistence) is keyed by the abstract `PlayerId` (`common/player/PlayerId.java`), never directly by raw `UUID` or raw player name.

`PlayerId.of(player)` resolves the canonical ID automatically from the server's `online-mode` setting:

- `online-mode=true` (`MinecraftServer.usesAuthentication()`): canonical account UUID string, e.g. `550e8400-e29b-41d4-a716-446655440000`.
- `online-mode=false`: lowercased player name from the game profile, e.g. `steve`. Minecraft player names are case-insensitive, so lowercasing keeps offline identities stable even if name capitalization differs.

Rules for new code:

- Use `PlayerId.of(player)` for server-side maps and persistence keys, e.g. `Map<PlayerId, ...>`.
- Do not call `player.getUUID()` or `getGameProfile().getName()` directly as a storage key.
- Client-only runtime maps that are keyed by network entity IDs (`player.getId()`) are not player identity and stay `int`.
- Server-scoped data on the client should receive the canonical `PlayerId` from the server when network synchronization is added; client-only code without a server falls back to the account UUID.

## Sync foundation (`common/sync`)

Data-agnostic skeleton for symmetric client/server progress replication; concrete profile/creature payload formats are deliberately not defined yet.

- **`ReplicaId`** — random UUID v4 generated once per storage instance and persisted in metadata; identifies the storage replica, not a player. `FileSyncStorage` holds a process lock and never derives it from player names or paths.
- **`VersionVector`** — immutable map `ReplicaId -> long counter` per record; writers only advance their own entry. Provides temporal ordering and the required `Relation`: `OLDER`/`NEWER`/`EQUAL`/`CONCURRENT`. `updatedAt` is metadata only. Counters are 64-bit `long`; no history grows with edits.
- **`RecordKey` / `SyncRecord` / `RecordSummary` / `SyncManifest`** — key is `(type, id)` chosen by future feature code; payload is opaque `byte[]`; envelope adds version vector, timestamp, SHA-256 content hash, tombstone flag. `RecordSummary`/`SyncManifest` are metadata-only snapshots for handshakes and diff planning.
- **`SyncStorage`** — pluggable durable backend. `FileSyncStorage` stores each envelope as a JSON file with opaque base64 payload under `records/`, keeps `meta.json` (`replicaId`, `lastSequence`), quarantines corrupt files in `corrupt/`, and archives replaced/conflicting versions in `backups/` and `conflicts/`. `InMemorySyncStorage` is for tests/cache reference.
- **`SyncEngine`** — symmetric replica engine: `recordLocal`/`deleteLocal`, dirty tracking and `acknowledge`, `planSync(remoteManifest)` (returns `toSend` records and `toRequest` keys), `applyRemote(record)` with causal compare, validation and conflict handling.
- **Hooks** — `RecordValidator` for feature-specific schema/domain checks (including rejecting empty resets; the engine also checks hash/version/size and rejects empty live payloads by default); `ConflictResolver` (`KEEP_LOCAL`/`ACCEPT_REMOTE`/`DEFER`, default deterministic `lastUpdatedWins`) always archives both branches before deciding. Tombstones prevent stale copies resurrecting deleted records.
- **Not wired yet** — Minecraft network transport, 20-second push scheduler, login handshake, pre-disconnect flush screen and concrete profile/creature codecs will use the above API; payload bytes are written by future data modules, not by the sync layer.

```java
try (SyncEngine engine = SyncEngine.builder(new FileSyncStorage(storeDir))
        .validator(myValidator)
        .conflictResolver(ConflictResolver.lastUpdatedWins())
        .build()) {
    SyncRecord local = engine.recordLocal(new RecordKey("creature_core", uuid), encodedBytes);
    SyncPlan plan = engine.planSync(remoteManifest);
    ApplyResult result = engine.applyRemote(incomingRecord);
    engine.acknowledge(local.key(), local.version());
}
```

## Front-end flow (lobby menu)

Every join enters a server-gated front-end (`SessionFlowService`):

- **Staging before login packets**: `PlayerListMixin` injects at the HEAD of `PlayerList.placeNewPlayer` and moves the `ServerPlayer` high above the world spawn, flying/invulnerable, before the login packet/chunks are sent. The client renders an opaque full-screen menu, stops world/music sounds each tick (`ClientSessionFlowManager`) and hides the staged world. On logout/server stop the original position and abilities are restored before player data is saved.
- **Setup placeholder**: first join to a local world (singleplayer owner) or to any unconfigured server where the player has operator permission shows `SetupPlaceholderScreen` (`WorldSetupState`, `<world>/sonariaworld/setup.json`). It is one placeholder step in a future multi-screen sequence; `CONTINUE` saves `setupVersion = 1` and moves on.
- **Main menu every join**: after setup (or directly if setup is not required) `MainMenuScreen` is shown. It contains the first creature slot (`SLOT 01`), `CREATE LISSICEOUS` (real storage record, no species picker yet), `REMOVE INSTANCE` (two-click confirm, tombstone), green `START` (also `Enter`) and `DISCONNECT`. The menu is mostly client-owned styling/input; the server only stages the player, stores/validates real records and returns the session phase + slot summary via `SessionFlowPayload`.
- **Real creature storage**: `CreatureInstanceStore` wraps the data-agnostic `common/sync` engine over `FileSyncStorage` in `<world>/sonariaworld/sync/`. Records are `creature_core/<uuid>` JSON envelopes (`CreatureRecordCodec`, schema v1, species `lissiceous`, owner `PlayerId`, placeholder vitals/appearance, per-world locations) validated by `CreatureRecordValidator`. Create/remove/location updates are real `SyncEngine` writes/tombstones and survive restart.
- **Start/return position**: `START` restores normal abilities and teleports to the first creature's saved location for the current dimension; if absent/invalid it picks a random safe point within 100 blocks of the world spawn and stores it on the creature. Entering the lobby from gameplay (`M` keybind, default `KEY_M`, or `/sonaria menu`) first saves the current player position into slot 01; on logout while playing the location is also saved. Spawning from the lobby automatically switches the client camera to `THIRD_PERSON_BACK`.
- **Visual style**: free-floating Creatures-of-Sonaria-style card UI (`client/menu/MenuTheme`, `MenuBackdrop`, `SetupPlaceholderScreen`, `MainMenuScreen`), no covering main window: the gradient backdrop stays visible across the screen. Top-left `SONARIA / LOBBY` wordmark with hard shadow; top-right small `MC 26.4` chip and compact `x` close button. Left translucent slate sidebar (`CREATURES 0/1` header, green `Create Creature` primary button or disabled `Slot Full`, selected slot row with green stripe/species/short ID). Center showcase card for the creature: centered species title, gold `STARTER` badge, ID/created/status rows, slim `VITAL`/`STAMINA` bars, green `Play` and red `Remove` (with `Confirm` armed state) buttons; empty card when no creature exists. Detached centered status chip near the bottom edge. Setup screen uses the same style: top bar, one compact centered card with `FIRST-RUN SETUP`, title, wrapped note and metadata strip, plus a detached green `Continue` button below. Cards have translucent dark-slate fills, 2px dark outline with chamfered corners and a single subtle top highlight; buttons use restrained green/red/slate gradients. No model image/preview yet.
- **Not done yet**: server-side settings to disable/change the lobby flow, multiple creature slots, real morph/skin/palette/vitals integration and actual setup option pages.

## Development

- Target loader: NeoForge 26.4 (Stonecutter `26.4-neoforge` branch `stonecutter`).
- Quick compile: `.\gradlew.bat :26.4-neoforge:compileJava -x createMinecraftArtifacts --console=plain --no-daemon`
- Dev client: `.\gradlew.bat :26.4-neoforge:runClient`
- Second dev client: `.\gradlew.bat :26.4-neoforge:runClient2`
- Both dev clients: `.\gradlew.bat :26.4-neoforge:runBothClients`

## Useful links

- [Stonecutter beginner's guide](https://stonecutter.kikugie.dev/wiki/start/): *spoiler: you* ***need*** *to understand how it works!*
- [Fabric Discord server](https://discord.gg/v6v4pMv): for mod development help.
- [Stonecutter Discord server](https://discord.kikugie.dev/): for Stonecutter and Gradle help.
- [How To Ask Questions - the guide](http://www.catb.org/esr/faqs/smart-questions.html): also in [video form](https://www.youtube.com/results?search_query=How+To+Ask+Questions+The+Smart+Way).
