# GameCraft 3rd-Party Game Module Developer Guide

Welcome to the complete developer documentation for building **3rd-party game modules** on **GameCraft** (`API v1`, GameCraft `3.3.2+`).

GameCraft's core is deliberately game-agnostic: **not a single game is hardcoded into Paper, Fabric, or NeoForge**. All 9 official games (`chess`, `checkers`, `ludo`, `chinese-checkers`, `monopoly`, `uno`, `solitaire`, `sudoku`, `blackjack`) — and **your custom 3rd-party games** — run through the exact same pure-Java Service Provider Interface (`gamecraft-api`).

Write **one pure-Java JAR** with zero Bukkit, Paper, Spigot, Fabric, NeoForge, or NMS dependencies, and your game runs identically across:

- **Paper & Folia** dedicated servers (`1.21.11` – `26.3`)
- **Fabric** universal servers, clients, Singleplayer, and Open to LAN (`1.21.11`, `26.1.2`, `26.2`, `26.3`)
- **NeoForge** universal servers, clients, Singleplayer, and Open to LAN (`1.21.11`, `26.1.2`, `26.2`, `26.3`)
- **Vanilla Java Edition clients** (zero-mod interactive 2D Dialogs)
- **Modded Java Edition clients** (3D tabletops with clickable tabletop pads & live 2D/3D switching)
- **Bedrock Edition clients** via Geyser & Floodgate (Cumulus `SimpleForm` UIs & Geyser-translated Dialogs)
- **Legacy Java Edition clients** (`1.8.x` – `1.21.5`) via ViaVersion / ViaBackwards / ViaRewind (clickable chat menus)

---

## Documentation Map — Choose Your Reading Path

| Guide | What You Will Learn | Best For |
| :--- | :--- | :--- |
| **1. [Developer Hub & Architecture](README.md)** *(this page)* | How the GameCraft SPI works, module lifecycle, security gate, free platform features, and LGPL-3.0 licensing rules | Everyone starting out |
| **2. [Step-by-Step Quickstart Tutorial](quickstart-tutorial.md)** | Full Gradle (Kotlin & Groovy) + Maven setup, `ServiceLoader` wiring, a complete production-quality **Connect Four** module (Solo vs AI + 2P PvP + Timers + Draw Offers + HUDs), JUnit 5 test suite, and live deployment on Paper & Fabric/NeoForge | Building your first working module right now |
| **3. [Complete `gamecraft-api` Reference](api-reference.md)** | Exhaustive reference for all **27** classes, interfaces, records, and enums in `io.github.tis199.gamecraft.api`, exact platform parity rules (Paper vs Fabric/NeoForge), and `session.properties()` keys | Looking up exact signatures and contracts |
| **4. [Rendering, UI, Icons, HUDs & Protocol](rendering-ui-and-protocol.md)** | How 3rd-party modules render across 2D Dialogs, 3D Tabletops, Bedrock Forms, and Legacy Chat; Hotbar slots & automatic icons; complete table of all **64** custom pixel-art emoji textures (`gamecraft:icons`); MiniMessage reference; BossBar/TabList/Toasts; Protocol v1 JSON; and custom Bedrock `.mcpack` assets | Polishing your game's visuals, UX, and cross-platform feel |
| **5. [Advanced Patterns, Testing & Publishing](advanced-patterns-and-publishing.md)** | Thread safety & Folia scheduling, paced non-blocking bots, custom monotonic timers, 3+ player forfeit handling, `StorageService` persistence, anti-cheat validation, classloader hot-reload hygiene, troubleshooting table, and publishing/distribution checklists | Shipping a rock-solid, public-ready module |
| **6. [AI Coding Agent Playbook](ai-agent-guide.md)** | Self-contained specification for AI coding agents (Antigravity, Claude Code, Codex, Cursor, Copilot) with 20 hard anti-hallucination invariants, verbatim API signatures, 8-phase autonomous execution workflow, drop-in `GameClock`, 10 mandatory tests & JAR/bytecode audits (ready to use as `AGENTS.md` / `CLAUDE.md`) | AI coding agents generating modules autonomously |

---

## What Your 3rd-Party Module Gets For Free

When a server loads your `GameModule` JAR, GameCraft automatically integrates your game into the entire platform ecosystem — **with zero extra code from you**:

1. **Lobby & Match Setup UI (`/gc play`)**: Your game appears automatically in the native Minecraft Dialog Lobby with its `displayName()`, `description()`, player count slider (`minPlayers()`..`maxPlayers()`), Solo / vs Computer / Multiplayer Room options, AI difficulty selector (`supportedDifficulties()`), and Match Timer presets.
2. **Waiting Rooms & Cross-Server Invites**: Players can create rooms for your game, invite local or cross-server Velocity/BungeeCord players (`/gc invite`), configure timers (`/gc timer`), and start when ready.
3. **Physical 3×3 Tables & Chairs**: GameCraft automatically binds nearby tables or spawns temporary protected 3×3 tables (`table-generic` / `chair-generic`) that revert cleanly on match end — and automatically switches to a virtual anchor inside WorldGuard-protected spawns.
4. **4-Client Automatic Rendering**: Calling `services.boards().publish(...)` dispatches simultaneously to Vanilla Java 2D Dialogs, Modded 3D Tabletops (up to 12 clickable tabletop pads), Bedrock Cumulus Forms, and Legacy ViaVersion Chat — plus automatic Hotbar controls (Slots 1–8).
5. **Inventory Protection & Match Safety**: GameCraft snapshots and clears player inventories on start (persisted crash-safely to PDC on Paper or `saved-inventories/` on Fabric/NeoForge), blocks griefing/dropping/combat/restricted commands mid-match, and restores inventories on win, forfeit, death, disconnect, or server stop.
6. **Live HUDs, 64 Custom Pixel-Art Icons & 249 Country Flags**: Use `session.updateMatchHud(...)`, `session.notifyToast(...)`, `session.sendActionBar(...)`, `session.broadcastPersonalized(...)`, and standard Unicode emojis — GameCraft renders crisp 16×16 `gamecraft:icons` textures (with automatic safe fallbacks on Bedrock/legacy/console) and player country flags automatically.
7. **ELO, Stats & Leaderboards (`/gc lb <your-id>`, `/gc stats`)**: Whenever you call `session.end(winnerUuid)` (or `session.end(null, "Bot Name")` / `session.end(null)`), GameCraft automatically calculates PvP ELO, updates wins/losses/draws/streaks in SQLite WAL, MariaDB, or `gamecraft-db.json`, and exposes your game on leaderboards.
8. **Modern Paper Ecosystem Hooks**:
   - **PlaceholderAPI**: `%gamecraft_elo_<your-id>%`, `%gamecraft_wins_<your-id>%`, `%gamecraft_winrate_<your-id>%`, `%gamecraft_top_<your-id>_1_name%`, `%gamecraft_current_game%` all work automatically!
   - **LuckPerms**: Fine-grained `gamecraft.play.<your-id>` permission and live `gamecraft:game=<your-id>` context work automatically!
   - **DiscordSRV**: Match completions and win-streak milestones post styled Discord embeds automatically!
   - **Private Match Chat & VentureChat**: Multiplayer matches automatically isolate participants into private Match Chat with zero DiscordSRV leaks!
   - **Per-Game World Restrictions**: Admins can restrict your game to specific worlds under `worlds.per-game-worlds.<your-id>` in Paper's `config.yml`.

---

## Architecture & Module Lifecycle

Every GameCraft core (Paper/Folia, Fabric, and NeoForge) loads modules through an isolated `URLClassLoader` whose parent is `GameModule.class.getClassLoader()` and discovers implementations using Java's standard `java.util.ServiceLoader`.

```mermaid
flowchart TD
    A["Server Startup or /gc modules reload"] --> B["Scan modules/ & modules/third-party/ for *.jar"]
    B --> C{"Official ID or 3rd-Party?"}
    C -->|3rd-Party| D{"Security Gate Checks<br/>1. enabled == true<br/>2. scan-main-modules-dir<br/>3. not in blocked-ids<br/>4. allowed-ids empty or contains id"}
    D -->|Blocked| E["Record BLOCKED status<br/>Close URLClassLoader"]
    C -->|Official| F{"Enabled in config?"}
    F -->|Disabled| E
    D -->|Allowed| G["Validate id regex & apiVersion <= 1"]
    F -->|Enabled| G
    G -->|Invalid / Duplicate| E
    G -->|Valid| H["Extract gamecraft-defaults.yml -> games/<id>.yml<br/>Create data dir -> games/<id>/"]
    H --> I["module.onLoad(GameModuleContext)"]
    I --> J["module.onEnable()"]
    J --> K["Module Live in /gc play, /gc lb, PAPI & LuckPerms"]
    K --> L["Player Starts Match -> module.onSessionStart(session)"]
    L --> M["Loop: publish() -> Player Click/Hotbar -> onPlayerAction(action)"]
    M -->|3+P Player Leaves| N["module.onPlayerForfeit(session, playerId)"]
    N -->|Returns true| M
    N -->|Returns false| O["session.end(...)"]
    M -->|Win / Draw / Timeout / Forfeit| O
    O --> P["module.onSessionEnd(session) + Cleanup HUD/Table/Inventory"]
    P --> K
    K --> Q["Server Shutdown or /gc modules reload (0 active matches)"]
    Q --> R["module.onDisable() & URLClassLoader.close()"]
```

