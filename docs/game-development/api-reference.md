# Complete `gamecraft-api` Reference (API v1)

This document is the authoritative, exhaustive reference for every public interface, record, and enum in **`io.github.tis199.gamecraft.api`** (`gamecraft-api-3.3.3.jar`, `Automatic-Module-Name: io.github.tis199.gamecraft.api`, `FMLModType: GAMELIBRARY`, Java 21 bytecode).

All **27** public types in `gamecraft-api` have **zero external dependencies** (pure `java.*` standard library only).

---

## Table of Contents

1. [Module SPI (`GameModule`, `GameModuleDescriptor`, `GameModuleContext`)](#1-module-spi)
2. [Core Services Container (`GameCraftServices`) & Platform Parity Matrix](#2-gamecraftservices--platform-parity-matrix)
3. [Sessions & Actions (`GameSession`, `GameSessionState`, `GameAction`, `GameSessionManager`, `GameSessionView`, `GameLocation`)](#3-sessions--actions)
4. [Board & Menu UI (`GameBoardService`, `MenuOption`, `MenuDefinition`, `MenuService`, `GameRenderView`)](#4-board--menu-ui)
5. [Configuration & Persistent Storage (`ModuleConfiguration`, `StorageService`)](#5-configuration--persistent-storage)
6. [Scheduling & Furniture (`GameScheduler`, `FurnitureService`)](#6-scheduling--furniture)
7. [Match Timers (`MatchTimerConfig`)](#7-match-timers-matchtimerconfig)
8. [AI & Local External Engines (`AiService`, `AiRequest`, `AiResponse`, `DifficultyLevel`, `LocalEngine`, `EngineConfig`)](#8-ai--local-external-engines)
9. [Proxy Bridge Message (`GameCraftBridgeMessage`)](#9-proxy-bridge-message-gamecraftbridgemessage)
10. [Session Launch Properties Reference (`session.properties()`)](#10-session-launch-properties-reference)

---

## 1. Module SPI

### `GameModule` (interface)

The primary Service Provider Interface discovered by `java.util.ServiceLoader`. Every module JAR must provide at least one implementation class with a **public no-argument constructor** listed in `META-INF/services/io.github.tis199.gamecraft.api.GameModule`.

```java
public interface GameModule {
    GameModuleDescriptor descriptor();

    // Optional metadata & hooks with defaults:
    default int minPlayers() { return 1; }
    default int maxPlayers() { return 1; }
    default List<String> supportedDifficulties() { return List.of(); }
    default boolean supportsComputer() { return false; }
    default String author() { return "Community"; }
    default String tableModelKey() { return "table-wood"; }
    default String chairModelKey() { return "chair-chess"; }
    default boolean hasPrivateHands() { return false; }
    default boolean supportsDrawOffer() { return false; }
    default List<MatchTimerConfig.Preset> timerPresets() { return MatchTimerConfig.presetsForGame(descriptor().id()); }
    default MatchTimerConfig.TimeoutBehavior defaultTimeoutBehavior() { return MatchTimerConfig.defaultTimeoutBehavior(descriptor().id()); }
    default List<MatchTimerConfig.TimeoutBehavior> supportedTimeoutBehaviors() { return MatchTimerConfig.supportedTimeoutBehaviors(descriptor().id()); }
    default boolean onPlayerForfeit(GameSession session, UUID playerId) { return false; }
    default void onLoad(GameModuleContext context) throws Exception { }
    default void onEnable() throws Exception { }
    default void onDisable() { }
    default void onSessionStart(GameSession session) { }
    default void onSessionEnd(GameSession session) { }
    default Optional<MenuDefinition> menu(UUID playerId) { return Optional.empty(); }
    default void onPlayerAction(GameAction action) { }
    default Optional<GameRenderView> render(GameSessionView session) { return Optional.empty(); }
}
```

#### Method Contracts & Details

| Method | Required? | When Called & Exact Behavior |
| :--- | :---: | :--- |
| `descriptor()` | **Yes** | Called **immediately after instantiation** (before `onLoad`) to inspect `id`, `displayName`, `version`, `apiVersion`, and `description`. Must return a constant, non-null `GameModuleDescriptor` without relying on `context`. |
| `author()` | Optional | Displayed in `/gc modules info <id>` and server startup logs (`Loaded [3rd-party] game module ... (by <author>)`). Defaults to `"Community"`. |
| `minPlayers()` | Optional | Minimum total seats (humans + bots) allowed when starting a match (default `1`). Enforced by `GameSessionManager.createSession(...)` and used by `/gc play` setup UI. |
| `maxPlayers()` | Optional | Maximum total seats (default `1`; override e.g. `2`, `4`, or `6` for multiplayer or vs-CPU games; UI supports up to `10`). Enforced by `createSession(...)` and sets the seat slider maximum in `/gc play`. |
| `supportsComputer()` | Optional | Default `false`. Override to `true` so `/gc play` offers **Play vs Computer** and lets hosts fill empty room seats with bots. When `false`, computer opponents are rejected by `createSession(...)`. |
| `supportedDifficulties()` | Optional | Difficulty choices offered in `/gc play` and accepted by `createSession(...)` (case-insensitive). Default: `List.of()` (accepts any difficulty string). Override e.g. `List.of("easy", "medium", "hard", "expert")` to show difficulty buttons in `/gc play`. |
| `tableModelKey()` / `chairModelKey()` | Optional | Interface defaults return `"table-wood"` / `"chair-chess"`. **Note:** At runtime, both Paper (`FurnitureManager.tableModelFor`) and Fabric/NeoForge (`ModFurnitureManager.tableModelFor`) resolve the 10 official game IDs to `"table-<id>"` / `"chair-<id>"` and **all 3rd-party module IDs to `"table-generic"` / `"chair-generic"`**, ensuring every 3rd-party game automatically gets a clean 3×3 wooden tabletop and matching chairs without requiring client mod changes! |
| `supportsDrawOffer()` | Optional | If `true` (default `false`), in 2+ human non-computer matches Hotbar Slot 2 (`[2]`) automatically becomes **`🤝 Offer Draw`** (instead of `Match Status`) and clicking it dispatches `GameAction(actionType, playerId, Map.of("choice", "draw-offer"))`. Also enables the `🤝 Offer Draw` button in 2D Dialogs when you include a `MenuOption("draw-offer", ...)` in `publish(...)`. |
| `hasPrivateHands()` | Optional | If `true` (default `false`), options whose IDs start with `play:` or `hand:` are treated as **private per-player hand options**: hidden from other viewers in 3D `scene` packets and 2D non-turn views, cached per player by `GameBoardService`, and Hotbar Slot 3 (`[3]`) on 3D modded clients becomes **`🃏 My Cards`** (opening the private hand screen). |
| `timerPresets()` / `defaultTimeoutBehavior()` / `supportedTimeoutBehaviors()` | Optional | Customize the Match Timer presets and allowed timeout behaviors shown for your game in `/gc play` and `/gc timer`! Defaults delegate to `MatchTimerConfig.presetsForGame(id)`, `defaultTimeoutBehavior(id)`, and `supportedTimeoutBehaviors(id)`. |
| `onLoad(context)` | Override | Called once after `descriptor()` validation and `gamecraft-defaults.yml` extraction (`throws Exception`). Store `context.services()`, read `context.configuration()`, and keep `context.dataFolder()` if needed. Throwing any exception aborts loading and records `LoadStatus.ERROR`. |
| `onEnable()` | Override | Called immediately after `onLoad(context)` succeeds (`throws Exception`). Start any module-owned daemon thread pools or validate external engines here. If `onEnable()` throws, GameCraft automatically calls `onDisable()` and marks the module `LoadStatus.ERROR`. |
| `onDisable()` | Override | Called on server shutdown or `/gc modules reload` (when 0 matches are active). **Must** cancel all scheduled futures, shut down any private `ExecutorService`s, clear open scenes (`services.boards().clear(...)`), and release file handles so the module's `URLClassLoader` can be garbage-collected cleanly! |
| `onSessionStart(session)` | Override | Called synchronously when a match starts (after player inventories are captured). Initialize per-session state, start any match timer, broadcast start messages/toasts, and call `services.boards().publish(...)` to display the initial board. If this throws a `RuntimeException`, GameCraft cancels the session cleanly and restores inventories. |
| `onPlayerAction(action)` | Override | Called whenever a participant performs an action (clicking a 2D Dialog button, clicking a 3D tabletop pad, tapping a Bedrock Form button, clicking a Legacy Chat button, or right-clicking a Hotbar quick-action slot). Look up the session from `action.playerId()` and inspect `action.type()` and `action.data().get("choice")`. Always re-validate legality and turn ownership! |
| `onPlayerForfeit(session, playerId)` | Optional | Called when a player forfeits, disconnects, or dies inside a **3+ seat multiplayer** match with at least 2 humans (`session.totalPlayers() >= 3 && session.players().size() >= 2`). Return `true` if your module handled the departure (e.g., eliminated their seat or converted it to a bot) and wants the match to **continue** for remaining players (GameCraft detaches only that player and restores their inventory). Return `false` (default) to let GameCraft terminate the entire session immediately. |
| `onSessionEnd(session)` | Override | Called whenever a session finishes (`session.end(...)`) or is cancelled (`cancel()`). Remove the session from your internal `Map`, cancel its timers and pending bot tasks, and call `services.boards().clear(session.sessionId())`. |
| `menu(playerId)` / `render(sessionView)` | Optional | Optional extension hooks (default `Optional.empty()`). Standard gameplay rendering uses `services.boards().publish(...)`. |

---

### `GameModuleDescriptor` (record)

```java
public record GameModuleDescriptor(
        String id,
        String displayName,
        String version,
        int apiVersion,
        String description
)
```

> **Note the parameter order:** `apiVersion` (`int`) is the **4th** argument, right before `description` (`String`)!

**Strict Validation Rules (enforced in the compact constructor and by the loader):**
- `id`: **Required**, must match regex `^[a-z][a-z0-9-]{1,31}$` (2 to 32 characters, starts with a lowercase ASCII letter `a-z`, followed by lowercase letters, digits, or hyphens).
  - Valid examples: `"connect-four"`, `"battleship"`, `"tic-tac-toe"`, `"poker21"`.
  - Invalid examples: `"a"` (too short), `"ConnectFour"` (uppercase), `"my_game"` (underscore), `"2048"` (starts with digit), `"chess"` (collides with official ID if installed alongside official Chess).
- `displayName`: Non-null, non-blank human-readable name shown in `/gc play`, BossBars, TabLists, Victory Titles, and DiscordSRV embeds (e.g. `"Connect Four"`).
- `version`: Non-null, non-blank version string (e.g. `"1.0.0"`).
- `apiVersion`: Must be `>= 1`. The current core supports `API_VERSION = 1`. Any module declaring `apiVersion > 1` is rejected with `LoadStatus.API_MISMATCH`.
- `description`: Non-null short summary shown as tooltip/subtitle in `/gc play` and `/gc modules info <id>`. Keep under ~90 characters for crisp Dialog layout.

---

### `GameModuleContext` (record)

```java
public record GameModuleContext(
        Path dataFolder,
        ModuleConfiguration configuration,
        GameCraftServices services
)
```

Passed once to `GameModule.onLoad(GameModuleContext)`:
- `dataFolder()`: Existing directory reserved exclusively for your module:
  - Paper/Folia: `plugins/GameCraft/games/<id>/`
  - Fabric/NeoForge: `config/gamecraft/games/<id>/`
- `configuration()`: Read-only view of `games/<id>.yml` (auto-created from your JAR's `gamecraft-defaults.yml` if present).
- `services()`: Non-null `GameCraftServices` giving access to all platform services.

---

## 2. `GameCraftServices` & Platform Parity Matrix

```java
public interface GameCraftServices {
    GameScheduler scheduler();
    MenuService menus();
    FurnitureService furniture();
    StorageService storage();
    AiService ai();
    GameSessionManager sessions();
    GameBoardService boards();
}
```

### Critical Platform Parity Matrix (Paper/Folia vs. Fabric/NeoForge)

Knowing the exact behavior of every service across platforms prevents subtle cross-loader bugs:

| Service / Feature | Paper / Folia (`GameCraft.jar`) | Fabric & NeoForge (`mod-common`) | Module Developer Takeaway |
| :--- | :--- | :--- | :--- |
| **`boards()`** (`GameBoardService`) | Full 2D Dialogs + 3D Mod Protocol + Bedrock Forms + Legacy Chat + Hotbar | Full 2D Dialogs + 3D Mod Protocol + Bedrock Dialogs + Legacy Chat + Hotbar | **Primary UI API.** Always use `boards().publish(...)` for gameplay! |
| **`boards().publish` with `privatePlayerId == null`** | Populates Hotbar Slots 4–8 for all players | Does **NOT** populate Hotbar Slots 4–8 when `privatePlayerId == null` (requires matching player UUID) | **Always pass the active human player's `UUID` as `privatePlayerId`** on turn-based games! Pass `null` only on bot turns or simultaneous-turn games. |
| **`menus()`** (`MenuService`) | Opens native PaperMC Dialogs (`DialogMenuService`) | **No-op** (`(p, m, c) -> {}`) | **Do NOT depend on `services.menus()`** for gameplay if you want Fabric/NeoForge support; put all choices into `boards().publish(...)` instead. |
| **`scheduler()`** (`GameScheduler`) | Routes to Folia `GlobalRegionScheduler`, `RegionScheduler`, `EntityScheduler`, `AsyncScheduler` | Routes to Minecraft server main thread, tick delay queue, and 4-thread `GameCraft-Mod-IO` pool | Fully supported on all platforms! Always guard callbacks with `session.state() == GameSessionState.IN_PROGRESS`. |
| **`storage()`** (`StorageService`) | Async JDBC SQLite (WAL) or shared network MariaDB (`gc_module_data` table) | Async JSON + Base64 files in `config/gamecraft/storage/<namespace>.json` | Fully supported on all platforms! Keep values compact (UTF-8 JSON or binary bytes). |
| **`ai()`** (`AiService`) | Supported (Gemini, Groq, OpenAI, Anthropic, xAI, OpenRouter) when enabled in `config.yml` | Always disabled (`isEnabled() == false`) | **Always check `services.ai().isEnabled()`** and provide a deterministic offline bot fallback! |
| **`furniture()`** (`FurnitureService`) | Persistent/temp 3×3 tables & chairs (`table-generic` / `chair-generic` for 3rd-party) | Persistent/temp 3×3 `SlabType.TOP` tables & chairs (`table-generic` / `chair-generic`) | GameCraft automatically spawns/binds tables before `onSessionStart` and cleans up after `onSessionEnd`; most modules don't need to call `furniture()` directly. |
| **`sessions()`** (`GameSessionManager`) | Full session registry & lifecycle manager | Full session registry & lifecycle manager | Query `getActiveSessions()`, `getSession(id)`, `getPlayerSession(uuid)` safely on all platforms. |

---

## 3. Sessions & Actions

### `GameSession` (interface)

Represents a single active match.

```java
public interface GameSession {
    UUID sessionId();
    String moduleId();
    List<UUID> players();             // Immutable list of HUMAN player UUIDs (1..totalPlayers)
    int totalPlayers();               // Total seats (humans + computer bots)
    String difficulty();              // Lowercase difficulty string (e.g. "easy", "medium", "hard", "expert")
    GameLocation origin();            // Center coordinates of the physical (or virtual) table top
    boolean isComputerOpponent();     // true if any seat is filled by a computer opponent
    GameSessionState state();         // WAITING, IN_PROGRESS, PAUSED, FINISHED, CANCELLED
    void sendAction(GameAction action);
    void broadcastMessage(String message);
    void sendMessage(UUID playerId, String message);
    void end(UUID winner);

    // Rich defaults implemented by both Paper and Fabric/NeoForge:
    default Map<String, String> properties() { return Map.of(); }
    default String playerName(UUID playerId) { return playerId == null ? "Computer" : "Player"; }
    default int seatOf(UUID playerId) { /* parses human-seat-order or players().indexOf(playerId) */ }
    default void broadcastPersonalized(Function<UUID, String> messageForViewer) { ... }
    default void notifyToast(UUID playerId, String iconModel, String titleMini, String subtitleMini, String frame) { ... }
    default void updateMatchHud(UUID activePlayerId, Function<UUID, String> turnBannerForViewer, Function<UUID, List<String>> rosterLinesForViewer) { ... }
    default void updateMatchHud(UUID activePlayerId, float progress, boolean urgent, Function<UUID, String> turnBannerForViewer, Function<UUID, List<String>> rosterLinesForViewer) { ... }
    default void sendActionBar(UUID playerId, String miniMessage) { ... }
    default void playSound(UUID playerId, String soundId, float volume, float pitch) { ... }
    default void end(UUID winner, String winnerDisplayName) { end(winner); }
}
```

#### Critical `GameSession` Semantics

1. **`players()` vs `totalPlayers()` vs `seatOf(UUID)`**:
   - `players()` contains **only human players** (never `null`, never duplicates).
   - `totalPlayers()` is the total number of seats (`>= players().size()`). For example, in a 4-seat game with 1 human and 3 bots: `players().size() == 1`, `totalPlayers() == 4`, `isComputerOpponent() == true`.
   - **Always resolve seats using `session.seatOf(playerId)`** (not `players().indexOf(playerId)`!), because hosts can choose a non-zero starting seat (for example playing Black / seat `1` in a 2-seat game via `human-seat-order`). Any seat index `0 <= seat < totalPlayers()` that no human maps to is a **computer seat**.
2. **Thread-Safe Messaging & HUD Methods**:
   - `broadcastMessage`, `sendMessage`, `broadcastPersonalized`, `notifyToast`, `updateMatchHud`, `sendActionBar`, and `playSound` are all **safe to call from any thread** (both Paper/Folia and Fabric/NeoForge marshal delivery onto the entity/main thread automatically).
   - Passing `playerId == null` to `sendMessage`, `notifyToast`, `sendActionBar`, or `playSound` sends to **every human participant** in the session!
   - All text methods accept **MiniMessage** formatting and automatically rewrite Unicode emojis into GameCraft's 64 custom pixel-art textures (`gamecraft:icons`), falling back cleanly on Bedrock / `<1.16` / declined packs.
3. **Ending a Match (`end(UUID)` vs `end(UUID, String)`)**:
   - **Human won**: call `session.end(winnerUuid)`. Records a win for `winnerUuid`, a loss for every other human in `players()`, updates PvP ELO (when `!isComputerOpponent() && players().size() >= 2`), displays the Victory title + sound + Toast, announces to DiscordSRV, and invokes `module.onSessionEnd(session)`.
   - **Computer bot won**: call `session.end(null, "Bot Atlas")` (a non-blank bot name). Displays `"Bot Atlas won <Game>!"` and records a loss for the human player(s) against CPU (without altering PvP ELO).
   - **Draw / Mutual Agreement**: call `session.end(null)` (or `session.end(null, null)`). Records a draw (for matches `>= 5s` duration; ultra-short `<5s` abandoned matches with `null` winner are not recorded so accidental instant cancels don't pollute stats).
   - **Idempotent**: Calling `end(...)` more than once is a safe no-op, and **you should never call `end(...)` while holding a lock** that `onSessionEnd(session)` also acquires (or ensure re-entrancy carefully), because `end(...)` synchronously invokes `module.onSessionEnd(session)` on the calling thread!

---

### `GameSessionState` (enum)

```java
public enum GameSessionState {
    WAITING,
    IN_PROGRESS,
    PAUSED,
    FINISHED,
    CANCELLED
}
```

Always guard async callbacks, delayed bot moves, timer ticks, and actions with:
```java
if (session.state() != GameSessionState.IN_PROGRESS) return;
```

---

### `GameAction` (record)

```java
public record GameAction(String type, UUID playerId, Map<String, String> data)
```

- `type`: Non-null, non-blank string matching the `actionType` you passed into `GameBoardService.publish(...)`.
- `playerId`: Non-null UUID of the human player who triggered the action.
- `data`: Immutable `Map<String, String>` (`Map.copyOf(...)`). Standard UI clicks (2D Dialog, 3D Tabletop, Bedrock Form, Legacy Chat, Hotbar quick-actions) ALWAYS populate **`action.data().get("choice")`** with the selected `MenuOption.id()` (or `"draw-offer"` when Hotbar Slot 2 Offer Draw is clicked).

---

### `GameSessionManager` (interface)

```java
public interface GameSessionManager {
    default GameSession createSession(String moduleId, List<UUID> players, String difficulty,
                                      GameLocation origin, boolean isComputerOpponent) { ... }
    GameSession createSession(String moduleId, List<UUID> players, String difficulty,
                              GameLocation origin, boolean isComputerOpponent, int totalPlayers);
    default GameSession createSession(String moduleId, List<UUID> players, String difficulty,
                                      GameLocation origin, boolean isComputerOpponent, int totalPlayers,
                                      Map<String, String> properties) { ... }
    Optional<GameSession> getSession(UUID sessionId);
    Optional<GameSession> getPlayerSession(UUID playerId);
    List<GameSession> getActiveSessions();
}
```

Useful inside `onPlayerAction` if you want to look up a player's active session via `services.sessions().getPlayerSession(action.playerId())` (though maintaining your own `ConcurrentHashMap<UUID, MatchState>` keyed by `sessionId` is even faster and works in unit tests where `sessions()` may be null).

---

### `GameSessionView` & `GameLocation` (records)

```java
public record GameLocation(UUID worldId, double x, double y, double z)
public record GameSessionView(UUID sessionId, String state, List<UUID> players, Map<String, String> properties)
```

- `GameLocation` validates `worldId != null` and that `x`, `y`, `z` are finite (`Double.isFinite`). `session.origin()` is the exact center of the top surface of the 3×3 table (`y = tableBlockY + 1.0`).

---

## 4. Board & Menu UI

### `GameBoardService` (interface)

```java
public interface GameBoardService {
    void publish(GameSession session, UUID privatePlayerId, String title,
                 List<MenuOption> options, String actionType);
    void clear(UUID sessionId);
}
```

- **`publish(...)`**: Publishes the authoritative snapshot of your match to **all 4 client types** (2D Dialogs, 3D Modded Clients within 48 blocks, Bedrock Forms, Legacy Chat) AND updates Hotbar Slots 1–8 and the ActionBar!
  - `privatePlayerId`:
    - When set to a human participant's `UUID`: marks it as that player's turn (triggers `"✦ YOUR TURN"` ActionBar, auto-opens 2D Dialog & Bedrock Form for them, populates Hotbar Slots 4–8 for them on both Paper and Fabric/NeoForge, and hides `play:*`/`hand:*` options from everyone else).
    - When `null`: broadcast/shared turn (no single player owns private options; on Paper populates Hotbar Slots 4–8 for everyone, on Fabric/NeoForge leaves Slots 4–8 empty).
  - `title`: Short status/turn title displayed in Dialog headers, ActionBar, and Bedrock Form title.
  - `options`: Ordered list of `MenuOption`s describing both display status (`"status"` or `"board"`) and clickable choices.
  - `actionType`: Non-blank string echoed back in `GameAction.type()` when a player picks any choice.
  - **Payload budget**: Serialized 3D scene JSON must stay `<= 30,000` UTF-8 bytes (otherwise the 3D packet is skipped with a warning).
- **`clear(sessionId)`**: Closes 2D Dialogs for participants and sends `kind: "clear"` to 3D clients so all rendered tabletop items vanish cleanly. Always call this in `onSessionEnd(session)` and `onDisable()`.

---

### `MenuOption`, `MenuDefinition`, `MenuService`, `GameRenderView`

```java
public record MenuOption(String id, String title, List<String> description)
public record MenuDefinition(String id, String title, List<MenuOption> options)
public interface MenuService { void open(UUID playerId, MenuDefinition menu, Consumer<String> selectedOption); }
public record GameRenderView(String rendererId, Map<String, String> properties)
```

- `MenuOption`: `id` and `title` must be non-null and non-blank; `description` is copied immutably (`null` becomes `List.of()`).
- `MenuService`: Works on Paper/Folia (`DialogMenuService`), **no-op on Fabric/NeoForge**. Prefer `GameBoardService.publish(...)` for all gameplay interaction.

---

## 5. Configuration & Persistent Storage

### `ModuleConfiguration` (interface)

Read-only dot-path view of your module's auto-generated YAML config (`games/<id>.yml`).

```java
public interface ModuleConfiguration {
    Optional<String> getString(String path);
    boolean getBoolean(String path, boolean defaultValue);
    int getInt(String path, int defaultValue);
    default long getLong(String path, long defaultValue) { ... }
    default double getDouble(String path, double defaultValue) { ... }
    List<String> getStringList(String path);
}
```

#### YAML Caveat Across Paper vs. Fabric/NeoForge
- On **Paper**, `YamlModuleConfiguration.getString(path)` uses Bukkit's `yaml.isString(path)`, which returns `Optional.empty()` for bare unquoted YAML numbers (like `bot-delay-ms: 1500`)! Meanwhile, `getInt(path, default)` reads YAML integers properly on **both** Paper and Fabric/NeoForge!
- **Best Practice**:
  - Use **`getInt(...)`** for integer settings (like `bot-delay-ms`, `rounds`, `rows`, `cols`) or quote long values if you want `getLong(...)` to read them reliably on Paper (`getLong`'s default implementation delegates to `getString`!). If a setting fits in an `int` (up to ~2.1 billion ms = 24 days!), **`getInt(...)` is 100% consistent on both Paper AND Fabric/NeoForge**!
  - Use **`getBoolean(...)`** for booleans, **`getString(...)`** for string settings, and **`getStringList(...)`** for YAML lists.

---

### `StorageService` (interface)

Namespaced asynchronous key-value persistence for module-owned data (saved games, custom achievements, puzzle seeds, high scores, etc.).

```java
public interface StorageService {
    CompletionStage<Optional<byte[]>> get(String namespace, String key);
    CompletionStage<Void> put(String namespace, String key, byte[] value);
    CompletionStage<Void> remove(String namespace, String key);
}
```

| Detail | Paper / Folia (`JdbcStorageService`) | Fabric & NeoForge (`ModStorageService`) |
| :--- | :--- | :--- |
| **Backend** | SQLite WAL (`gamecraft.db`) or shared MariaDB (`gc_module_data` table) | `config/gamecraft/storage/<namespace>.json` (Base64-encoded map) |
| **Namespace limit** | `VARCHAR(64)` — use your module ID (e.g. `"connect-four"`) | Sanitized to `[a-zA-Z0-9._-]` |
| **Key limit** | `VARCHAR(191)` — e.g. `"player:" + uuid` or `"daily-puzzle:2026-12-02"` | Any non-null JSON map key |
| **Value size** | `BLOB` (SQLite) / `MEDIUMBLOB` up to 16 MB (MariaDB) — keep entries small (`< 64 KB`) | Base64 string inside JSON file — keep entries small (`< 64 KB`) |
| **Threading** | Always executes off-thread on the storage executor — **never call `.join()` on the main server thread!** | Executes on `GameCraft-Mod-IO` pool — **never block the main thread!** |

---

## 6. Scheduling & Furniture

### `GameScheduler` (interface)

```java
public interface GameScheduler {
    void runGlobal(Runnable task);
    void runAsync(Runnable task);
    void runAt(GameLocation location, Runnable task);
    default void runAtLater(GameLocation location, long delayTicks, Runnable task) { runAt(location, task); }
    void runForEntity(UUID entityId, Runnable task, Runnable retired);
}
```

| Method | Paper / Folia Implementation | Fabric / NeoForge Implementation | When to Use |
| :--- | :--- | :--- | :--- |
| `runGlobal(task)` | `Bukkit.getGlobalRegionScheduler().execute(...)` | `server.execute(task)` (main server thread) | Applying bot decisions, timer timeouts, and session state updates safely back onto the server thread |
| `runAsync(task)` | `Bukkit.getAsyncScheduler().runNow(...)` | `GameCraft-Mod-IO` thread pool | Heavy AI search, puzzle generation, external engine I/O, HTTP calls |
| `runAt(loc, task)` | `Bukkit.getRegionScheduler().execute(loc, ...)` | `server.execute(task)` | Region-owned logic anchored at `session.origin()` |
| `runAtLater(loc, ticks, task)` | `Bukkit.getRegionScheduler().runDelayed(loc, ..., ticks)` (`>= 1` tick; 20 ticks = 1 sec) | Server tick delay queue (`>= 1` tick) | Short tick-based delays tied to a world region |
| `runForEntity(uuid, task, retired)` | `player.getScheduler().execute(..., retired, 1L)` | Main thread check `isOnline(uuid) ? task : retired` | Per-player operations where you want a clean `retired` callback if the player logged out |

---

### `FurnitureService` (interface)

```java
public interface FurnitureService {
    UUID placeTable(GameLocation location, int width, int depth);
    default UUID placeGameTable(String gameId, GameLocation location) { ... }
    UUID placeChair(GameLocation location);
    default UUID placeGameChair(String gameId, GameLocation location) { return placeChair(location); }
    boolean remove(UUID furnitureId);
    boolean sit(UUID playerId, UUID chairId);
    boolean stand(UUID playerId);
}
```

GameCraft automatically finds or spawns a 3×3 table (`table-generic` for 3rd-party modules) before `onSessionStart` and removes temporary tables after `onSessionEnd`, so standard game modules rarely need to call `FurnitureService` directly.

---

## 7. Match Timers (`MatchTimerConfig`)

`MatchTimerConfig` is an immutable record carried inside `session.properties()` so your module automatically honors every timer players pick in `/gc play` or `/gc timer`.

```java
public record MatchTimerConfig(
        Mode mode,
        int initialSeconds,
        int incrementSeconds,
        int moveSeconds,
        TimeoutBehavior timeoutBehavior
)
```

### Enums & Constants

- **`Mode`**:
  - `UNLIMITED` (`"unlimited"`) — No clock (`isTimed() == false`).
  - `PER_MOVE` (`"per-move"`) — Fixed countdown per turn (`moveSeconds`: clamped `5..3600`).
  - `PLAYER_CLOCK` (`"player-clock"`) — Fischer bank clock per seat (`initialSeconds`: `10..14400`, `incrementSeconds`: `0..300`).
  - `MATCH_LIMIT` (`"match-limit"`) — Shared countdown for the entire match (`initialSeconds`: `10..14400`).
- **`TimeoutBehavior`**:
  - `ELIMINATE` (`"eliminate"`) — Player loses / is eliminated when time hits 0.
  - `AUTO_MOVE` (`"auto-move"`) — Module automatically plays a legal move (or fallback action).
  - `SKIP_TURN` (`"skip-turn"`) — Turn passes to the next seat.
  - `DRAW_CARD` (`"draw-card"`) — Card-game penalty (draw & pass).
- **Property Keys** (`session.properties()`):
  - `PROP_MODE = "timer-mode"`
  - `PROP_INITIAL = "timer-initial"`
  - `PROP_INCREMENT = "timer-increment"`
  - `PROP_MOVE = "timer-move"`
  - `PROP_TIMEOUT = "timer-timeout"`

### Default Presets & Behaviors for 3rd-Party Modules

For any non-official `gameId`, GameCraft automatically offers these presets in `/gc play` and `/gc timer`:
- `unlimited` (`∞ Unlimited Time`)
- `move-15` (`⚡ 15s / Move`)
- `move-30` (`⏱ 30s / Move`)
- `move-60` (`⏳ 60s / Move`)
- Plus custom `/gc timer` specs like `20s`, `1m30s`, `move-45`, `match-300`, `match-600`!
- Supported timeout behaviors for 3rd-party IDs: `ELIMINATE` (default), `SKIP_TURN`, `AUTO_MOVE`.

### Essential Helper Methods

```java
// Read timer config from session launch properties in onSessionStart:
MatchTimerConfig cfg = MatchTimerConfig.fromProperties(session.properties(), descriptor().id());
if (cfg.isTimed()) {
    String label = cfg.summaryLabel(descriptor().id()); // e.g. "30s/move • Player is Out"
    String shortLabel = cfg.compactRuleLabel();          // e.g. "30s/move"
    String formatted = MatchTimerConfig.formatClock(29_400L); // "0:30"
}
```

---

## 8. AI & Local External Engines

### `AiService`, `AiRequest`, `AiResponse`, `DifficultyLevel`

```java
public interface AiService {
    boolean isEnabled();
    CompletionStage<AiResponse> generate(AiRequest request);
}
public record AiRequest(String systemPrompt, String prompt, double temperature, int maxOutputTokens)
public record AiResponse(String provider, String model, String text)
public enum DifficultyLevel { EASY, MEDIUM, HARD, EXPERT }
```

- **Validation on `AiRequest`**: `temperature` must be finite in `[0.0, 2.0]`, `maxOutputTokens >= 1`.
- **Supported Paper providers**: `gemini`, `groq`, `openai`, `anthropic`, `xai`, `openrouter` (configured by server admin in `plugins/GameCraft/config.yml`).
- **Always check `services.ai().isEnabled()` first!** It is `false` by default on Paper and always `false` on Fabric/NeoForge. Never trust raw LLM output without validating it against your game's legal move generator!

### `LocalEngine` & `EngineConfig`

```java
public interface LocalEngine {
    String id();
    CompletionStage<String> compute(String position, String options);
}

public record EngineConfig(
        String path,
        String downloadUrl,
        String downloadSha256,
        Map<String, String> options,
        int maxThreads,      // 1..256
        int maxMemoryMb,     // 16..65536
        int timeoutMs        // >= 100
)
```

- If `downloadUrl` is non-empty, `downloadSha256` **must** be a valid 64-character hex SHA-256 checksum (otherwise `IllegalArgumentException` is thrown).
- Never bundle GPL/proprietary native binaries directly inside your JAR unless licenses match; follow GameCraft Chess's pattern of letting server owners configure `engine.path` or a SHA-256 verified download in `games/<id>.yml`.

---

## 9. Proxy Bridge Message (`GameCraftBridgeMessage`)

```java
public record GameCraftBridgeMessage(Type type, UUID playerId, String requestId, String payload)
```

- Channel: `GameCraftBridgeMessage.CHANNEL` (`"gamecraft:bridge"`), `VERSION = 1`, `MAX_TEXT_LENGTH = 16_000`.
- Types: `MENU_OPEN`, `MENU_OPENED`, `MENU_FALLBACK`, `MENU_SELECTED`, `MENU_CLOSED`, `PING`, `PONG`.
- Used internally by platform/proxy bridges; standard game modules do not need to touch this class directly.

---

## 10. Session Launch Properties Reference

GameCraft passes launch options in `session.properties()` (an immutable `Map<String, String>`):

| Property Key | Example Value | Description |
| :--- | :--- | :--- |
| `human-seat-order` | `"1"` or `"0,2"` | Comma-separated seat indices assigned to each UUID in `session.players()` (used automatically by `session.seatOf(playerId)`!). Always use `session.seatOf(playerId)` instead of assuming `players().get(0)` is seat `0`. |
| `timer-mode` | `"per-move"`, `"player-clock"`, `"match-limit"` | Parsed automatically by `MatchTimerConfig.fromProperties(session.properties(), id)`. |
| `timer-initial` | `"300"` | Initial seconds for `PLAYER_CLOCK` or `MATCH_LIMIT`. |
| `timer-increment` | `"3"` | Fischer increment seconds for `PLAYER_CLOCK`. |
| `timer-move` | `"30"` | Seconds per move for `PER_MOVE`. |
| `timer-timeout` | `"eliminate"`, `"auto-move"`, `"skip-turn"`, `"draw-card"` | Timeout rule chosen by host. |
| `team-mode` | `"true"` / `"false"` | Passed for team-capable games (e.g. Ludo 2v2). |

---

## Next Step

Read **[Rendering, UI, Icons, HUDs & Protocol Guide](rendering-ui-and-protocol.md)** to see exactly how your `MenuOption`s, emojis, MiniMessage tags, Hotbar slots, and HUDs appear on every client!
