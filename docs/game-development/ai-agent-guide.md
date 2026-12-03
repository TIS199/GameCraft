# GameCraft 3rd-Party Module Development Guide for AI Coding Agents

> **Purpose:** This document is a **self-contained, deterministic engineering specification and autonomous execution playbook** designed specifically for AI coding agents (**Antigravity**, **Claude Code**, **OpenAI Codex**, **Cursor**, **Windsurf**, **GitHub Copilot**, **Aider**, etc.).
>
> Give an AI agent this single file plus a short description of the game you want, and it has **every exact API signature, invariant, UI budget, code pattern, test harness, and shell verification check** required to build, compile, unit-test, and package a production-grade GameCraft 3rd-party game module (`API v1`, GameCraft `3.3.3+`) on the **first pass** — with zero hallucinations and full cross-platform compatibility across **Paper, Folia, Fabric, NeoForge, Vanilla 2D Dialogs, Modded 3D Tabletops, Geyser/Bedrock, and Legacy ViaVersion Chat**.

---

## How to Use This Guide With an AI Agent

### For Humans Prompting an AI Agent

Attach this file (`docs/game-development/ai-agent-guide.md`) — or copy it into your new module repository as `AGENTS.md` / `CLAUDE.md` / `.cursor/rules/gamecraft-module.mdc` — and paste a prompt like:

```text
Read docs/game-development/ai-agent-guide.md completely and follow every invariant and phase strictly.

Build a complete, unit-tested 3rd-party GameCraft module for: <GAME NAME>
- Module ID: <lowercase-hyphen-id, e.g. reversi / battleship / mancala / wordle / texas-holdem>
- Author: <YourName>
- Players: <minPlayers> to <maxPlayers> (supportsComputer: <true|false>)
- Core Rules: <2-5 sentences describing exact rules, win condition, and special mechanics>
- Configurable YAML options: <e.g. bot-delay-ms, board-size, rounds>
- Path to gamecraft-api-3.3.3.jar: <path or libs/gamecraft-api-3.3.3.jar>

Deliver a standalone Gradle project, run all mandatory JUnit 5 tests and JAR verification checks, and do not finish until every check in Section 6 passes cleanly.
```

### For AI Coding Agents Reading This File

1. **Read Section 1 (Hard Invariants) FIRST.** Every single rule in Section 1 corresponds to a real compiler error, runtime crash, cross-loader bug, or security failure in GameCraft. Treat every `MUST` and `MUST NOT` as a hard failure condition.
2. **Use ONLY the exact method signatures in Section 2.** Do not guess method names, record component order, or helper classes outside `io.github.tis199.gamecraft.api.*`.
3. **Execute Phases 1 through 8 in Section 3 sequentially.** Do not skip Phase 6 (tests) or Phase 7 (JAR/bytecode verification).
4. **Before responding to the user, verify every box in Section 6 (Self-Audit Checklist).**

---

## Section 1: Non-Negotiable Hard Invariants (Anti-Hallucination Rules)

Violating ANY of these 20 invariants will break compilation, loading, Fabric/NeoForge parity, or Folia safety:

