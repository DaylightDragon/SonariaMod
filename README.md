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
