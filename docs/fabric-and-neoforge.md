# GameCraft for Fabric & NeoForge Servers (and Clients)

GameCraft ships **universal server + client mods** for both **Fabric** and **NeoForge** across Minecraft `1.21.11`, `26.1.2`, `26.2`, and `26.3`.

Each mod JAR works in three roles out of the box:
1. **Dedicated Fabric / NeoForge Server** — Hosts matches with **both 2D Rhea Dialog gameplay (for vanilla unmodded Java players) and 3D mod tabletops (with `/gc mode 2d|3d|auto` switching)**, standalone country flags (`[flag] PLAYER_NAME` strictly inside GameCraft), standalone multiplayer Match Chat channels, database-backed ELO/Wins Leaderboards, central `manifest.xml` updates/announcements/resource pack prompting, native Minecraft Dialog menus, 3×3 furniture & chairs, live TabList + BossBar + Toast HUDs, inventory save/restore, and loads the **exact same 8 external game module JARs** as Paper.
2. **Fabric / NeoForge Client** — Connects to **Paper**, **Fabric**, or **NeoForge** GameCraft servers interchangeably using protocol v1 (`gamecraft:client`, `gamecraft:scene`, `gamecraft:furniture`), rendering 3D animated tabletops, pieces, cards, chairs, UNO hand overlay, custom top-right Toasts, AND bundling all 200 3D models + 249 flag glyphs + 15 Rhea 2D board sprite sheets inside the JAR.
3. **Singleplayer / Open to LAN** — Drop the mod into `.minecraft/mods/` and place game module JARs in `.minecraft/config/gamecraft/modules/` to play solo or vs. Computer/LAN friends without running a separate server.

---

## 1. Matching Artifacts

From `build/distributions/`, pick the universal JAR that matches your Minecraft version and loader:

| Minecraft Version | Fabric Universal Mod (`mods/`) | NeoForge Universal Mod (`mods/`) | Java Runtime |
| --- | --- | --- | --- |
| `1.21.11` | `gamecraft-fabric-1.21.11-3.2467+1.21.11.jar` | `gamecraft-neoforge-1.21.11-3.2467+1.21.11.jar` | Java 21+ |
| `26.1.2` | `gamecraft-fabric-26.1.2-3.2467+26.1.2.jar` | `gamecraft-neoforge-26.1.2-3.2467+26.1.2.jar` | Java 25 |
| `26.2` | `gamecraft-fabric-26.2-3.2467+26.2.jar` | `gamecraft-neoforge-26.2-3.2467+26.2.jar` | Java 25 |
| `26.3` | `gamecraft-fabric-26.3-3.2467+26.3.jar` | `gamecraft-neoforge-26.3-3.2467+26.3.jar` | Java 25 |

> **Dependencies**
> - **Fabric**: Requires **Fabric Loader** (`>=0.18.x` / `>=0.19.x`) and **Fabric API** for the matching Minecraft version. `gamecraft-api`, `mod-common`, and `snakeyaml` are bundled via Jar-in-Jar (`META-INF/jars/`).
> - **NeoForge**: Requires **NeoForge** (`21.11+`, `26.1+`, `26.2+`, or `26.3+`). `gamecraft-api`, `mod-common`, and `snakeyaml` are bundled via Jar-in-Jar (`META-INF/jarjar/`).

---

## 2. Installing on a Fabric or NeoForge Server

1. Copy the matching universal mod JAR (`gamecraft-fabric-<mc>-*.jar` or `gamecraft-neoforge-<mc>-*.jar`) into the server's `mods/` directory.
2. Start the server once. GameCraft creates its configuration tree under `config/gamecraft/`:
   ```text
   config/gamecraft/
   ├── config.yml
   ├── furniture.json
   ├── modules/           <-- drop chess.jar, checkers.jar, ludo.jar, ... here
   ├── games/             <-- per-game YAML configs (including chess.yml)
   └── storage/           <-- persistent JSON key-value store for modules
   ```
3. Copy any or all of the **8 identical game module JARs** (`chess.jar`, `checkers.jar`, `ludo.jar`, `chinese-checkers.jar`, `monopoly.jar`, `uno.jar`, `solitaire.jar`, `sudoku.jar`) from `build/distributions/` into `config/gamecraft/modules/`.
4. Enable the installed module IDs in `config/gamecraft/config.yml`:
   ```yaml
   modules:
     enabled-games:
       - chess
       - checkers
       - ludo
       - chinese-checkers
       - monopoly
       - uno
       - solitaire
       - sudoku
   hud:
     toasts: true
     tablist: true
     bossbar: true
   ```
   *(You can also run `/gc enable <module>` / `/gc disable <module>` and `/gc reload` in-game as a server operator.)*