| # | Category | Invariant (`MUST` / `MUST NOT`) | Why (Real Failure Mode Prevented) |
| :-: | :--- | :--- | :--- |
| **1** | Dependencies | **MUST** depend ONLY on `io.github.tis199.gamecraft.api.*` (from `gamecraft-api-3.3.3.jar`) and standard `java.*` (Java 21). **MUST NOT** import `org.bukkit.*`, `io.papermc.*`, `net.kyori.*`, `net.minecraft.*`, `net.fabricmc.*`, `net.neoforged.*`, or `io.github.tis199.gamecraft.engine.*`. | `game-engine-common` (`AbstractGameModule`, `MatchTimer`, etc.) is an internal monorepo helper and is **NOT** present in `gamecraft-api-3.3.3.jar` or on the server classloader. Platform APIs break cross-loader portability. |
| **2** | Packaging | **MUST** declare `gamecraft-api-3.3.3.jar` as `compileOnly` (Gradle) / `provided` or `system` (Maven). **MUST NOT** bundle/shade `io/github/tis199/gamecraft/api/**` inside the output module JAR. | Shading `gamecraft-api` creates duplicate class definitions across `URLClassLoader` boundaries and triggers `ServiceConfigurationError` / `ClassCastException` on load. |
| **3** | Bytecode | **MUST** compile with `--release 21` (`options.release.set(21)` / `<maven.compiler.release>21</maven.compiler.release>`), producing classfile major version **65**. | Minecraft `1.21.11` runs on Java 21 while `26.x` runs on Java 25. Compiling with JDK 25 without `--release 21` crashes Java 21 servers with `UnsupportedClassVersionError: 69.0`. |
| **4** | `GameModuleDescriptor` | **MUST** pass constructor arguments in this exact order: `(String id, String displayName, String version, int apiVersion, String description)`. | **`apiVersion` (`1`) is the 4th parameter, BEFORE `description`!** Swapping arguments 4 and 5 is the #1 compile error. |
| **5** | `GameAction` | **MUST** read action parameters via **`action.data().get("choice")`** (record component is `data`). | There is **no** `action.parameters()` or `action.payload()` method. |
| **6** | `GameModuleContext` | **MUST** access the module data path via **`context.dataFolder()`** (record component is `dataFolder`). | There is **no** `context.dataDirectory()` method. |
| **7** | `GameModule` Defaults | **MUST** explicitly override `minPlayers()`, `maxPlayers()`, `supportsComputer()`, and `supportedDifficulties()` whenever your game is not a 1-player no-AI game. | In `GameModule.java`, `minPlayers()` defaults to `1`, `maxPlayers()` defaults to `1`, `supportsComputer()` defaults to `false`, and `supportedDifficulties()` defaults to `List.of()`! |
| **8** | `ServiceLoader` | **MUST** create `src/main/resources/META-INF/services/io.github.tis199.gamecraft.api.GameModule` (UTF-8, **no BOM**, no `.txt` suffix) containing the exact FQCN of the `GameModule` class, AND the class **MUST** have a `public` no-arg constructor. | Missing/misspelled service file or non-public constructor causes `JAR contains no GameModule ServiceLoader provider`. |
| **9** | Module ID | `descriptor().id()` **MUST** match `^[a-z][a-z0-9-]{1,31}$` and **MUST NOT** equal any of the 10 official IDs (`chess`, `checkers`, `ludo`, `chinese-checkers`, `monopoly`, `uno`, `solitaire`, `sudoku`, `blackjack`, `roulette`). | Invalid IDs throw `IllegalArgumentException`; colliding with official IDs causes `Duplicate GameCraft module id` skip. |
| **10** | Gameplay UI | **MUST** render ALL gameplay UI via `services.boards().publish(...)`. **MUST NOT** rely on `services.menus().open(...)` for gameplay. | On Fabric & NeoForge (`ModGameEngine`), `services.menus()` is a **no-op** (`(p, m, c) -> {}`). `services.boards().publish(...)` works on every platform & client. |
| **11** | `privatePlayerId` | On turn-based human turns, **MUST** pass the active human's non-null `UUID` as `privatePlayerId` to `services.boards().publish(session, activeHumanId, ...)`. Pass `null` ONLY on bot turns, spectator states, or simultaneous-turn games. | On Fabric & NeoForge (`ModSessionManager`), Hotbar Slots 4–8 only populate when `privatePlayerId != null && privatePlayerId.equals(playerId)`. Bedrock auto-open forms and `"✦ YOUR TURN"` ActionBar also rely on non-null `privatePlayerId`. |
| **12** | YAML Config | **MUST** read unquoted YAML integer settings with **`cfg.getInt("path", defaultInt)`** (NOT `cfg.getLong(...)`!). Always clamp loaded values to safe min/max bounds. | On Paper, `ModuleConfiguration.getLong(...)` delegates to `getString(...)`, which calls Bukkit `yaml.isString(path)` and returns `Optional.empty()` for bare YAML integers like `bot-delay-ms: 1500`! |
| **13** | Lock Ordering | **MUST NOT** call `session.end(...)` or `services.boards().publish(...)` while holding a lock that `onSessionEnd(...)` also acquires — release `synchronized (match)` BEFORE calling `session.end(...)`. | `session.end(...)` invokes `module.onSessionEnd(session)` **synchronously on the calling thread**. |
| **14** | Threading / Folia | **MUST NOT** call `Thread.sleep`, `CompletableFuture.join()`, `.get()`, or synchronous network/heavy disk I/O inside `onSessionStart`, `onPlayerAction`, `onPlayerForfeit`, or `onSessionEnd`. | Blocks the Paper/Fabric/NeoForge main tick thread or Folia region thread, causing TPS drops or watchdog crashes. |
| **15** | Bot Pacing & Shutdown | **MUST** pace computer bot turns asynchronously (`bot-delay-ms` configurable in `gamecraft-defaults.yml`, default `1000`–`1500`, allowing `0` for unit tests), guard callbacks with `session.state() == GameSessionState.IN_PROGRESS` + `turnVersion`, and **MUST** shut down all private daemon `ScheduledExecutorService`s in `onDisable()`. | Instant bot chains make games unreadable; unclosed executors leak threads and lock JAR files on Windows during `/gc modules reload`. |
| **16** | `MenuOption` Escaping | **MUST NOT** put MiniMessage tags (`<green>`, `<bold>`) inside `MenuOption` `title` or `description` or the `publish(...)` `title`. Put plain text + registered Unicode emojis there; use MiniMessage ONLY in `broadcastMessage`, `sendMessage`, `broadcastPersonalized`, `sendActionBar`, `notifyToast`, and `updateMatchHud`. | `Rhea2DBoardEngine.buildGenericFallback` escapes MiniMessage tags in `MenuOption` fields (`MiniMessageParser.escape`), so `<green>Move</green>` would display literally! |
| **17** | Cross-Client Budgets | **MUST** keep `status` `MenuOption` `description()` to **`<= 12` lines**, keep clickable action `MenuOption`s per turn to **`<= 12`** (use 2-step selection for larger boards!), and keep serialized scene JSON well under **`30,000` UTF-8 bytes**. | Generic 2D truncates `status.description()` after line 12; generic 3D renders at most 12 clickable tabletop pads (4×3 grid); scenes `> 30,000` bytes are dropped! |
| **18** | Seat Resolution | **MUST** resolve human seat indices via **`session.seatOf(playerId)`** (never `session.players().indexOf(playerId)`). | Hosts can select non-zero starting seats passed through `session.properties().get("human-seat-order")`. |
| **19** | `AiService` Safety | If using `services.ai()`, **MUST** check `services.ai() != null && services.ai().isEnabled()`, validate every AI response against legal moves, and provide a deterministic local fallback. | `services.ai().isEnabled()` is `false` by default on Paper and **always `false`** on Fabric/NeoForge. |
| **20** | Security & MiniMessage | **MUST** re-validate turn ownership, seat membership, bounds, and legality inside `onPlayerAction`; **MUST** escape dynamic/player strings via `s.replace("\\", "\\\\").replace("<", "\\<")`; **MUST** stick to the cross-platform MiniMessage tag subset (no `<hover>`, `<click>`, `<rainbow>`, `<strikethrough>`, `<underlined>`, `<obfuscated>`). | Prevents spoofed/stale actions, MiniMessage injection, and literal unparsed tags on Fabric/NeoForge's `MiniMessageParser`. |

---

## Section 2: Verbatim Ground-Truth `gamecraft-api` Signatures

Do **not** invent or assume any method not listed below. These signatures are verbatim from `gamecraft-api` (`API v1`, version `3.3.3`):

