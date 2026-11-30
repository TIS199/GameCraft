# Game module development

This guide covers the module format used by the GameCraft core and the modules in `games/`. Each game ships as a separate JAR that server owners can enable individually.

## Existing games

| Module ID | Seats | Computer opponent | Current implementation |
| --- | ---: | --- | --- |
| `chess` | 2 | Yes | Chesslib generates and validates every legal move. Click a piece, then a glowing legal destination on the 3D board (or choose in the Bedrock Form). Stockfish UCI is mandatory. |
| `ludo` | 2–4 | Yes | 15×15 cross board, four tokens per seat, optional 2v2 teams, dice, captures, safe stars, home lanes, exact finish rolls. |
| `chinese-checkers` | 2–6 | Yes | 121-hole hexagram star board, single steps and chained hops, distance-heuristic bot. |
| `checkers` | 2 | Yes | American checkers on dark squares, compulsory captures, multi-jumps, kings and promotion. |
| `monopoly` | 2–6 | Yes | 24-space perimeter board, movement, property purchases, rent, taxes, Chance/Chest cards, and net-worth resolution. |
| `uno` | 2–10 | Yes | Number/action cards, wild colors, skip/reverse/draw effects, UNO calls/penalties, and private UNO hand screen. |
| `solitaire` | 1 | No | Klondike draw-one or draw-three with stock recycling, partial/full tableau run moves, and foundation stacks. |
| `sudoku` | 1–9 | No | Valid 9×9 generator, distinct immutable clue tiles vs player-placed tiles, digit eraser/cancel, and multiplayer co-op/race. |
| `blackjack` | 1 | Automatic dealer | One hand per match. Hit or stand, then select Finish Round to close the table. The dealer stands on soft 17. |

Each built-in module calls `openMenu(...)` to publish the current board state and legal actions. `GameBoardServiceImpl` simultaneously:
1. Broadcasts the compact 3D board state to nearby modded **Java** clients (`gamecraft:client`) so they render and click pieces directly in the world.
2. Formats and sends an interactive Cumulus `SimpleForm` (with custom `.mcpack` item icons) or Geyser-translated Paper Dialog to **Bedrock** participants via `BedrockBridge`.

Thus, a single `GameModule` implementation automatically supports both 3D Java gameplay and Bedrock cross-play!

## Repository layout

```text
gamecraft-api/                 stable SPI consumed by module code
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

Every module project contains a Gradle file, Java source, and:

```text
src/main/resources/META-INF/services/io.github.tis199.gamecraft.api.GameModule
```

A module JAR must have a unique ID matching `[a-z][a-z0-9-]{1,31}` matching its `GameModuleDescriptor`.

## Build and package a module

Build one module:

```sh
./gradlew :games:gc-chess:jar
```

Build all installable artifacts and unified packs together:

```sh
./gradlew check assembleDistribution
```

Modules declare `compileOnly(project(":gamecraft-api"))` so they do not duplicate API classes, and shade any module-private libraries into their own JAR.

## SPI lifecycle

Implement `io.github.tis199.gamecraft.api.GameModule` (or extend `AbstractGameModule`):

1. `onLoad(GameModuleContext)` — receive configuration, data folder, and services.
2. `onEnable()` — start module resources after load.
3. `onSessionStart(GameSession)` — initialize match state and publish initial board options.
4. `onPlayerAction(GameAction)` — validate and apply an action routed from a Java 3D click, Bedrock Form button, or hotbar control.
5. `onSessionEnd(GameSession)` — clean up match state.
6. `onDisable()` — release module-wide resources on shutdown.

## Board state, actions, and unified packs

Prepare a `List<MenuOption>` and call `openMenu(session, playerId, title, options, actionType)`. Keep action IDs concise (`roll`, `square:e2`, `destination:e4`, `draw`, `v5`) and always re-validate turn ownership and move legality inside `onPlayerAction` as untrusted input.

All tables use a uniform `3×3` block footprint (`SPRUCE_SLAB` blocks on the server, `3.0m × 3.0m` custom 3D tabletop on modded Java clients with an inner wooden border at `±1.3125m`). Keep all rendered pieces, cards, and trays strictly within `[-1.3125, +1.3125]` on X and Z from `GameSession.origin()` — see `ResourcePackAndBoundsTest` in `paper-core` for automated border-bound assertions.

All Java and Bedrock assets are generated together from `resource-packs/scripts/generate_java_packs.py`:
- Run `python3 resource-packs/scripts/generate_java_packs.py` (or `./gradlew :resource-packs:generatePacks :resource-packs:buildPacks`) to emit:
  - `java-modern/` -> `gamecraft-resource-pack.zip` (and sync all four `client-mods/fabric-*/` asset trees)
  - `bedrock-compiled/` -> `gamecraft-bedrock.mcpack`
  - `geyser-mappings/gamecraft-mappings.json`
- When adding new custom item models, also add their `ModelSpec` to `GameCraftGeyserModels` in `geyser-addon` and `ModelIdCatalog` in the client mods so Java, Geyser, and Bedrock stay 100% synchronized (`GameCraftGeyserModelsTest` and `ResourcePackAndBoundsTest` enforce 1:1 parity).

## Scheduler and Folia rules

Use only `GameScheduler` methods to select the owning thread:
- `runAsync` for CPU-bound bots, UCI engines, HTTP, and database I/O.
- `runGlobal` for global non-regional state.
- `runAt(GameLocation, ...)` / `runAtLater(...)` for world/block mutations.
- `runForEntity(UUID, ...)` for player operations.

Never touch mutable Bukkit `Player`, `World`, `Block`, or `Entity` instances from an async thread.
