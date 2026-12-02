# Advanced Patterns, Concurrency, Security, Testing & Publishing

Once your first module compiles and runs, this guide covers everything you need to build **multiplayer-grade, Folia-safe, cheat-resistant, leak-free** 3rd-party GameCraft modules and publish them cleanly for Paper, Folia, Fabric, and NeoForge servers.

---

## Table of Contents

1. [Concurrency, Locking & Folia Thread Safety](#1-concurrency-locking--folia-thread-safety)
2. [Designing Paced, Readable Computer Bots & AI](#2-designing-paced-readable-computer-bots--ai)
3. [Multi-Player Games (3–10 Seats), Seat Mapping & Graceful Forfeits](#3-multi-player-games-310-seats-seat-mapping--graceful-forfeits)
4. [Persistent Module Data with `StorageService` & `dataFolder`](#4-persistent-module-data-with-storageservice--datafolder)
5. [Security, Input Validation & Hot-Reload Hygiene](#5-security-input-validation--hot-reload-hygiene)
6. [Comprehensive Testing Patterns](#6-comprehensive-testing-patterns)
7. [Troubleshooting & Common Pitfalls](#7-troubleshooting--common-pitfalls)
8. [Packaging, Checksums & Publishing Your Module](#8-packaging-checksums--publishing-your-module)

---

## 1. Concurrency, Locking & Folia Thread Safety

GameCraft runs on **Paper** (single main tick thread), **Folia** (multi-threaded regionized tick threads + global region thread + entity threads), **Fabric**, and **NeoForge**. Following these exact concurrency rules ensures your module never deadlocks, throws `ConcurrentModificationException`, or drops server TPS:

### 1.1 Where Every Callback Runs

| Callback | Thread Context | Rule |
| :--- | :--- | :--- |
| `onLoad`, `onEnable`, `onDisable` | Startup/shutdown or reload command thread | Keep fast; never perform synchronous HTTP downloads here! |
| `onSessionStart(session)` | Caller / main / region thread | Initialize state quickly; push heavy puzzle/map generation onto `scheduler.runAsync(...)` if it takes > 10ms. |
| `onPlayerAction(action)` | Synchronized per `GameSession` (`GameSessionImpl.sendAction` / `ModSession.sendAction`), invoked from global/main thread | **Never block** (no `Thread.sleep`, no synchronous disk/network/AI I/O). |
| `onPlayerForfeit(session, playerId)` | Player quit / death / command thread | Synchronize against your `MatchState`, update seats quickly, return `true` or `false`. |
| `onSessionEnd(session)` | Invoked synchronously inside `session.end(...)` or `session.cancel()`! | **CRITICAL:** Because `session.end(...)` calls `onSessionEnd(session)` synchronously on the same thread, **always release your `synchronized (match)` lock BEFORE calling `session.end(...)`**! |

### 1.2 The Gold-Standard Locking Pattern

Store all active matches in a `ConcurrentHashMap<UUID, MatchState>` keyed by `session.sessionId()`, and lock **only on the individual `MatchState`** (never a single lock across the whole module!):

```java
boolean shouldEnd = false;
UUID winnerUuid = null;
String winnerName = null;

synchronized (match) {
    if (session.state() != GameSessionState.IN_PROGRESS) return;
    // 1. Validate turn & mutate pure Java state quickly inside the lock
    ...
    if (match.isFinished()) {
        shouldEnd = true;
        winnerUuid = match.winnerUuid();
        winnerName = match.winnerName();
    }
}

// 2. Perform messaging, sounds, publish(), and session.end(...) OUTSIDE the lock!
if (shouldEnd) {
    publishScene(match);
    session.end(winnerUuid, winnerName);
} else {
    publishScene(match);
}
```

Why this pattern never deadlocks:
- Different tables/matches never contend with each other.
- Calling `session.end(...)` outside `synchronized (match)` guarantees `onSessionEnd(session)` can freely acquire `synchronized (match)` or cancel futures without lock inversion.
- Calling `services.boards().publish(...)` outside the lock keeps lock hold times in the low microseconds.

### 1.3 Never Block Server Threads

- **Forbidden on server threads:** `Thread.sleep(...)`, `future.join()`, `future.get()`, `HttpClient.send(...)`, `Files.readString(...)` on large files, deep minimax search (> 15ms).
- **Use instead:** `services.scheduler().runAsync(...)` for computation/I/O, then hop back with `services.scheduler().runGlobal(...)` (always re-checking `session.state() == GameSessionState.IN_PROGRESS` and a `turnVersion` counter!).

---

## 2. Designing Paced, Readable Computer Bots & AI

One of the most common mistakes in multiplayer board games is **instant bot chains**: when 3 bots take turns in 1 millisecond, human players have no idea who rolled what, who played which card, or why their turn suddenly came back!

### 2.1 The 3-Step Paced Bot Pattern (Used by UNO, Ludo & Monopoly)

1. **Announce Thinking**: When it becomes a bot's turn, publish a scene with `privatePlayerId = null`, title `"Bot Nova is thinking..."`, and zero clickable options so players see who is acting.
2. **Compute Off-Thread + Pause**:
   - Snapshot the immutable board state inside `synchronized (match)` along with a monotonic `long expectedTurnVersion = match.turnVersion`.
   - Compute the bot's move on `services.scheduler().runAsync(...)`.
   - Schedule the move application after `botDelayMs` (e.g. `1200`–`1500ms`, configurable in `gamecraft-defaults.yml`!) on your module's daemon `ScheduledExecutorService`, hopping back onto `services.scheduler().runGlobal(...)`.
   - For multi-step turns (like Roll Dice → Move Token, or Roll → Buy → End Turn), insert a second `botStepDelayMs` (`1000`–`1200ms`) between each step!
3. **Re-Validate & Attribute Clearly**:
   - Inside `synchronized (match)`, verify `session.state() == GameSessionState.IN_PROGRESS && match.turnVersion == expectedTurnVersion`.
   - Apply the move, increment `match.turnVersion`, and broadcast **who did what** via:
     - `session.broadcastPersonalized(...)` (chat log with distinct bot name & color)
     - `session.notifyToast(...)` (top-right toast with matching icon)
     - `session.playSound(...)` (distinct audio cue)
     - Persistent `"Last: Bot Nova played Red 7"` line in `status.description()` and TabList!

### 2.2 Optional LLM Integration via `AiService`

Want an optional LLM-powered opponent (e.g. trivia host, word game bot, or commentary)? Always check `isEnabled()` and enforce strict validation + offline fallback:

```java
AiService ai = services.ai();
if (ai != null && ai.isEnabled()) {
    AiRequest req = new AiRequest(
        "You are a concise board-game opponent. Reply ONLY with a single legal move token from the provided list.",
        "Board:\n" + boardText + "\nLegal moves: " + String.join(", ", legalMoves),
        0.3,
        16
    );
    ai.generate(req).whenComplete((response, err) -> {
        String chosen = (err == null && response != null)
                ? extractLegalMove(response.text(), legalMoves)
                : null;
        if (chosen == null) {
            chosen = deterministicFallbackMove(legalMoves);
        }
        final String finalMove = chosen;
        services.scheduler().runGlobal(() -> applyBotMove(match, seat, finalMove, expectedVersion));
    });
} else {
    // Fabric, NeoForge, or Paper with ai.enabled: false -> always use local deterministic AI!
    services.scheduler().runAsync(() -> {
        String move = deterministicFallbackMove(legalMoves);
        services.scheduler().runGlobal(() -> applyBotMove(match, seat, move, expectedVersion));
    });
}
```

> **Never trust LLM output verbatim:** Always verify `legalMoves.contains(parsedMove)` and fall back to a deterministic move on timeout, HTTP error, or hallucinated text.

---

## 3. Multi-Player Games (3–10 Seats), Seat Mapping & Graceful Forfeits

### 3.1 Always Map Seats via `session.seatOf(UUID)`

Never assume `session.players().get(0)` is always Seat `0`! Hosts can pick non-zero seats (serialized in `session.properties().get("human-seat-order")`). Build a seat table in `onSessionStart`:

```java
UUID[] seatOwners = new UUID[session.totalPlayers()]; // null entry = computer bot seat!
for (UUID humanId : session.players()) {
    int seat = session.seatOf(humanId);
    if (seat >= 0 && seat < seatOwners.length) {
        seatOwners[seat] = humanId;
    }
}
```

### 3.2 Implementing `onPlayerForfeit(GameSession session, UUID playerId)`

When a player types `/gc forfeit`, disconnects, or dies inside a match:
- **1-human vs CPU**: GameCraft ends the match with `session.end(null, "Computer")`.
- **2-human PvP**: GameCraft awards the win to the remaining human via `session.end(otherPlayerUuid)`.
- **3+ human match (`session.players().size() >= 3`)**: GameCraft calls **`module.onPlayerForfeit(session, playerId)` FIRST!**

You have two great strategies for 3+ player games:

**Strategy A — Eliminate Seat & Continue Match** (best for Monopoly, Ludo, Battle Royale):
```java
@Override
public boolean onPlayerForfeit(GameSession session, UUID playerId) {
    MatchState match = matches.get(session.sessionId());
    if (match == null) return false;

    int remainingActive;
    int lastSurvivorSeat = -1;
    boolean wasTheirTurn;
    synchronized (match) {
        int seat = match.seatOfHuman(playerId);
        if (seat < 0 || match.eliminated[seat]) return false;
        match.eliminated[seat] = true;
        match.seatOwners[seat] = null;
        wasTheirTurn = (match.currentSeat == seat);

        remainingActive = 0;
        for (int s = 0; s < match.totalSeats; s++) {
            if (!match.eliminated[s]) {
                remainingActive++;
                lastSurvivorSeat = s;
            }
        }
        if (remainingActive >= 2 && wasTheirTurn) {
            match.advanceToNextActiveSeat();
            match.turnVersion++;
        }
    }

    if (remainingActive <= 1) {
        // Only 1 survivor left -> crown them immediately!
        UUID winner = lastSurvivorSeat >= 0 ? match.seatOwners[lastSurvivorSeat] : null;
        String winnerName = winner != null ? session.playerName(winner) : "Bot " + lastSurvivorSeat;
        session.end(winner, winnerName);
        return false;
    }

    // Match continues for remaining players! GameCraft detaches ONLY playerId & restores their inventory.
    publishAndScheduleBot(match);
    return true;
}
```

**Strategy B — Convert Leaving Human to a Bot** (best for UNO, card games, team games):
- Set `match.seatOwners[seat] = null` (so that seat becomes bot-controlled), keep playing as long as at least **1 human** remains active in the match, and return `true`! (If zero humans remain, return `false` so GameCraft terminates the match cleanly.)

### 3.3 Accurate Winner Reporting for ELO & Leaderboards

| Outcome | Call to Make | Effect on Stats, ELO & DiscordSRV |
| :--- | :--- | :--- |
| Human player wins | `session.end(winnerUuid)` | Winner gets `+1 win`, other humans get `+1 loss`, PvP ELO updates (if `!isComputerOpponent() && players().size() >= 2`), Victory Title + Toast + DiscordSRV embed fire! |
| Computer bot wins | `session.end(null, "Bot Atlas")` | Displays `"Bot Atlas won <Game>!"`, humans get `+1 loss` against CPU, PvP ELO is untouched. |
| Draw / stalemate | `session.end(null)` | Records `+1 draw` for all humans (for matches lasting `>= 5` seconds). |

---

## 4. Persistent Module Data with `StorageService` & `dataFolder`

### When to Use Which

- **Use `context.services().storage()` (`StorageService`)** for structured player/server records (custom per-player puzzle progress, daily challenges, unlockables, custom leaderboards). On Paper networks using MariaDB, `StorageService` automatically synchronizes across all lobbies!
- **Use `context.dataFolder()` (`Path`)** for local files (cached assets, external engine binaries, debug exports). Never trust user input inside file paths (`resolve` + `.normalize().startsWith(dataFolder)`!).

### Non-Blocking `StorageService` Example

```java
private static final String NAMESPACE = "connect-four"; // Always use your module ID (<= 64 chars)

public void saveHighScoreAsync(UUID playerId, int bestMoves) {
    String key = "best:" + playerId; // <= 191 chars
    byte[] bytes = Integer.toString(bestMoves).getBytes(StandardCharsets.UTF_8);
    services.storage().put(NAMESPACE, key, bytes)
            .exceptionally(err -> {
                // Log gracefully; never crash the game on transient storage errors
                return null;
            });
}

public void loadHighScoreAsync(UUID playerId, IntConsumer callbackOnMain) {
    services.storage().get(NAMESPACE, "best:" + playerId)
            .thenAccept(opt -> {
                int best = opt.map(b -> {
                    try {
                        return Integer.parseInt(new String(b, StandardCharsets.UTF_8).trim());
                    } catch (NumberFormatException ignored) {
                        return -1;
                    }
                }).orElse(-1);
                services.scheduler().runGlobal(() -> callbackOnMain.accept(best));
            })
            .exceptionally(err -> null);
}
```

---

## 5. Security, Input Validation & Hot-Reload Hygiene

Server operators run your JAR inside their Minecraft JVM — treat security and lifecycle cleanliness as first-class engineering requirements:

1. **Treat Every `GameAction` as Untrusted Input**:
   - Even though `GameBoardService` checks `isValidChoice(...)`, **always re-verify inside `onPlayerAction`**:
     - `session.state() == GameSessionState.IN_PROGRESS`
     - `action.playerId()` owns the current active seat (or is eligible to act in simultaneous games)
     - Parsed indices (`row`, `col`, `cardIndex`) are strictly within array bounds
     - The move is legal in the current board phase (preventing double-submission races!)
2. **Escape All Dynamic Text Before MiniMessage**:
   - Always escape `session.playerName(id)`, room labels, or user strings with `.replace("\\", "\\\\").replace("<", "\\<")`.
   - Never construct SQL, shell commands, or file paths from player names or action strings.
3. **Zero Static Mutable State Across Reloads & Zero Thread Leaks**:
   - When an admin runs `/gc modules reload`, GameCraft calls `onDisable()` and closes your `URLClassLoader`.
   - **Never** leave non-daemon threads or running `ScheduledExecutorService`s alive after `onDisable()`!
   - Always create private executors with `t.setDaemon(true)` and call `executor.shutdownNow()` inside `onDisable()`.
   - Clear every `Map` holding `GameSession` references in `onSessionEnd(session)` and `onDisable()`.
   - Never cache Bukkit `Player`, `World`, or `Entity` references (and since you only depend on `gamecraft-api`, you can't anyway!).
4. **Stay Under the 30 KB Scene Payload Budget**:
   - Keep `MenuOption` counts compact and `description` lines concise so serialized `gamecraft:scene` JSON stays well below `30,000` UTF-8 bytes.
5. **Respect Config Bounds**:
   - Clamp owner-editable YAML integers (`Math.max(min, Math.min(max, cfg.getInt(...)))`) so a typo like `rows: 9999` or `bot-delay-ms: -50` cannot crash your module or allocate gigabytes of RAM!

---

## 6. Comprehensive Testing Patterns

Before publishing any release, verify your module across **5 automated test categories**:

1. **`ServiceLoader` Discovery Test**: Load your module via `ServiceLoader.load(GameModule.class)` and assert `descriptor().id()` matches `^[a-z][a-z0-9-]{1,31}$` and `apiVersion() == 1`.
2. **Rules & Edge-Case Tests**:
   - Legal moves, illegal moves, out-of-bounds action parameters (`choice = "col:99"`, `choice = "col:abc"`, `choice = ""`), and out-of-turn clicks.
   - Win detection (every win condition), draw detection, and mutual draw offer / cancellation on next move.
   - Custom seat ordering (`session.properties()` containing `"human-seat-order": "1"` so the human plays second!).
3. **Bot & Concurrency Tests**:
   - Run 50+ simulated full bot-vs-bot or human-vs-bot matches to guarantee zero infinite loops, zero `IllegalStateException`s, and clean termination.
   - Fire rapid duplicate actions from multiple threads to verify per-match synchronization prevents double moves.
4. **Timer & Forfeit Tests**:
   - Verify `MatchTimerConfig` parsing (`PER_MOVE`, `PLAYER_CLOCK`, `MATCH_LIMIT`) and every `TimeoutBehavior` (`ELIMINATE`, `AUTO_MOVE`, `SKIP_TURN`).
   - For 3+ player modules, verify `onPlayerForfeit` returns `true` when >= 2 seats remain and ends the match cleanly when 1 remains.
5. **Clean Packaging Inspection** (run on your built JAR!):
   ```bash
   jar tf build/libs/connect-four.jar
   ```
   Verify:
   - `META-INF/services/io.github.tis199.gamecraft.api.GameModule` IS present.
   - `gamecraft-defaults.yml` IS present (if you ship defaults).
   - `io/github/tis199/gamecraft/api/` is **NOT** present! (Must NEVER shade `gamecraft-api`!)
   - No `META-INF/*.SF`, `*.DSA`, or `*.RSA` signature files from shaded dependencies.
   - Class bytecode major version is **65** (Java 21):
     ```bash
     javap -v -cp build/libs/connect-four.jar com.example.connectfour.ConnectFourModule | grep "major version"
     # Expected: major version: 65
     ```

---

## 7. Troubleshooting & Common Pitfalls

| Symptom / Log Message | Root Cause | Exact Fix |
| :--- | :--- | :--- |
| `/gc modules thirdparty` shows `BLOCKED_THIRD_PARTY_OFF` | `modules.third-party.enabled` is `false` (secure default) | Run `/gc thirdparty enable` or set `modules.third-party.enabled: true` in `config.yml` and run `/gc modules reload`. |
| `/gc modules thirdparty` shows `BLOCKED_NOT_ALLOWLISTED` | `modules.third-party.allowed-ids` is non-empty and doesn't list your ID | Run `/gc thirdparty allow <your-id>` (or clear `allowed-ids: []`). |
| `/gc modules thirdparty` shows `BLOCKED_BY_LIST` | Your ID is in `modules.third-party.blocked-ids` | Run `/gc thirdparty unblock <your-id>`. |
| `JAR contains no GameModule ServiceLoader provider` | Missing/misspelled `META-INF/services/io.github.tis199.gamecraft.api.GameModule` or class lacks a `public` no-arg constructor | Verify exact file path inside JAR with `jar tf your.jar`, no `.txt` extension, no UTF-8 BOM, and add `public MyModule() {}`. |
| `ClassCastException` or `ServiceConfigurationError: ... not a subtype` | You accidentally used `implementation` instead of `compileOnly` for `gamecraft-api` and shaded API classes into your JAR | Switch to `compileOnly`, exclude `io/github/tis199/gamecraft/api/**` from ShadowJar, and rebuild. |
| `UnsupportedClassVersionError: class file version 69.0` on MC `1.21.11` | Compiled with JDK 25 without `options.release.set(21)` | Add `options.release.set(21)` in Gradle (or `<maven.compiler.release>21</maven.compiler.release>` in Maven). |
| `Invalid module id '...'` | `descriptor().id()` doesn't match `^[a-z][a-z0-9-]{1,31}$` | Use lowercase letters, digits, and hyphens only, starting with a letter, 2–32 chars (e.g. `"connect-four"`). |
| `API_MISMATCH: Requires GameCraft API v...` | `descriptor().apiVersion()` > `1` | Set `apiVersion` to `1` in `GameModuleDescriptor`. |
| `Duplicate GameCraft module id '...'` | Two JARs declare the same ID (or you reused an official ID like `"chess"`) | Pick a unique module ID and remove duplicate JAR versions from `modules/` and `modules/third-party/`. |
| Hotbar Slots 4–8 work on Paper but are empty on Fabric/NeoForge | Called `boards().publish(session, null, ...)` instead of passing active player's UUID | Pass the active human player's `UUID` as `privatePlayerId` on turn-based games! |
| `services.menus().open(...)` does nothing on Fabric/NeoForge | `MenuService` is a no-op on Fabric/NeoForge (`ModGameEngine`) | Render all gameplay options through `services.boards().publish(...)` instead! |
| YAML integer settings ignore edits on Paper | Used `cfg.getLong("key", ...)` against unquoted YAML number (`getLong` delegates to `getString`, which returns empty for non-String YAML nodes on Paper) | Use `cfg.getInt("key", defaultInt)` for integer settings! |
| `Game board 3D packet exceeded the client limit` | Serialized `gamecraft:scene` JSON exceeded `30,000` UTF-8 bytes | Reduce `options` count or shorten `description` lines. |
| On Windows, overwriting JAR fails while server is running | Server holds an open handle to a loaded JAR if `onDisable()` didn't close resources or a match is still open | Finish all matches, run `/gc thirdparty disable` or stop the server before replacing the JAR, and ensure `onDisable()` shuts down all executors. |

---

## 8. Packaging, Checksums & Publishing Your Module

### 8.1 Pre-Release Verification Checklist

Before uploading your module to GitHub Releases, Modrinth, or Spigot/Hangar:

- [ ] Built with Java 21 target bytecode (`major version: 65`).
- [ ] `gamecraft-api` is **NOT** bundled inside the JAR (`jar tf <mod>.jar` clean).
- [ ] Any shaded third-party libraries are relocated to your own package and their `LICENSE`/`NOTICE` files are included in `META-INF/`.
- [ ] Tested on **Paper / Folia** (Vanilla 2D Dialogs, Modded 3D Tabletop, `/gc lb <id>`, `/gc modules reload`).
- [ ] Tested on **Fabric or NeoForge** (Singleplayer with Cheats OFF, Dedicated Server-Only with Vanilla 2D client, Client+Server 3D).
- [ ] Tested Solo vs Computer (all difficulties), Multiplayer PvP, Match Timers (`/gc timer 15s`), Draw Offers (if supported), and Mid-Match Forfeit/Disconnect.
- [ ] Generated SHA-256 checksum of the exact uploaded JAR:
  ```bash
  sha256sum connect-four.jar
  ```
- [ ] *(Optional)* Bundled companion Bedrock `.mcpack` + `.properties` for `extensions/gamecraft/third-party/` if your module adds custom Bedrock icons.

### 8.2 Sample Installation Instructions for Your Module's README

Copy and adapt this snippet into your repository's `README.md` so server owners can install your game in 30 seconds:

````markdown
## Installation (GameCraft 3.3.2+, API v1)

Requires **GameCraft 3.3.2+** on **Paper/Folia**, **Fabric**, or **NeoForge** (the same single JAR works on all three!).

### Paper / Folia
1. Download `connect-four.jar` from Releases.
2. Place it in `plugins/GameCraft/modules/third-party/connect-four.jar`.
3. Enable 3rd-party modules (disabled by default in GameCraft):
   ```text
   /gc thirdparty enable
   ```
   *(Optional allowlist rule: `/gc thirdparty allow connect-four`)*
4. Run `/gc play` and select **Connect Four**!
   - Config is generated at `plugins/GameCraft/games/connect-four.yml`.

### Fabric & NeoForge (Server, Singleplayer & Open to LAN)
1. Place `connect-four.jar` in `config/gamecraft/modules/third-party/connect-four.jar`.
2. Run `/gc thirdparty enable` in-game (works in Singleplayer even with Cheats OFF!).
3. Run `/gc play` and select **Connect Four**!
   - Config is generated at `config/gamecraft/games/connect-four.yml`.
````

### 8.3 Optional Custom JSON Registry Schema

If you host a community collection of 3rd-party GameCraft modules on GitHub, you can also publish a `manifest.json` following GameCraft's schema (see [Module Release Guide](../module-release.md)):

```json
{
  "schemaVersion": 1,
  "apiVersion": 1,
  "modules": [
    {
      "id": "connect-four",
      "version": "1.0.0",
      "url": "https://github.com/YOURNAME/gc-connect-four/releases/download/v1.0.0/connect-four.jar",
      "sha256": "REPLACE_WITH_64_HEX_CHARACTERS_FROM_SHA256SUM"
    }
  ]
}
```

---

## Welcome to the GameCraft Ecosystem!

Have questions, ideas, or want to share your 3rd-party module with the community? Open a discussion or issue at **[github.com/TIS199/GameCraft](https://github.com/TIS199/GameCraft)**!
