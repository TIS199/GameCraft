# Game module development

This guide covers the `gamecraft-api` SPI used by both the **9 official built-in modules** in `games/` and **community 3rd-party game modules**. Every game ships as a separate pure-Java JAR and works identically on **Paper/Folia**, **Fabric**, and **NeoForge**.

## Official games

| Module ID | Seats | Computer opponent | Current implementation |
| --- | ---: | --- | --- |
| `chess` | 2 | Yes | Chesslib generates and validates every legal move. Click a piece, then a glowing legal destination on the 3D board (or 2D Dialog / Bedrock Form). Stockfish UCI is mandatory. |
| `ludo` | 2–4 | Yes | 15×15 cross board, four tokens per seat, optional 2v2 teams, dice, captures, safe stars, home lanes, exact finish rolls. |
| `chinese-checkers` | 2–6 | Yes | 121-hole hexagram star board, single steps and chained hops, distance-heuristic bot. |
| `checkers` | 2 | Yes | American checkers on dark squares, compulsory captures, multi-jumps, kings and promotion. |
| `monopoly` | 2–6 | Yes | 24-space perimeter board, movement, property purchases, rent, taxes, Chance/Chest cards, and net-worth resolution. |
| `uno` | 2–10 | Yes | Number/action cards, wild colors, skip/reverse/draw effects, paced bots (`bot-delay-ms: 1500`), clear card-play attribution, UNO calls/penalties, and private UNO hand screen. |
| `solitaire` | 1 | No | Klondike draw-one or draw-three with stock recycling, partial/full tableau run moves, and foundation stacks. |
| `sudoku` | 1–9 | No | Valid 9×9 generator, distinct immutable clue tiles vs player-placed tiles, digit eraser/cancel, and multiplayer co-op/race. |
| `blackjack` | 1–6 | Yes | Casino Blackjack vs Dealer with Hit, Stand, Double Down, Split, Insurance, Late Surrender, and host-customizable rules (`bj-rounds`, `bj-bankroll`, `bj-soft17`, `bj-decks`, `bj-surrender`). |

Each module calls `openMenu(...)` to publish the current board state and legal actions. GameCraft simultaneously:
1. Renders an interactive **2D Dialog** (`Rhea2DBoardEngine`, including a generic button/status view for any 3rd-party game) for vanilla Java clients.
2. Broadcasts the compact **3D board state** to nearby modded Java clients (`gamecraft:client`) so they render and click pieces directly in the world (with automatic `table-generic` / `chair-generic` 3D furniture and clickable action pads for 3rd-party games!).
3. Formats and sends an interactive Cumulus `SimpleForm` (with custom `.mcpack` item icons) or Geyser-translated Paper Dialog to **Bedrock** participants via `BedrockBridge`.

Thus, a single pure-Java `GameModule` implementation automatically supports **2D Java, 3D Fabric/NeoForge, Legacy Chat (ViaVersion), and Bedrock cross-play**!

## Repository layout

```text
gamecraft-api/                 stable SPI consumed by official and 3rd-party module code
games/game-engine-common/      shared module helpers and UCI adapter
games/gc-chess/                chess.jar
games/gc-ludo/                 ludo.jar
games/gc-chinese-checkers/     chinese-checkers.jar
games/gc-checkers/             checkers.jar
games/gc-monopoly/             monopoly.jar
games/gc-uno/                  uno.jar
games/gc-solitaire/            solitaire.jar
games/gc-sudoku/               sudoku.jar
games/gc-blackjack/            blackjack.jar
```

Every module project (official or 3rd-party) contains a Gradle file, Java source, and:

```text
src/main/resources/META-INF/services/io.github.tis199.gamecraft.api.GameModule
```

A module JAR must declare a unique ID matching `[a-z][a-z0-9-]{1,31}` matching its `GameModuleDescriptor`.

## Writing & Deploying a 3rd-Party Game Module

1. Depend on `gamecraft-api-<version>.jar` with `compileOnly` (never shade `gamecraft-api` classes into your module JAR!).
2. Implement `io.github.tis199.gamecraft.api.GameModule` (or extend `AbstractGameModule` if building in-repo) and register your implementation class in `META-INF/services/io.github.tis199.gamecraft.api.GameModule`.
3. Optionally override the metadata and behavior hooks added to `GameModule`:
   - `author()` — Displayed in `/gc modules` and `/gc modules info <id>`.
   - `tableModelKey()` / `chairModelKey()` — Defaults to `"table-generic"` / `"chair-generic"` (already bundled in the Java/Bedrock packs and all 8 Fabric/NeoForge mods!).
   - `hasPrivateHands()` — Return `true` if each player receives distinct private options (like card hands) so 3D scenes are sent per-viewer rather than broadcast identically.
   - `supportsDrawOffer()` — Return `true` to display the Offer/Accept Draw hotbar control in 2-player PvP matches.
   - `timerPresets()` — Return custom `MatchTimerConfig.Preset` entries for your game.
   - `onPlayerForfeit(GameSession, UUID)` — Handle single-player forfeiture cleanly in 3+ player matches (return `true` if the match continues without the forfeited player).
