# GameCraft for Fabric & NeoForge (Client, Server, Singleplayer & LAN)

GameCraft ships **universal server + client mods** for both **Fabric** and **NeoForge** across Minecraft `1.21.11`, `26.1.2`, `26.2`, and `26.3`.

Each mod JAR is tested and verified across all **4 deployment modes** out of the box:
1. **Client + Server (Modded Multiplayer)** — Modded Fabric or NeoForge client joins a Paper, Fabric, or NeoForge GameCraft server using protocol v1 (`gamecraft:client`, `gamecraft:scene`, `gamecraft:furniture`). Renders animated 3D tabletops, pieces, cards, casino chips, chairs, UNO hand overlay, and custom 20×20 icon Toasts, with all **221** 3D models, **64** custom pixel-art UI icons (`gamecraft:icons`), **249** country flags, and **16** Rhea 2D board sprite sheets bundled inside the JAR.
2. **Dedicated Server-Only (Vanilla Java Guests)** — Install the mod JAR on a headless Fabric or NeoForge dedicated server with zero client-only classloading (NeoForge strictly isolates client setup in `@Mod(dist = Dist.CLIENT)`). Unmodded vanilla Java clients connect and play all 10 official games (+ opt-in 3rd-party modules) in interactive **2D Rhea Dialogs**, while modded clients unlock **3D tabletops** and can hot-swap via `/gc mode 2d|3d|auto`.
3. **Singleplayer (Integrated Server + Local Modded Client)** — Drop the mod into `.minecraft/mods/` and place game module JARs in `.minecraft/config/gamecraft/modules/` (or download them with `/gc update module all`). GameCraft initializes modules on `SERVER_STARTING` before your local client joins, retries the local 3D `hello` handshake automatically, and grants the Singleplayer world owner admin access to `/gc` management commands **even when Allow Cheats is OFF**.
4. **Open to LAN (Integrated Server + Remote Modded & Vanilla Clients)** — Host a Singleplayer world and click **Open to LAN**. Modded LAN friends automatically connect in 3D tabletop mode, while vanilla LAN friends play seamlessly alongside them in 2D Rhea Dialogs.

---

## 1. Matching Artifacts

From `build/distributions/`, pick the universal JAR that matches your Minecraft version and loader:

| Minecraft Version | Fabric Universal Mod (`mods/`) | NeoForge Universal Mod (`mods/`) | Java Runtime |
| --- | --- | --- | --- |
| `1.21.11` | `gamecraft-fabric-1.21.11-3.3.2+1.21.11.jar` | `gamecraft-neoforge-1.21.11-3.3.2+1.21.11.jar` | Java 21+ |
| `26.1.2` | `gamecraft-fabric-26.1.2-3.3.2+26.1.2.jar` | `gamecraft-neoforge-26.1.2-3.3.2+26.1.2.jar` | Java 25 |
| `26.2` | `gamecraft-fabric-26.2-3.3.2+26.2.jar` | `gamecraft-neoforge-26.2-3.3.2+26.2.jar` | Java 25 |
| `26.3` | `gamecraft-fabric-26.3-3.3.2+26.3.jar` | `gamecraft-neoforge-26.3-3.3.2+26.3.jar` | Java 25 |

> **Dependencies**
> - **Fabric**: Requires **Fabric Loader** (`>=0.18.4` for `1.21.11`, `>=0.19.x` for `26.x`) and **Fabric API** for the matching Minecraft version. `gamecraft-api`, `mod-common`, and `snakeyaml` are bundled via Jar-in-Jar (`META-INF/jars/`).
> - **NeoForge**: Requires **NeoForge** (`21.11+`, `26.1+`, `26.2+`, or `26.3+`) with zero extra mod dependencies. `gamecraft-api`, `mod-common`, and `snakeyaml` are bundled via Jar-in-Jar (`META-INF/jarjar/`, tagged with `FMLModType: GAMELIBRARY`).

---

## 2. Installing on a Fabric or NeoForge Server (or Singleplayer / LAN)