5. **Chess Stockfish setup**:
   - GameCraft Chess requires a real Stockfish UCI binary (no random fallback).
   - Install Stockfish on the server (`sudo apt install stockfish` or place a Stockfish 16 binary at `config/gamecraft/games/chess/engines/stockfish-16` with `chmod +x`), then set `engine.path` in `config/gamecraft/games/chess.yml`.
6. Restart the server (or run `/gc reload`).

---

## 3. Cross-Loader Compatibility

All three server platforms (**Paper/Folia**, **Fabric**, and **NeoForge**) and both client mods (**Fabric** and **NeoForge**) speak the exact same JSON protocol v1 over the standard custom channels `gamecraft:client`, `gamecraft:scene`, and `gamecraft:furniture`:

| Server Platform | Fabric Client | NeoForge Client |
| --- | --- | --- |
| **Paper / Folia** (`GameCraft.jar`) | Supported (3D tabletop + Toasts) | Supported (3D tabletop + Toasts) |
| **Fabric Server** (`gamecraft-fabric-*.jar`) | Supported (3D tabletop + Toasts) | Supported (3D tabletop + Toasts) |
| **NeoForge Server** (`gamecraft-neoforge-*.jar`) | Supported (3D tabletop + Toasts) | Supported (3D tabletop + Toasts) |

NeoForge registers the channels with `.optional()` so NeoForge clients can join vanilla or Paper/Fabric servers without handshake disconnects, and Fabric/NeoForge clients can join any GameCraft server seamlessly.

---

## 4. World Policies, Behavior Config, LuckPerms & ViaFabric

`config/gamecraft/config.yml` on Fabric & NeoForge includes the same modern server controls as Paper:
- **Per-dimension world policy (`worlds.*`)**: Set `worlds.mode: blacklist` or `whitelist` with dimension IDs (`minecraft:overworld`, `minecraft:the_nether`, `minecraft:the_end`, or modded dimensions), plus `allow-nether`, `allow-end`, and `end-match-on-world-change`.
- **Match behavior controls (`behavior.*`)**: Configure `match-cooldown-seconds`, `max-concurrent-matches`, `max-matches-per-world`, and `prevent-combat-in-match`.
- **LuckPerms (Fabric/NeoForge)**: When LuckPerms is installed (`behavior.luckperms-enabled: true`), GameCraft reflects into LuckPerms' cached permissions for `gamecraft.use`, `gamecraft.play.<game>`, `gamecraft.bypass.world`, `gamecraft.bypass.cooldown`, and `gamecraft.admin` — falling back cleanly to vanilla operator levels when LuckPerms is absent.
- **ViaFabric / ViaVersion**: When ViaVersion/ViaFabric is detected (`behavior.viaversion-enabled: true`), legacy `< 1.21.6` clients seamlessly receive clickable chat Lobby/Setup/Board menus instead of unsupported 1.21.6 Dialogs.

---

## 5. Commands & Permissions

Commands are identical to Paper (`/gc` or `/gamecraft`):

- **Player commands** (all players):
  - `/gc play` (or `/gc menu`) — Opens the native Minecraft GameCraft Lobby Dialog (prompts country flag on first play)
  - `/gc play <game> [solo|computer|room] [difficulty] [seats]` — Opens game setup dialog or launches directly
  - `/gc mode [2d|3d|auto]` — Switch between 2D Dialogs and 3D Tabletops (modded Java; unmodded plays 2D automatically)
  - `/gc flag [country]` — Open the 249-country flag picker GUI or set your GameCraft-only country flag
  - `/gc leaderboard [game] [elo|wins|winrate|streak]` (`/gc lb`, `/gc top`) & `/gc stats [player]` — Database-backed ELO/Win leaderboards and profiles
  - `/gc chat [match|global]` — Toggle standalone private Match Chat vs. Global Chat during multiplayer matches (`!msg` escapes to global)
  - `/gc news`, `/gc pack`, `/gc clientmod` — Manifest announcements, Java resource pack re-prompt, and 3D client mod download links
  - `/gc room`, `/gc invite [player]`, `/gc accept [host]`, `/gc start`, `/gc cancel` — Multiplayer waiting room management
  - `/gc sit`, `/gc stand`, `/gc forfeit`, `/gc status`, `/gc modules`, `/gc help`
- **Admin commands** (requires operator / gamemaster permission level 2+):
  - `/gc update [check|core [ver]|module <id|all> [ver]]` — Check `manifest.xml` and download core updates (`config/gamecraft/updates/`) or game module JARs (`config/gamecraft/modules/`)
  - `/gc reload`, `/gc enable <module>`, `/gc disable <module>`
  - `/gc furniture table <game>`, `/gc furniture chair [game]`
  - `/gc furniture give table|chair <game> [player]`, `/gc furniture remove`