```java
package io.github.tis199.gamecraft.api;

// --- 1. Module SPI ---
public record GameModuleDescriptor(String id, String displayName, String version, int apiVersion, String description) {}

public record GameModuleContext(Path dataFolder, ModuleConfiguration configuration, GameCraftServices services) {}

public interface GameModule {
    GameModuleDescriptor descriptor();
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
    default void onLoad(GameModuleContext context) throws Exception {}
    default void onEnable() throws Exception {}
    default void onDisable() {}
    default void onSessionStart(GameSession session) {}
    default void onSessionEnd(GameSession session) {}
    default Optional<MenuDefinition> menu(UUID playerId) { return Optional.empty(); }
    default void onPlayerAction(GameAction action) {}
    default Optional<GameRenderView> render(GameSessionView session) { return Optional.empty(); }
}

// --- 2. Services ---
public interface GameCraftServices {
    GameScheduler scheduler();
    MenuService menus();         // Paper Dialogs ONLY — no-op on Fabric/NeoForge!
    FurnitureService furniture();
    StorageService storage();
    AiService ai();              // Always disabled on Fabric/NeoForge; opt-in on Paper!
    GameSessionManager sessions();
    GameBoardService boards();   // PRIMARY cross-platform UI & board service!
}

public interface GameBoardService {
    void publish(GameSession session, UUID privatePlayerId, String title, List<MenuOption> options, String actionType);
    void clear(UUID sessionId);
}

public interface GameScheduler {
    void runGlobal(Runnable task);
    void runAsync(Runnable task);
    void runAt(GameLocation location, Runnable task);
    default void runAtLater(GameLocation location, long delayTicks, Runnable task) { runAt(location, task); }
    void runForEntity(UUID entityId, Runnable task, Runnable retired);
}

public interface StorageService {
    CompletionStage<Optional<byte[]>> get(String namespace, String key);
    CompletionStage<Void> put(String namespace, String key, byte[] value);
    CompletionStage<Void> remove(String namespace, String key);
}

public interface ModuleConfiguration {
    Optional<String> getString(String path);
    boolean getBoolean(String path, boolean defaultValue);
    int getInt(String path, int defaultValue); // ALWAYS prefer getInt() for YAML numbers!
    default long getLong(String path, long defaultValue) { ... }
    default double getDouble(String path, double defaultValue) { ... }
    List<String> getStringList(String path);
}

public interface AiService {
    boolean isEnabled();
    CompletionStage<AiResponse> generate(AiRequest request);
}
public record AiRequest(String systemPrompt, String prompt, double temperature, int maxOutputTokens) {}
public record AiResponse(String provider, String model, String text) {}

// --- 3. Session, Actions, Options ---
public enum GameSessionState { WAITING, IN_PROGRESS, PAUSED, FINISHED, CANCELLED }

public record GameLocation(UUID worldId, double x, double y, double z) {}

public record GameAction(String type, UUID playerId, Map<String, String> data) {}

public record MenuOption(String id, String title, List<String> description) {}
public record MenuDefinition(String id, String title, List<MenuOption> options) {}

public interface GameSession {
    UUID sessionId();
    String moduleId();
    List<UUID> players();           // Human player UUIDs only
    int totalPlayers();             // Total seats (humans + bots)
    String difficulty();            // Lowercase string
    GameLocation origin();
    boolean isComputerOpponent();
    default Map<String, String> properties() { return Map.of(); }
    GameSessionState state();
    void sendAction(GameAction action);
    void broadcastMessage(String message);
    default void sendMessage(UUID playerId, String message) { ... }
    default void broadcastPersonalized(Function<UUID, String> messageForViewer) { ... }
    default String playerName(UUID playerId) { ... }
    default int seatOf(UUID playerId) { ... }
    default void notifyToast(UUID playerId, String iconModel, String titleMini, String subtitleMini, String frame) {}
    default void updateMatchHud(UUID activePlayerId, Function<UUID, String> turnBannerForViewer, Function<UUID, List<String>> rosterLinesForViewer) {}
    default void updateMatchHud(UUID activePlayerId, float progress, boolean urgent, Function<UUID, String> turnBannerForViewer, Function<UUID, List<String>> rosterLinesForViewer) {}
    default void sendActionBar(UUID playerId, String miniMessage) {}
    default void playSound(UUID playerId, String soundId, float volume, float pitch) {}
    void end(UUID winner);
    default void end(UUID winner, String winnerDisplayName) { end(winner); }
}

// --- 4. Match Timers ---
public record MatchTimerConfig(Mode mode, int initialSeconds, int incrementSeconds, int moveSeconds, TimeoutBehavior timeoutBehavior) {
    public enum Mode { UNLIMITED, PER_MOVE, PLAYER_CLOCK, MATCH_LIMIT }
    public enum TimeoutBehavior { ELIMINATE, AUTO_MOVE, SKIP_TURN, DRAW_CARD }
    public record Preset(String id, String label, String shortLabel, MatchTimerConfig config) {}
    public static MatchTimerConfig unlimited();
    public static MatchTimerConfig perMove(int seconds, TimeoutBehavior behavior);
    public static MatchTimerConfig playerClock(int initialSeconds, int incrementSeconds, TimeoutBehavior behavior);
    public static MatchTimerConfig matchLimit(int initialSeconds, TimeoutBehavior behavior);
    public boolean isTimed();
    public static MatchTimerConfig fromProperties(Map<String, String> properties, String gameId);
    public Map<String, String> toProperties();
    public String compactRuleLabel();
    public String summaryLabel(String gameId);
    public static String formatClock(long remainingMs);
}
```

---

## Section 3: Autonomous 8-Phase Agent Execution Protocol

Follow these 8 phases strictly in order whenever asked to build a new GameCraft module.

---

### Phase 1 — Design Blueprint & Genre Pattern Selection

Before writing any code, decide and record these exact design parameters:

1. **Identity**:
   - `id`: lowercase hyphenated (`^[a-z][a-z0-9-]{1,31}$`), never colliding with the 10 official IDs.
   - `displayName`, `version` (`"1.0.0"`), `apiVersion` (`1`), concise `description` (`<= 85` chars), `author`.
2. **Seats & Modes**:
   - `minPlayers()`, `maxPlayers()` (`1..10`), `supportsComputer()`, `supportedDifficulties()`.
   - `supportsDrawOffer()`: `true` for 2-player competitive strategy games (Reversi, Gomoku, Connect Four, Mancala); `false` for solo/luck/racing games.
   - `hasPrivateHands()`: `true` ONLY when players hold secret cards/tiles that opponents must not see (Poker, Crazy Eights, Hearts, Spades, Scrabble).
3. **Select the Right UI Interaction Pattern for Cross-Client Fit (`<= 12` options per turn!)**:

| Game Archetype | Examples | Action Option Design (Fits 2D + 3D 12-Pad Grid + Bedrock + Hotbar!) |
| :--- | :--- | :--- |
| **Compact-Choice Turn Game** (`<= 12` legal moves) | Connect Four (7 cols), Tic-Tac-Toe (9 cells), Mancala (6 pits), Nim, Liar's Dice | Direct single-step options: `col:0`..`col:6`, `pit:0`..`pit:5`, `cell:0`..`cell:8`. Fits in 1 click on ALL 4 clients! |
| **Large-Grid Board Game** (`> 12` cells, e.g. 8×8 or 10×10) | Reversi/Othello, Battleship, Gomoku, Minesweeper, 5×5 Sliding Puzzle | **2-Step Drilldown Pattern:**<br>• **Step 1 (no row selected):** Show row buttons `row:0`..`row:7` (8 pads — or only rows that contain a legal move!)<br>• **Step 2 (row selected):** Show legal column targets in that row `play:3,4`, `play:3,6` + **`back`** button (uses free `action-cancel` icon!)<br>Keeps every screen `<= 10` buttons so 3D tabletops NEVER clip options! |
| **Private-Hand Card / Tile Game** | Crazy Eights, Texas Hold'em, Hearts, Spades, Gin Rummy | Set `hasPrivateHands() = true`.<br>• Playable cards: `play:<idx>` (hidden from non-active viewers automatically!)<br>• Non-playable held cards: `hand:<idx>` (hidden from others; shown as hold in 2D)<br>• Table actions: reuse **`draw`**, **`pass`**, **`hit`**, **`stand`**, **`bet:10`**, **`bet:25`**, **`bet:50`**, **`bet:100`**, **`bet:250`**, **`surrender`**, **`wild:red|yellow|green|blue`** for automatic custom icons! |
| **Multi-Phase Tabletop / Dice Game** | Yahtzee, Backgammon, Farkle, Catan-lite | Use an explicit `enum TurnPhase { ROLL, CHOOSE, CONFIRM }`.<br>• `ROLL`: single `roll` button (free `dice` icon!)<br>• `CHOOSE`: up to 10 choices + `skip`/`end`/`cancel`<br>• Bot turns pause `bot-delay-ms` before rolling AND `bot-step-delay-ms` between phases! |
| **Solo Puzzle / Word Game** | Wordle, 2048, Mastermind, Lights Out, Hangman | `minPlayers() = 1`, `maxPlayers() = 1`, `supportsComputer() = false`.<br>• 2048: 4 buttons (`dir:up`, `dir:down`, `dir:left`, `dir:right`) — fits right on Hotbar Slots 4–7!<br>• Wordle/Hangman: 2-step letter group (`grp:A-G`, `grp:H-N`, `grp:O-T`, `grp:U-Z`) → individual letters + `back` + `end` (Submit)! |

4. **Status Display Budget**:
   - Build `MenuOption("status", headline, lines)` where `lines.size() <= 12`:
     - Line 1: Turn / Round / Score summary
     - Line 2: `Last: <who did what>` (persistent attribution!)
     - Line 3 (optional): `Clock: ...` (only when `timerCfg.isTimed()`)
     - Lines 4–12 (max 9 lines): Compact ASCII board / score table / hand summary!
   - Remember: **NO MiniMessage tags** inside `MenuOption.title()` or `MenuOption.description()` (plain text + registered emojis only!).

---

### Phase 2 — Locate `gamecraft-api` & Scaffold Project Files

Before writing `build.gradle.kts`, check whether `gamecraft-api-*.jar` already exists in the workspace:
- Inside a GameCraft monorepo clone: `gamecraft-api/build/libs/gamecraft-api-3.3.3.jar` (or build it via `./gradlew :gamecraft-api:jar`), or `build/distributions/gamecraft-api-3.3.3.jar`.
- Inside a standalone project: `libs/gamecraft-api-3.3.3.jar`.

Create this exact clean directory tree:

```text
gc-<module-id>/
├── settings.gradle.kts
├── build.gradle.kts
├── libs/
│   └── gamecraft-api-3.3.3.jar
└── src/
    ├── main/
    │   ├── java/<base-package>/
    │   │   ├── <Game>Engine.java          (Pure Java rules + AI + ASCII board — ZERO gamecraft-api imports!)
    │   │   ├── <Game>Timer.java           (Optional drop-in monotonic timer helper from Phase 4)
    │   │   └── <Game>Module.java          (GameModule SPI implementation)
    │   └── resources/
    │       ├── gamecraft-defaults.yml     (Auto-copied to games/<id>.yml)
    │       └── META-INF/services/
    │           └── io.github.tis199.gamecraft.api.GameModule
    └── test/
        └── java/<base-package>/
            ├── TestHarness.java           (Reusable FakeSession / FakeBoardService / FakeServices)
            └── <Game>ModuleTest.java      (All 10 mandatory test categories!)
```

#### Canonical `build.gradle.kts` (Zero-Mistake Template)

```kotlin
plugins {
    `java-library`
    // Add Shadow ONLY if you have external runtime dependencies in `implementation(...)`:
    // id("com.gradleup.shadow") version "9.3.1"
}

group = "com.example"
version = "1.0.0"

repositories {
    mavenCentral()
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(21)
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

val apiJar = files("libs/gamecraft-api-3.3.3.jar")

dependencies {
    compileOnly(apiJar)

    testImplementation(apiJar)
    testImplementation(platform("org.junit:junit-bom:5.12.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

tasks.jar {
    archiveFileName.set("<module-id>.jar")
    manifest {
        attributes(
            "Implementation-Title" to "<Display Name> for GameCraft",
            "Implementation-Version" to project.version
        )
    }
}
```

> **If using ShadowJar for private third-party deps:** ALWAYS add `exclude("io/github/tis199/gamecraft/api/**")`, `exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")`, and `relocate("<dep.pkg>", "<your.pkg>.libs.<name>")`.

---

### Phase 3 — Implement Pure Rules Engine (`<Game>Engine.java`)

Keep **100% of game rules, legality checks, scoring, win/draw detection, AI decision-making, and ASCII board formatting** inside `<Game>Engine.java` with **zero** `gamecraft-api` imports:

1. **Copyable State (`copy()`)**: Provide a fast deep `copy()` method so bots can compute off-thread on an immutable snapshot without touching live session state!
2. **Deterministic Legal Move Validation**: Every mutation method (`applyMove(...)`) returns a clear result (`boolean` or typed `MoveResult`) and **never mutates state** on illegal input.
3. **4-Tier Difficulty Scaling (`easy`, `medium`, `hard`, `expert`)**:
   - `easy`: Random legal move (with small chance of taking an immediate win).
   - `medium`: Heuristic scoring + ~30% randomness or shallow search (depth 2).
   - `hard`: Strong heuristic / alpha-beta search (depth 3–4) with immediate win/block priority.
   - `expert`: Deepest bounded search (must complete in **< 200ms** on a single core so matches feel snappy!).
4. **Compact Plain-Text Renderer (`renderBoardLines()`)**:
   - Output `<= 9` clean monospace-friendly ASCII lines (leaving 3 lines for Turn, Last Move, and Clock inside the 12-line 2D Dialog limit!).
   - Highlight the last played move cleanly (e.g. `[X]` vs ` X `).

---

### Phase 4 — Drop-In Monotonic Timer Helper (`<Game>Timer.java`)

Because `game-engine-common`'s `MatchTimer` is not shipped inside `gamecraft-api-3.3.3.jar`, drop this self-contained, battle-tested, thread-safe monotonic timer class directly into any module that supports `/gc timer`:

```java
package com.example.mygame;

import io.github.tis199.gamecraft.api.MatchTimerConfig;
import java.util.Arrays;

/** Self-contained monotonic timer supporting UNLIMITED, PER_MOVE, PLAYER_CLOCK, and MATCH_LIMIT. */
public final class GameClock {
    public record Tick(boolean secondChanged, boolean timedOut, int seat, int warnSec, boolean urgentTick, long remainingMs, float progress) {
        public static final Tick NONE = new Tick(false, false, -1, 0, false, 0L, 1.0f);
    }

    private final MatchTimerConfig cfg;
    private final int seats;
    private final long[] bankMs;
    private final int[] warnedSeat;
    private long turnMs;
    private long matchMs;
    private int activeSeat = -1;
    private boolean running;
    private boolean timedOut;
    private long lastNanos;
    private int lastSec = -1;
    private int warnedTurn = Integer.MAX_VALUE;
    private int warnedMatch = Integer.MAX_VALUE;

    public GameClock(MatchTimerConfig cfg, int seatCount) {
        this.cfg = cfg == null ? MatchTimerConfig.unlimited() : cfg;
        this.seats = Math.max(1, seatCount);
        this.bankMs = new long[this.seats];
        this.warnedSeat = new int[this.seats];
        Arrays.fill(this.warnedSeat, Integer.MAX_VALUE);
        if (this.cfg.mode() == MatchTimerConfig.Mode.PLAYER_CLOCK) Arrays.fill(bankMs, this.cfg.initialSeconds() * 1000L);
        else if (this.cfg.mode() == MatchTimerConfig.Mode.PER_MOVE) this.turnMs = this.cfg.moveSeconds() * 1000L;
        else if (this.cfg.mode() == MatchTimerConfig.Mode.MATCH_LIMIT) this.matchMs = this.cfg.initialSeconds() * 1000L;
        this.lastNanos = System.nanoTime();
    }

    public MatchTimerConfig config() { return cfg; }
    public boolean isEnabled() { return cfg.isTimed(); }

    public synchronized void startTurn(int seat, boolean isHuman, long nowNanos) {
        if (!isEnabled()) return;
        flush(nowNanos);
        activeSeat = Math.max(0, Math.min(seats - 1, seat));
        timedOut = false;
        lastNanos = nowNanos;
        switch (cfg.mode()) {
            case PER_MOVE -> { turnMs = cfg.moveSeconds() * 1000L; running = isHuman; warnedTurn = Integer.MAX_VALUE; }
            case PLAYER_CLOCK -> running = isHuman && bankMs[activeSeat] > 0L;
            case MATCH_LIMIT -> running = matchMs > 0L;
            default -> running = false;
        }
        lastSec = (int) ((rawRemaining() + 999L) / 1000L);
    }

    public synchronized void onMoveCompleted(int seat, long nowNanos) {
        if (!isEnabled()) return;
        flush(nowNanos);
        if (cfg.mode() == MatchTimerConfig.Mode.PLAYER_CLOCK && seat >= 0 && seat < seats && cfg.incrementSeconds() > 0 && bankMs[seat] > 0L) {
            bankMs[seat] = Math.min(MatchTimerConfig.MAX_INITIAL_SECONDS * 2000L, bankMs[seat] + cfg.incrementSeconds() * 1000L);
        }
        if (cfg.mode() != MatchTimerConfig.Mode.MATCH_LIMIT) running = false;
        lastNanos = nowNanos;
    }

    public synchronized void grantAutoMoveGrace(int seat, long graceMs) {
        if (isEnabled() && cfg.mode() == MatchTimerConfig.Mode.PLAYER_CLOCK && seat >= 0 && seat < seats && bankMs[seat] <= 0L) {
            bankMs[seat] = Math.max(1_000L, graceMs);
        }
    }

    public synchronized Tick tick(long nowNanos) {
        if (!isEnabled() || !running || timedOut) return Tick.NONE;
        flush(nowNanos);
        long rem = rawRemaining();
        if (rem <= 0L) {
            timedOut = true;
            running = false;
            return new Tick(true, true, activeSeat, 0, false, 0L, 0.0f);
        }
        int sec = (int) ((rem + 999L) / 1000L);
        if (sec == lastSec) return Tick.NONE;
        lastSec = sec;
        int warn = 0;
        long base = baseMs();
        int prevWarn = getWarn();
        if (sec <= 10 && prevWarn > 10 && base >= 15_000L) { warn = sec; setWarn(10); }
        else if (cfg.mode() != MatchTimerConfig.Mode.PER_MOVE && sec <= 30 && prevWarn > 30 && base >= 90_000L) { warn = sec; setWarn(30); }
        return new Tick(true, false, activeSeat, warn, sec >= 1 && sec <= 5, rem, progress(rem));
    }

    public synchronized long remainingMs(long nowNanos) {
        if (!isEnabled()) return Long.MAX_VALUE;
        long pending = (running && !timedOut) ? Math.max(0L, (nowNanos - lastNanos) / 1_000_000L) : 0L;
        return Math.max(0L, rawRemaining() - pending);
    }

    public synchronized float progress(long remMs) {
        return !isEnabled() ? 1.0f : Math.max(0.0f, Math.min(1.0f, (float) remMs / (float) Math.max(1L, baseMs())));
    }

    public synchronized boolean isUrgent(long nowNanos) {
        return isEnabled() && running && remainingMs(nowNanos) <= 10_000L;
    }

    public synchronized String hudBadgeMini(long nowNanos) {
        if (!isEnabled()) return "";
        long rem = remainingMs(nowNanos);
        String fmt = MatchTimerConfig.formatClock(rem);
        if (!running) return "<#ADB5BD>⏱ " + fmt + "</#ADB5BD>";
        if (rem <= 5_000L) return "<bold><#FF6B6B>⚠ " + fmt + "!</#FF6B6B></bold>";
        if (rem <= 10_000L) return "<bold><#FFD43B>⏱ " + fmt + "</#FFD43B></bold>";
        return "<#63E6BE>⏱ " + fmt + "</#63E6BE>";
    }

    private void flush(long nowNanos) {
        if (!running || timedOut) { lastNanos = nowNanos; return; }
        long diff = nowNanos - lastNanos;
        if (diff < 1_000_000L) return;
        long ms = diff / 1_000_000L;
        lastNanos += ms * 1_000_000L;
        switch (cfg.mode()) {
            case PER_MOVE -> turnMs = Math.max(0L, turnMs - ms);
            case PLAYER_CLOCK -> { if (activeSeat >= 0 && activeSeat < seats) bankMs[activeSeat] = Math.max(0L, bankMs[activeSeat] - ms); }
            case MATCH_LIMIT -> matchMs = Math.max(0L, matchMs - ms);
            default -> { }
        }
    }

    private long rawRemaining() {
        return switch (cfg.mode()) {
            case PER_MOVE -> turnMs;
            case PLAYER_CLOCK -> (activeSeat >= 0 && activeSeat < seats) ? bankMs[activeSeat] : 0L;
            case MATCH_LIMIT -> matchMs;
            default -> Long.MAX_VALUE;
        };
    }

    private long baseMs() {
        return cfg.mode() == MatchTimerConfig.Mode.PER_MOVE ? cfg.moveSeconds() * 1000L : cfg.initialSeconds() * 1000L;
    }

    private int getWarn() {
        return switch (cfg.mode()) {
            case PER_MOVE -> warnedTurn;
            case PLAYER_CLOCK -> (activeSeat >= 0 && activeSeat < seats) ? warnedSeat[activeSeat] : Integer.MAX_VALUE;
            case MATCH_LIMIT -> warnedMatch;
            default -> 0;
        };
    }

    private void setWarn(int v) {
        switch (cfg.mode()) {
            case PER_MOVE -> warnedTurn = v;
            case PLAYER_CLOCK -> { if (activeSeat >= 0 && activeSeat < seats) warnedSeat[activeSeat] = v; }
            case MATCH_LIMIT -> warnedMatch = v;
            default -> { }
        }
    }
}
```