4. Optional custom assets:
   - Use any of the 64 bundled Unicode emojis/symbols in your chat/menu text — GameCraft automatically renders them using custom 16×16 pixel-art textures (`gamecraft:icons`) with safe fallbacks for Bedrock/declined packs.
   - For Bedrock custom icons, distribute a companion `.mcpack` and `.properties` file for Geyser's `extensions/gamecraft/third-party/` folder.
5. Package your JAR and install it into:
   - Paper/Folia: `plugins/GameCraft/modules/third-party/<your-game>.jar`
   - Fabric/NeoForge: `config/gamecraft/modules/third-party/<your-game>.jar`
6. Enable 3rd-party modules (disabled by default for security) via `/gc thirdparty enable` or `modules.third-party.enabled: true` in `config.yml`, then run `/gc modules reload` (or restart).

## Build and package a module

Build one module:

```sh
./gradlew :games:gc-blackjack:jar
```

Build all installable artifacts and unified packs together:

```sh
./gradlew check assembleDistribution --max-workers=1
```

Modules declare `compileOnly(project(":gamecraft-api"))` so they do not duplicate API classes, and shade any module-private libraries into their own JAR.

## SPI lifecycle

Implement `io.github.tis199.gamecraft.api.GameModule` (or extend `AbstractGameModule`):

1. `onLoad(GameModuleContext)` — receive configuration, data folder, and services.
2. `onEnable()` — start module resources after load.
3. `onSessionStart(GameSession)` — initialize match state and publish initial board options.
4. `onPlayerAction(GameAction)` — validate and apply an action routed from a Java 2D/3D click, Bedrock Form button, or hotbar control.
5. `onPlayerForfeit(GameSession, UUID)` — *(optional)* remove a single forfeiting player in multi-player games and return `true` if the match continues.
6. `onSessionEnd(GameSession)` — clean up match state.
7. `onDisable()` — release module-wide resources on shutdown.

## Board state, actions, and unified packs

Prepare a `List<MenuOption>` and call `openMenu(session, playerId, title, options, actionType)`. Keep action IDs concise (`roll`, `square:e2`, `destination:e4`, `hit`, `stand`, `draw`, `v5`) and always re-validate turn ownership and move legality inside `onPlayerAction` as untrusted input.

All tables use a uniform `3×3` block footprint (`SPRUCE_SLAB` blocks on the server, `3.0m × 3.0m` custom 3D tabletop on modded Java clients with an inner wooden border at `±1.3125m`). Keep all rendered pieces, cards, and trays strictly within `[-1.3125, +1.3125]` on X and Z from `GameSession.origin()` — see `ResourcePackAndBoundsTest` in `paper-core` for automated border-bound assertions.

All Java and Bedrock assets are generated together via `:resource-packs:generatePacks :resource-packs:buildPacks` (using `resource-packs/scripts/generate_java_packs.py` and pure-Java `SyncNewAssets.java`):
- Emits:
  - `java-modern/` -> `gamecraft-resource-pack.zip` (217 models, 64 custom emoji icons, 249 country flags, 16 Rhea 2D board sheets) and syncs all 8 Fabric/NeoForge mod asset trees
  - `bedrock-compiled/` -> `gamecraft-bedrock.mcpack` (v1.2.0)
  - `geyser-mappings/gamecraft-mappings.json` (Geyser v2 format)
- When adding new custom item models, also add their `ModelSpec` to `GameCraftGeyserModels` in `geyser-addon` and `ModelIdCatalog` in the client mods so Java, Geyser, and Bedrock stay 100% synchronized (`GameCraftGeyserModelsTest` and `ResourcePackAndBoundsTest` enforce 1:1 parity).

## Scheduler and Folia rules

Use only `GameScheduler` methods to select the owning thread:
- `runAsync` for CPU-bound bots, UCI engines, HTTP, and database I/O.
- `runGlobal` for global non-regional state.
- `runAt(GameLocation, ...)` / `runAtLater(...)` for world/block mutations.
- `runForEntity(UUID, ...)` for player operations.

Never touch mutable Bukkit `Player`, `World`, `Block`, or `Entity` instances from an async thread.