### Key Architectural Rules

1. **Zero Platform Dependencies**: Compile ONLY against `gamecraft-api-3.3.2.jar` (`compileOnly` in Gradle, `<scope>provided</scope>` in Maven) and standard Java 21 libraries. Never import `org.bukkit.*`, `io.papermc.*`, `net.minecraft.*`, `net.fabricmc.*`, or `net.neoforged.*`.
2. **Never Shade `gamecraft-api`**: Packaging `io.github.tis199.gamecraft.api.*` inside your module JAR causes classloader split / `ClassCastException` errors when `ServiceLoader` instantiates your module.
3. **Target Java 21 Bytecode (`--release 21`)**: Paper `1.21.11`, Fabric `1.21.11`, and NeoForge `1.21.11` run on Java 21, while `26.x` runs on Java 25. Compiling with `--release 21` guarantees your single JAR runs on **both** Java 21 and Java 25 servers.
4. **Always Publish State via `GameBoardService`**: Use `services.boards().publish(...)` for gameplay state and actions — it is the single cross-platform rendering pipeline that works identically across Paper, Folia, Fabric, NeoForge, 2D Dialogs, 3D Tabletops, Bedrock Forms, and Legacy Chat.
5. **Respect the Security Gate**: All 3rd-party modules are opt-in by design (`modules.third-party.enabled: false` by default). Tell server admins to place your JAR in `modules/third-party/` and run `/gc thirdparty enable`.

---

## How Server Admins Install & Manage Your 3rd-Party Module

Knowing the admin experience helps you write clear installation instructions and debug faster:

| Platform | Default 3rd-Party JAR Folder | Generated Config File | Module Data Folder |
| :--- | :--- | :--- | :--- |
| **Paper / Folia** | `plugins/GameCraft/modules/third-party/` | `plugins/GameCraft/games/<id>.yml` | `plugins/GameCraft/games/<id>/` |
| **Fabric / NeoForge** *(Server, Singleplayer, LAN)* | `config/gamecraft/modules/third-party/` | `config/gamecraft/games/<id>.yml` | `config/gamecraft/games/<id>/` |

Admin commands for testing and managing your module:

```text
/gc thirdparty status              # Check whether 3rd-party loading is enabled + allow/block lists
/gc thirdparty enable              # Enable 3rd-party modules (persists to config.yml & reloads)
/gc thirdparty disable             # Disable 3rd-party modules
/gc thirdparty allow <id>          # Add module ID to allowed-ids allowlist
/gc thirdparty block <id>          # Add module ID to blocked-ids blocklist
/gc thirdparty unblock <id>        # Remove module ID from blocked-ids
/gc modules thirdparty             # List all discovered 3rd-party modules & their load status
/gc modules info <id>              # Inspect version, author, origin, JAR filename & status note
/gc modules reload                 # Hot-reload modules safely when 0 matches are active!
```

> **Hot-Reload Tip for Development:** Because `/gc modules reload` (and `/gc thirdparty reload`) cleanly calls `onDisable()`, closes your module's `URLClassLoader`, and reloads JARs from disk whenever zero matches are active, you can rebuild your JAR, overwrite it in `modules/third-party/`, and run `/gc modules reload` **without restarting your test server**! (Make sure your `onDisable()` shuts down any background threads you spawned so Windows releases the JAR file lock cleanly.)

---

## Licensing (LGPL-3.0)

GameCraft is licensed under the **[GNU Lesser General Public License v3.0 (LGPL-3.0)](../../LICENSE)**.

Because your external module links only against the `gamecraft-api` interface at runtime (as a separate JAR loaded via `ServiceLoader`):
- You may release your 3rd-party game module under **any license you choose** — MIT, Apache-2.0, BSD, GPL, or closed-source / proprietary.
- If you bundle any third-party Java libraries inside your module JAR (via ShadowJar / Maven Shade), include their required `LICENSE` / `NOTICE` files inside your JAR's `META-INF/`.
- You may **not** strip or misrepresent GameCraft's own notices if you redistribute GameCraft core binaries alongside your module.

---

## Next Step

Ready to build your first module? Jump straight into the **[Step-by-Step Quickstart Tutorial (Build Connect Four)](quickstart-tutorial.md)**!