---

### Phase 5 — Implement `<Game>Module.java` (Architectural Checklist)

Structure `<Game>Module` around these exact components:

1. **Immutable `GameModuleDescriptor`** constant with `apiVersion = 1` as the 4th argument.
2. **Thread-Safe Session Registry**: `ConcurrentHashMap<UUID, MatchState> matches = new ConcurrentHashMap<>();` keyed by `session.sessionId()`.
3. **Daemon Scheduler Lifecycle**:
   - Create a single-thread daemon `ScheduledExecutorService` in `onEnable()` (name thread `"<Game>-Ticker"`, `t.setDaemon(true)`).
   - Cancel all per-session `ScheduledFuture`s, call `services.boards().clear(sid)` for active sessions, clear `matches`, and call `pool.shutdownNow()` in `onDisable()`.
4. **Seat Resolution Helper (Required!)**:
   ```java
   private static UUID humanAt(GameSession session, int seat) {
       for (UUID pid : session.players()) {
           if (session.seatOf(pid) == seat) return pid;
       }
       return null; // Computer seat
   }
   ```
5. **Personalized Actor Formatting (Required!)**:
   - Viewing player = `<bold><#51CF66>You</#51CF66></bold>`
   - Other human player = `<bold><#4DABF7>` + `escapeMini(session.playerName(pid))` + `</#4DABF7></bold>`
   - Computer seat = `<bold><#FF922B>` + `botName(seat)` + `</#FF922B></bold>` (distinct names: `"Bot Atlas"`, `"Bot Nova"`, `"Bot Orion"`, `"Bot Vega"`, `"Bot Lyra"`, `"Bot Draco"`, `"Bot Echo"`, `"Bot Zephyr"`, `"Bot Sol"`, `"Bot Cosmo"`).
6. **Clean Lock Discipline**:
   - Acquire `synchronized (match)` ONLY to inspect/mutate state and build snapshots.
   - Release `synchronized (match)` BEFORE calling `services.boards().publish(...)`, `session.broadcastPersonalized(...)`, `session.updateMatchHud(...)`, `session.notifyToast(...)`, `session.playSound(...)`, or **`session.end(...)`**!
7. **3+ Player Forfeit Handler** (if `maxPlayers() >= 3`):
   - Override `onPlayerForfeit(GameSession session, UUID playerId)`.
   - Either mark the leaving seat eliminated or convert it to a bot; if `<= 1` active seat (or `0` humans) remains, call `session.end(winnerUuid, winnerName)` and return `false`; otherwise advance the turn if it was their turn, publish the updated board, and return `true`!
8. **Proper Winner End Calls**:
   - Human won → `session.end(winnerUuid)`
   - Bot won → `session.end(null, botDisplayName)`
   - Draw → `session.end(null)`

---

### Phase 6 — Automated JUnit 5 Verification Suite (10 Mandatory Tests)

Always create a reusable `TestHarness.java` (fake `GameSession`, fake `GameBoardService`, fake `GameCraftServices`, sync `GameScheduler`, in-memory `StorageService`, configurable `ModuleConfiguration` with `bot-delay-ms = 0`) and write **all 10 of these unit tests** in `<Game>ModuleTest.java`:

1. **`serviceLoaderDiscoversModule`**: `ServiceLoader.load(GameModule.class)` finds your class; `descriptor().id()` matches `^[a-z][a-z0-9-]{1,31}$`, is NOT one of the 10 official IDs, and `descriptor().apiVersion() == 1`.
2. **`descriptorAndCapabilitiesValid`**: `minPlayers() >= 1`, `maxPlayers() >= minPlayers()`, `author()` non-blank, `supportedDifficulties()` matches expected tiers.
3. **`fullPvpWinFlow`**: Complete PvP match from `onSessionStart` to legal win → asserts `session.state() == FINISHED`, `winner == expectedHumanUuid`, `boards.publish` received non-null `privatePlayerId` on human turns, `status.description().size() <= 12`, and clickable action count `<= 12`.
4. **`drawConditionAndDrawOffer`** *(if game can draw or `supportsDrawOffer() == true`)*: Tests draw detection and/or mutual `"draw-offer"` agreement (`winner == null`) plus cancellation of pending offer when a move is played.
5. **`invalidAndOutOfTurnActionsRejected`**: Fires wrong `action.type()`, null/empty `"choice"`, out-of-bounds `"choice"`, malformed numbers, spectator UUID, and out-of-turn player UUID → asserts zero exceptions and state remains unchanged!
6. **`nonZeroHumanSeatOrder`**: Creates a session with `properties = Map.of("human-seat-order", "1")` (human plays second, bot plays first!) → asserts bot opens the game cleanly and hands turn to human at seat 1!
7. **`botStressSimulation`**: Plays **50 complete games** (across `easy`, `medium`, `hard`, `expert` with `bot-delay-ms = 0`) → asserts every single game terminates cleanly with zero exceptions, zero hangs, and valid winner/draw state!
8. **`matchTimerTimeoutBehaviors`**: Tests `MatchTimerConfig.perMove(10, ELIMINATE)` and `AUTO_MOVE`/`SKIP_TURN` using deterministic `clock.tick(nowNanos + 11_000_000_000L)` → asserts accurate timeout handling!
9. **`multiPlayerForfeitHandling`** *(when `maxPlayers() >= 3`)*: Starts a 3-human match, invokes `onPlayerForfeit(session, p2)` → asserts return `true` while 2 players keep playing, and ends cleanly when the last opponent forfeits. *(If `hasPrivateHands() == true`, also assert private `play:`/`hand:` options are only published with `privatePlayerId == activeHuman`!)*
10. **`onSessionEndAndOnDisableCleanShutdown`**: Ends session and calls `onDisable()` → asserts `boards.clear(sessionId)` was called, active matches map is emptied, and background daemon threads terminate promptly!