1. Copy the matching universal mod JAR (`gamecraft-fabric-<mc>-*.jar` or `gamecraft-neoforge-<mc>-*.jar`) into the `mods/` directory.
2. Start once. GameCraft creates its configuration tree under `config/gamecraft/`:
   ```text
   config/gamecraft/
   ├── config.yml              <-- config-version: 4 (includes modules.third-party & ui settings)
   ├── furniture.json          <-- persistent placed tables & chairs
   ├── saved-inventories/      <-- crash-safe saved player inventories during active matches
   ├── database/               <-- player profiles, country flags, ELO & leaderboards (gamecraft-db.json)
   ├── modules/                <-- drop chess.jar, uno.jar, blackjack.jar, ... here
   │   └── third-party/        <-- opt-in 3rd-party game module JARs (disabled by default)
   ├── games/                  <-- per-game YAML configs (chess.yml, uno.yml, ludo.yml, monopoly.yml, blackjack.yml, roulette.yml, ...)
   ├── storage/                <-- module-owned key-value JSON buckets (StorageService)
   └── updates/                <-- staged core JAR downloads from /gc update core
   ```
3. Copy any or all of the **10 identical official game module JARs** (`chess.jar`, `checkers.jar`, `ludo.jar`, `chinese-checkers.jar`, `monopoly.jar`, `uno.jar`, `solitaire.jar`, `sudoku.jar`, `blackjack.jar`, `roulette.jar`) from `build/distributions/` into `config/gamecraft/modules/` (or run `/gc update module all` in-game).
4. Configure `config/gamecraft/config.yml`:
   ```yaml
   config-version: 4

   modules:
     auto-load-all: true
     enabled-games: []
     disabled-games: []
     third-party:
       enabled: false                # Opt-in! Run /gc thirdparty enable to allow modules/third-party/*.jar
       directory: third-party
       scan-main-modules-dir: true
       allow-unverified-jars: true
       allowed-ids: []
       blocked-ids: []
       extra-manifests: []

   ui:
     toasts: true
     tablist: true
     bossbar: true
     custom-emoji-textures: true
   ```
   *(With `auto-load-all: true` and `enabled-games: []`, every installed official JAR in `config/gamecraft/modules/` loads automatically unless listed in `disabled-games`. You can also run `/gc enable <module>`, `/gc disable <module>`, `/gc thirdparty enable|disable|allow|block`, `/gc modules reload`, and `/gc reload` in-game as a server operator or Singleplayer world owner. To build your own 3rd-party module, see the [3rd-Party Game Module Developer Guide](game-development/README.md).)*
5. **Chess Stockfish setup**:
   - GameCraft Chess requires a real Stockfish UCI binary (no random fallback).
   - Install Stockfish (`sudo apt install stockfish` or place a Stockfish 16 binary at `config/gamecraft/games/chess/engines/stockfish-16` with `chmod +x`), then set `engine.path` in `config/gamecraft/games/chess.yml`.
6. Restart (or run `/gc reload`).

---

## 3. Cross-Loader Compatibility

All three server platforms (**Paper/Folia**, **Fabric**, and **NeoForge**) and both client mods (**Fabric** and **NeoForge**) speak the exact same JSON protocol v1 over the standard custom channels `gamecraft:client`, `gamecraft:scene`, and `gamecraft:furniture`:

| Server Platform | Fabric Client | NeoForge Client | Vanilla Java Client |
| --- | --- | --- | --- |
| **Paper / Folia** (`GameCraft.jar`) | 3D Tabletop + 2D Switch | 3D Tabletop + 2D Switch | 2D Interactive Dialogs |
| **Fabric Server / LAN** (`gamecraft-fabric-*.jar`) | 3D Tabletop + 2D Switch | 3D Tabletop + 2D Switch | 2D Interactive Dialogs |
| **NeoForge Server / LAN** (`gamecraft-neoforge-*.jar`) | 3D Tabletop + 2D Switch | 3D Tabletop + 2D Switch | 2D Interactive Dialogs |

NeoForge registers all custom payloads with `.optional()` so NeoForge clients can join vanilla or Paper/Fabric servers without handshake disconnects, and vanilla Java clients can join Fabric/NeoForge servers without needing the mod installed.

---

## 4. World Policies, Behavior Config, LuckPerms & ViaFabric