---

### Phase 7 — Mandatory Automated Build & JAR Audit (Run Before Finishing!)

Run **every single check below** before declaring the module done!

#### Linux / macOS (`bash`)

```bash
set -euo pipefail
JAR="build/libs/<module-id>.jar"

# 1. Clean compile (with -Xlint:all -Werror & --release 21), run ALL JUnit 5 tests, build JAR
./gradlew clean test jar

# 2. Verify ServiceLoader file exists & has no UTF-8 BOM
jar tf "$JAR" | grep -qx "META-INF/services/io.github.tis199.gamecraft.api.GameModule"
unzip -p "$JAR" META-INF/services/io.github.tis199.gamecraft.api.GameModule

# 3. Verify gamecraft-api is NEVER shaded inside the module JAR
if jar tf "$JAR" | grep -q "^io/github/tis199/gamecraft/api/"; then
  echo "FAIL: gamecraft-api was accidentally shaded into $JAR!" >&2
  exit 1
fi

# 4. Verify no JAR signature files leaked from shaded libraries
if jar tf "$JAR" | grep -qE "^META-INF/.*\.(SF|DSA|RSA)$"; then
  echo "FAIL: Signature files found in $JAR!" >&2
  exit 1
fi

# 5. Verify Java 21 bytecode (major version 65)
FIRST_CLASS=$(jar tf "$JAR" | grep '\.class$' | head -n 1 | sed 's/\.class$//' | tr '/' '.')
javap -v -cp "$JAR" "$FIRST_CLASS" | grep "major version: 65"

# 6. Verify ZERO forbidden platform imports in src/main/java
if grep -rnE "import (org\.bukkit|io\.papermc|net\.minecraft|net\.fabricmc|net\.neoforged|net\.kyori|io\.github\.tis199\.gamecraft\.engine)\." src/main/java; then
  echo "FAIL: Forbidden platform/internal import found!" >&2
  exit 1
fi

# 7. Generate SHA-256 checksum
sha256sum "$JAR"
```

#### Windows (PowerShell 5.1+)

```powershell
$jar = "build/libs/<module-id>.jar"
.\gradlew.bat clean test jar; if ($LASTEXITCODE -ne 0) { exit 1 }

$entries = jar tf $jar
if ($entries -notcontains "META-INF/services/io.github.tis199.gamecraft.api.GameModule") { throw "Missing ServiceLoader file!" }
if ($entries | Where-Object { $_ -like "io/github/tis199/gamecraft/api/*" }) { throw "FATAL: gamecraft-api shaded inside JAR!" }
if ($entries | Where-Object { $_ -match "^META-INF/.*\.(SF|DSA|RSA)$" }) { throw "FATAL: Signature files inside JAR!" }

$firstClass = ($entries | Where-Object { $_ -like "*.class" } | Select-Object -First 1) -replace "\.class$","" -replace "/","."
$verLine = javap -v -cp $jar $firstClass | Select-String "major version:"
if ($verLine -notmatch "major version: 65") { throw "Expected Java 21 bytecode (major version 65), got: $verLine" }

$badImports = Get-ChildItem -Recurse -Path src/main/java -Filter *.java |
  Select-String -Pattern "import (org\.bukkit|io\.papermc|net\.minecraft|net\.fabricmc|net\.neoforged|net\.kyori|io\.github\.tis199\.gamecraft\.engine)\."
if ($badImports) { throw "Forbidden import detected: $badImports" }

Get-FileHash -Algorithm SHA256 $jar | Format-List
```

---

### Phase 8 — Clean Handoff Summary

Deliver to the user:
1. Built JAR path + SHA-256 checksum.
2. Exact test summary (tests run, passed, skipped = 0).
3. Exact 3-step install instructions for Paper (`plugins/GameCraft/modules/third-party/`) and Fabric/NeoForge (`config/gamecraft/modules/third-party/`) including `/gc thirdparty enable`, `/gc modules info <id>`, and `/gc play <id>`.
4. Summary of generated YAML keys in `games/<id>.yml`.

---

## Section 4: Fast Compact Reference Tables for Agents

### 4.1 Free Built-In Action IDs (Unlock Custom Hotbar & Bedrock Icons Automatically)

Reuse these exact `MenuOption.id()` strings whenever they fit your game's mechanics:

- **Turn / Dice / Table:** `"roll"` (`dice`), `"draw"` (`solitaire-deck`), `"pass"` (`uno-pass`), `"buy"` (`action-buy`), `"skip"` (`action-skip`), `"end"` (`action-end`), `"cancel"` / `"back"` (`action-cancel`), `"deal"` (`action-deal`)
- **Card / Casino:** `"hit"` (`action-hit`), `"stand"` (`action-stand`), `"double"` (`action-double`), `"split"` (`action-split`), `"insurance"` (`action-insurance`), `"surrender"` (`action-surrender`), `"bet:10"`, `"bet:25"`, `"bet:50"`, `"bet:100"`, `"bet:250"` (`blackjack-chip-*`)
- **Colors / Upgrades:** `"wild:red"`, `"wild:yellow"`, `"wild:green"`, `"wild:blue"`, `"promote:q"`, `"promote:r"`, `"promote:b"`, `"promote:n"`
- **Suppressed from Hotbar Slots 4–8 (board-only IDs):** `"status"`, `"board"`, `"selected:*"`, `"promoting:*"`, `"square:*"`, `"destination:*"`, `"hand:*"`, `"play:*"`, `"cell:*"`, `"select:*"`

### 4.2 Safe Registered Emoji Icons (`gamecraft:icons` — Zero Tofu Boxes!)

Use ONLY emojis from GameCraft's 64 registered icons (never random emojis like 🚀, 🐸, or 🎯!):