`config/gamecraft/config.yml` on Fabric & NeoForge includes the same modern server controls as Paper:
- **Per-dimension world policy (`worlds.*`)**: Set `worlds.mode: blacklist` or `whitelist` with dimension IDs (`minecraft:overworld`, `minecraft:the_nether`, `minecraft:the_end`, or modded dimensions), plus `allow-nether`, `allow-end`, and `end-match-on-world-change`.
- **Match behavior controls (`behavior.*`)**: Configure `match-cooldown-seconds`, `max-concurrent-matches`, `max-matches-per-world`, and `prevent-combat-in-match`.
- **Death & Crash-Safe Inventory Recovery**: Player inventories saved during active matches are persisted to `config/gamecraft/saved-inventories/` and restored cleanly on match end, forfeit, death/respawn, disconnect, or server restart.
- **Unified `logs/latest.log` Logging & Table Placement**: All GameCraft server and module logs bridge cleanly into Minecraft's SLF4J `logs/latest.log`. Temporary 3×3 tables use `SlabType.TOP` aligned at `origin.y = cy + 1.0` (matching Paper identically), skip already-occupied tables, and automatically try nearby fallback offsets when the spot directly ahead is occupied.
- **LuckPerms (Fabric/NeoForge)**: When LuckPerms is installed (`behavior.luckperms-enabled: true`), GameCraft reflects into LuckPerms' cached permissions for `gamecraft.use`, `gamecraft.play.<game>`, `gamecraft.bypass.world`, `gamecraft.bypass.cooldown`, and `gamecraft.admin` — falling back cleanly to vanilla operator levels (and Singleplayer world owner) when LuckPerms is absent.
- **ViaFabric / ViaVersion**: When ViaVersion/ViaFabric is detected (`behavior.viaversion-enabled: true`), legacy `< 1.21.6` clients seamlessly receive clickable chat Lobby/Setup/Board menus instead of unsupported 1.21.6 Dialogs.

---

## 5. Commands & Permissions

Commands are identical to Paper (`/gc` or `/gamecraft`):

- **Player commands** (all players):
  - `/gc play` (or `/gc menu`) — Opens the native Minecraft GameCraft Lobby Dialog (prompts country flag on first play)
  - `/gc play <game> [solo|computer|room] [difficulty] [seats]` — Opens game setup dialog (with host casino rules for Blackjack!) or launches directly
  - `/gc mode [2d|3d|auto]` — Switch between 2D Dialogs and 3D Tabletops (modded Java; unmodded plays 2D automatically)
  - `/gc flag [country]` — Open the 249-country flag picker GUI or set your GameCraft-only country flag
  - `/gc leaderboard [game] [elo|wins|winrate|streak]` (`/gc lb`, `/gc top`) & `/gc stats [player]` — Database-backed ELO/Win leaderboards and profiles
  - `/gc chat [match|global]` — Toggle standalone private Match Chat vs. Global Chat during multiplayer matches (`!msg` escapes to global)
  - `/gc news`, `/gc pack`, `/gc clientmod` — Manifest announcements, Java resource pack re-prompt, and 3D client mod download links
  - `/gc room`, `/gc invite [player]`, `/gc accept [host]`, `/gc start`, `/gc cancel` — Multiplayer waiting room management
  - `/gc timer [spec] [behavior]` — Configure room match clocks (e.g. `unlimited`, `5+3`, `30s`, `5m` with `eliminate`, `auto-move`, `skip-turn`, or `draw-card`)
  - `/gc sit`, `/gc stand`, `/gc forfeit`, `/gc status`, `/gc modules [list|official|thirdparty|info <id>]`, `/gc help`
- **Admin commands** (requires operator / gamemaster permission level 2+, or Singleplayer world owner):
  - `/gc modules reload` — Reload official and enabled 3rd-party modules
  - `/gc thirdparty [status|list|enable|disable|allow <id>|block <id>|unblock <id>|reload]` — Manage opt-in 3rd-party game modules
  - `/gc update [check|core [ver]|module <id|all> [ver]]` — Check `manifest.xml` and download core updates (`config/gamecraft/updates/`) or game module JARs (`config/gamecraft/modules/`)
  - `/gc reload`, `/gc enable <module>`, `/gc disable <module>`
  - `/gc furniture table <game>`, `/gc furniture chair [game]`
  - `/gc furniture give table|chair <game> [player]`, `/gc furniture remove`