- **Badges & Status:** `✦` (sparkle), `🏆` (trophy), `🥇` `🥈` `🥉` (medals), `🔥` (fire), `⚡` (lightning), `💥` (boom), `⚠` (warning), `🔔` (bell), `✔` / `✓` (check), `✖` / `✕` (cross), `▶` (play), `⏭` (skip), `↩` (undo), `⟳` (refresh), `∞` (infinity)
- **Time & Turns:** `⏱` (stopwatch), `⏳` (hourglass), `🤝` (handshake / draw), `🏳` (forfeit), `🤖` (AI bot), `🎮` (gamepad), `💬` (chat), `🗺` (map), `⚙` (gear)
- **Games & Economy:** `🎲` (dice), `🃏` (joker/card), `🎩` (top hat), `🎰` / `🪙` (chip), `💰` (money bag), `💵` (cash), `💸` (flying money), `🏦` (bank), `♥` `♦` `♣` `♠` (suits), `♔♕♖♗♘♙♚♛♜♝♞♟` (chess), `⛀` (checker disc), `🔒` `🔓` (lock/unlock), `🏠` (house), `🚔` (jail), `🔢` (numbers), `☕` (cozy)
- **Tintable (inherit surrounding MiniMessage color!):** `★` (star), `◆` (diamond bullet), `←` (left), `→` (right)

*(See [Rendering, UI, Icons & Protocol Guide](rendering-ui-and-protocol.md#4-complete-catalog-of-all-64-custom-pixel-art-emoji-icons-gamecrafticons) for the complete 64-icon PUA & fallback table.)*

### 4.3 Cross-Platform MiniMessage Subset (Works on Paper + Fabric + NeoForge)

- **ALLOWED:** Named colors (`<gold>`, `<green>`, `<red>`, `<yellow>`, `<aqua>`, `<blue>`, `<gray>`, `<dark_gray>`, `<white>`, etc.), hex `<#RRGGBB>...</#RRGGBB>`, `<gradient:#A:#B>...</gradient>`, `<bold>`/`<b>`, `<italic>`/`<i>`, `<bold:false>`/`<!bold>`, `<italic:false>`/`<!italic>`, `<reset>`, `<newline>`/`<br>`, `<font:ns:key>`.
- **FORBIDDEN (Paper-only; render literally on Fabric/NeoForge):** `<hover:...>`, `<click:...>`, `<rainbow>`, `<strikethrough>`, `<underlined>`, `<obfuscated>`.

### 4.4 Valid `notifyToast` Frames & Safe `iconModel` Keys

- **Frames:** `"info"` (blue), `"goal"` / `"turn"` (green), `"challenge"` / `"victory"` (gold), `"warning"` / `"danger"` (red).
- **Safe `iconModel` keys:** `"table-generic"`, `"gamecraft-control"`, `"dice"`, `"dice-1"`..`"dice-6"`, `"solitaire-deck"`, `"uno-draw-pile"`, `"blackjack-chip-50"`, `"action-buy"`, `"action-hit"`, `"action-stand"`, `"action-deal"`, `"action-cancel"`, `"chess-move-marker"`.

### 4.5 Recommended Vanilla Sound IDs

- Move/place: `"minecraft:block.amethyst_block.place"` or `"minecraft:block.wood.place"`
- Card flip: `"minecraft:item.book.page_turn"`
- Dice roll: `"minecraft:block.bone_block.place"`
- Alert/warning: `"minecraft:block.note_block.pling"`
- Urgent countdown tick: `"minecraft:block.note_block.hat"`
- Error/timeout: `"minecraft:block.note_block.bass"`

---

## Section 5: Optional Geyser/Bedrock Companion Assets

If the user asks for custom Bedrock textures/icons alongside `gc-geyser-addon.jar`:
1. Package textures in a `.mcpack` (`manifest.json`, `textures/item_texture.json`, `textures/items/<key>.png`).
2. Emit `<module-id>.properties` using the **exact** format verified in `GameCraftGeyserExtension.java`:
   ```properties
   # <java-model-id>=<bedrock_icon_key>|<Display Name>
   mygame-piece=mygame_piece|My Game Piece
   ```
3. Instruct the server admin to copy both into `<geyser>/extensions/gamecraft/third-party/` and restart Geyser.

---

## Section 6: Pre-Completion Self-Audit Checklist (For the AI Agent)

Verify EVERY item before finishing your turn:

- [ ] `GameModuleDescriptor` passes `apiVersion = 1` as the **4th** argument (`(id, displayName, version, 1, description)`).
- [ ] `descriptor().id()` matches `^[a-z][a-z0-9-]{1,31}$` and does NOT collide with the 10 official IDs.
- [ ] `GameModule` overrides `minPlayers()`, `maxPlayers()`, `supportsComputer()`, `supportedDifficulties()`, `author()`, `supportsDrawOffer()`, `hasPrivateHands()` accurately.
- [ ] `onPlayerAction` reads `action.data().get("choice")` (NOT `parameters()`), re-validates turn ownership, bounds, and legality, and never throws on malformed input.
- [ ] `onLoad` uses `context.dataFolder()` (NOT `dataDirectory()`) and reads YAML integer settings via `cfg.getInt(...)` (NOT `cfg.getLong(...)`).
- [ ] All gameplay UI goes through `services.boards().publish(...)` (zero reliance on `services.menus()`).
- [ ] Turn-based human turns pass the active human's non-null `UUID` as `privatePlayerId`.
- [ ] `status.description().size() <= 12`, clickable actions per turn `<= 12`, and zero raw MiniMessage tags inside `MenuOption` title/description.
- [ ] Seat resolution uses `session.seatOf(playerId)` (supports non-zero `human-seat-order`).
- [ ] Bot turns compute off-thread (`runAsync`), pause `bot-delay-ms` (allowing `0` in tests), re-check `IN_PROGRESS` + `turnVersion`, and apply on main (`runGlobal`).
- [ ] `session.end(...)` is NEVER called while holding `synchronized (match)`.
- [ ] `onSessionEnd` clears the board & cancels session futures; `onDisable` shuts down all private daemon executors.
- [ ] All dynamic/player names are escaped with `replace("\\", "\\\\").replace("<", "\\<")` and only cross-platform MiniMessage tags + registered 64 icons are used.
- [ ] All 10 mandatory JUnit 5 tests exist and pass (`./gradlew clean test jar` exits 0 with zero `-Xlint:all` warnings).
- [ ] JAR inspection confirms: `META-INF/services/io.github.tis199.gamecraft.api.GameModule` present, `io/github/tis199/gamecraft/api/` ABSENT, no `META-INF/*.SF|DSA|RSA`, zero forbidden platform imports, and class bytecode major version **65** (Java 21).
