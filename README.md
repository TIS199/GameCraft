<div align="center">

<img src="docs/assets/banner.png" alt="GameCraft — Modular 2D & 3D Tabletop Games for Minecraft" width="760">

# ✦ GameCraft ✦

### **Turn Any Minecraft Server or World Into a Living Tabletop Arcade**

*Play **10 modular board, card, casino & puzzle games** in **zero-mod 2D interactive Dialogs** or **animated 3D tabletops** — with **64 custom pixel-art UI icons**, **opt-in 3rd-party game module support**, and seamless cross-play across **Paper / Folia**, **Fabric**, **NeoForge**, **Velocity / BungeeCord**, and **Geyser / Bedrock**.*

<p>
  <a href="https://github.com/TIS199/GameCraft/releases"><img src="https://img.shields.io/badge/Minecraft-1.21.11%20%E2%80%93%2026.3-2ecc71?style=for-the-badge&logo=minecraft&logoColor=white" alt="Minecraft 1.21.11 - 26.3"></a>
  <img src="https://img.shields.io/badge/Paper%20%7C%20Folia-Supported-ffb703?style=for-the-badge&logo=paper&logoColor=1a1a1a" alt="Paper and Folia">
  <img src="https://img.shields.io/badge/Fabric%20%7C%20NeoForge-Universal%20Mod-4dabf7?style=for-the-badge" alt="Fabric and NeoForge">
  <img src="https://img.shields.io/badge/Bedrock-Geyser%20%2B%20Floodgate-20c997?style=for-the-badge" alt="Bedrock Cross-Play">
  <img src="https://img.shields.io/badge/Java-21%2B%20%2F%2025-fb8500?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 21+ / 25">
  <a href="https://bstats.org/plugin/bukkit/GameCraft/35705"><img src="https://img.shields.io/badge/bStats-%2335705-9775fa?style=for-the-badge" alt="bStats 35705"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-LGPL--3.0-3b82f6?style=for-the-badge" alt="License LGPL-3.0"></a>
  <img src="https://img.shields.io/badge/Made%20in-Bangladesh-006a4e?style=for-the-badge&labelColor=f42a41" alt="Made in Bangladesh">
</p>

**[Visual Showcase](#-visual-showcase)** · **[The 10 Games](#-10-modular-games--pick-only-what-you-want)** · **[Why GameCraft](#-what-makes-gamecraft-different)** · **[Quick Start](#-quick-start)** · **[Commands & Perms](#-commands--permissions)** · **[Integrations](#-modern-ecosystem-integrations)** · **[3rd-Party Dev Docs](docs/game-development/README.md)** · **[Build](#-building-from-source--repository-layout)**

</div>

---

## ✨ Why Choose Between Vanilla Accessibility and 3D Immersion?

Most Minecraft minigame plugins force an awkward compromise: clunky chest GUIs, or mandatory client mods that lock out vanilla & Bedrock friends. **GameCraft breaks that wall.**

- **🎮 Zero-Mod 2D Interactive Dialogs (Vanilla Java)** — Unmodded players join, accept the unified resource pack, run `/gc play`, and click crisp bitmap-font boards, cards, and pieces directly inside **native Minecraft Dialogs** (*zero chest GUIs!*).
- **🧊 Animated 3D Tabletops (Optional Fabric & NeoForge Mod)** — Players with the optional universal mod see sculpted wooden 3×3 tables, auto-facing chairs, animated 3D pieces, fanned UNO hands, Blackjack casino shoes & chips, and custom headerless Toasts — working across **Client + Server**, **Dedicated Server-Only**, **Singleplayer**, and **Open to LAN**, with live mid-match 2D/3D switching (`/gc mode 2d|3d|auto`)!
- **🎨 64 Custom Pixel-Art Emoji Textures (`gamecraft:icons`)** — Every emoji and UI badge in GameCraft chat, Dialogs, BossBars, TabLists, and Toasts renders with crisp bundled 16×16 pixel-art textures instead of broken Minecraft tofu squares, with automatic clean fallbacks for Bedrock, `<1.16` clients, or declined resource packs.
- **📱 True Bedrock Cross-Play (Geyser + Floodgate)** — Bedrock players sit right beside 2D and 3D Java players via custom `.mcpack` icons, 3D tables, and native **Cumulus Forms** served automatically by `gc-geyser-addon.jar`.
- **🧩 100% Modular Pure-Java Game JARs + 3rd-Party Module Support** — Not a single game is hardcoded into the core. Paper, Folia, Fabric, and NeoForge all load the **exact same 10 official game JARs** via `ServiceLoader`, plus opt-in **3rd-party modules** (`modules.third-party.enabled: false` by default, managed via `config.yml` and `/gc thirdparty`).

---

## 📸 Visual Showcase

### One Lobby. Zero Chest GUIs. Instant Match Setup.

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/assets/lobby-menu.png" alt="GameCraft Native Dialog Lobby" width="100%">
      <br><sub><b>Native Minecraft Dialog Lobby</b> — Country flag badge, live 2D/3D switcher, invites, leaderboards &amp; all 10 official modules (+ 3rd-party)</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/assets/uno-setup-dialog.png" alt="GameCraft Match Setup Dialog" width="100%">
      <br><sub><b>Rich Match Setup</b> — Solo / vs Computer / Multiplayer rooms, seat sliders, difficulty, turn clocks &amp; timeout rules</sub>
    </td>
  </tr>
</table>

### Same Match — Vanilla 2D Dialog *vs.* Modded 3D Tabletop

Play seamlessly side-by-side, or switch views anytime with one click!

<table>
  <thead>
    <tr>
      <th align="center" width="50%">🖱️ Vanilla Java — Interactive 2D Dialog</th>
      <th align="center" width="50%">🧊 Modded Java — Animated 3D Tabletop</th>
    </tr>
  </thead>
  <tbody>
    <tr>
      <td align="center">
        <img src="docs/assets/chess-2d-toasts.png" alt="Chess 2D Board and Custom Toasts" width="100%">
        <br><sub><b>Chess (2D)</b> — Staunton sprites, hover square hints &amp; custom top-right Toasts</sub>
      </td>
      <td align="center">
        <img src="docs/assets/chess-3d-table.png" alt="Chess 3D Tabletop" width="100%">
        <br><sub><b>Chess (3D)</b> — Sculpted 3D pieces on a 3×3 framed board with live BossBar</sub>
      </td>
    </tr>
    <tr>
      <td align="center">
        <img src="docs/assets/uno-2d-hand.png" alt="UNO 2D Interactive Hand" width="100%">
        <br><sub><b>UNO (2D)</b> — Clickable green-highlighted legal cards &amp; live draw/discard piles</sub>
      </td>
      <td align="center">
        <img src="docs/assets/uno-3d-table.png" alt="UNO 3D Tabletop" width="100%">
        <br><sub><b>UNO (3D)</b> — Felt tabletop with fanned 3D cards, deck &amp; active color ring</sub>
      </td>
    </tr>
    <tr>
      <td align="center">
        <img src="docs/assets/sudoku-2d-board.png" alt="Sudoku 2D 9x9 Grid" width="100%">
        <br><sub><b>Sudoku (2D)</b> — Crisp 9×9 grid with shaded 3×3 boxes &amp; turn Toast</sub>
      </td>
      <td align="center">
        <img src="docs/assets/sudoku-3d-table.png" alt="Sudoku 3D Tabletop" width="100%">
        <br><sub><b>Sudoku (3D)</b> — Tactile raised ceramic digit tiles on a physical table</sub>
      </td>
    </tr>
    <tr>
      <td align="center">
        <img src="docs/assets/solitaire-2d-table.png" alt="Solitaire 2D Table" width="100%">
        <br><sub><b>Solitaire (2D)</b> — Full Klondike stock, waste, 4 Ace foundations &amp; 7 columns</sub>
      </td>
      <td align="center">
        <img src="docs/assets/solitaire-3d-table.png" alt="Solitaire 3D Table" width="100%">
        <br><sub><b>Solitaire (3D)</b> — Stacked face-down decks, green selection ring &amp; live counter</sub>
      </td>
    </tr>
  </tbody>
</table>

### Custom Toasts, Victory HUD, Country Flags & ELO Profiles

<table>
  <tr>
    <td align="center" width="55%">
      <img src="docs/assets/uno-victory-hud.png" alt="GameCraft Victory Screen, Toasts and Match Log" width="100%">
      <br><sub><b>Live Match Feedback</b> — Victory titles, custom 20×20 icon Toasts &amp; clean color-coded match logs</sub>
    </td>
    <td align="center" width="45%">
      <img src="docs/assets/profile-stats-flags.png" alt="Player Profile, Country Flags and ELO Stats" width="100%">
      <br><sub><b>Profiles &amp; 249 Country Flags</b> — Per-game ELO, W-L-D records, streaks &amp; instant flag picker</sub>
    </td>
  </tr>
</table>

---

## 🎲 10 Modular Games — Pick Only What You Want

Every game ships as an independent, pure-Java module JAR (`build/distributions/<game>.jar`) that works identically on **Paper/Folia**, **Fabric**, and **NeoForge**.

| Game | Module JAR | Players | AI / Engine | Highlights |
| :--- | :--- | :---: | :--- | :--- |
| **♟️ Chess** | `chess.jar` | 1–2 | **Stockfish UCI** (4 difficulties) | Full legal rules via Chesslib, promotions, castling, en passant, draw offers & Staunton 2D/3D sets |
| **🔴 Checkers** | `checkers.jar` | 1–2 | Built-in AI (4 difficulties) | Classic 8×8 board, forced captures, multi-jumps & automatic kinging |
| **🎲 Ludo** | `ludo.jar` | 2–4 | Built-in AI + bots | Classic race-to-home Ludo with optional **2v2 team mode**, animated 3D dice & **paced 2-step bot turns (`ludo.yml`)** |
| **⭐ Chinese Checkers** | `chinese-checkers.jar` | 2–6 | Built-in AI + bots | Six-pointed star hexagram board with multi-hop marble chains |
| **🎩 Monopoly** | `monopoly.jar` | 2–6 | Built-in AI + bots | Properties, rent, houses, hotels, jail, auctions, bankruptcy, live TabList HUD & **paced multi-step bot turns (`monopoly.yml`)** |
| **🃏 UNO** | `uno.jar` | 2–10 | Built-in AI + bots | Wilds, +2/+4, Skip, Reverse, UNO calls, **paced bot turns (`1500ms`)**, **clear who-played-which-card Toasts/HUD**, 2D playable highlights & 3D fanned hands |
| **♠️ Solitaire** | `solitaire.jar` | Solo | Built-in rules | Classic Klondike Solitaire with **Draw-1** and **Draw-3** modes & cascade hover previews |
| **🔢 Sudoku** | `sudoku.jar` | 1–9 | Puzzle generator | Solo puzzle solver or **multiplayer 9×9 speed race** with live solved counters |
| **🎰 Blackjack** | `blackjack.jar` | 1–6 | Casino Dealer + bots | Solo / vs Computer / Multiplayer table; Hit, Stand, Double Down, Split, Insurance & Late Surrender; **host-customizable rounds, bankroll, S17/H17, shoe decks & surrender** |
| **Roulette** | `roulette.jar` | 1–6 | Automated dealer + bots | Single-zero wheel, straight-up and outside bets, and host-configurable rounds, chips, betting time, and bot seats |

> **Stockfish Note:** Chess requires an external [Stockfish](https://github.com/official-stockfish/Stockfish) binary (Stockfish 16 by default, never bundled) configured via path or SHA-256 verified HTTPS download in `games/chess.yml`. All other 9 games are 100% self-contained!
> **3rd-Party Game Modules:** Build your own custom games against `gamecraft-api` (a single pure-Java JAR works on Paper, Folia, Fabric, NeoForge, 2D Dialogs, 3D Tabletops, Bedrock, and Legacy Chat!) and place them in `modules/third-party/`. For security, 3rd-party modules default to **`modules.third-party.enabled: false`** in `config.yml` and can be enabled, allowlisted, or blocklisted with `/gc thirdparty`. Start with the **[3rd-Party Module Developer Guide](docs/game-development/README.md)** and **[Step-by-Step Quickstart Tutorial](docs/game-development/quickstart-tutorial.md)**!

### Roulette

Roulette ships as an official GameCraft module (`roulette.jar`) in **v3.3.3+** (download from GitHub Releases or run `/gc update module roulette`).

- **Play solo, against bots, or in a room.** An automated dealer runs one single-zero wheel for the table. In multiplayer, the host can let bots fill empty seats.
- **Place and lock wagers.** Select a chip and choose a number, color, parity, range, dozen, or column. The dealer spins after every seat locks or passes. In multiplayer or vs Computer matches, the highest bankroll wins after the final round (ties draw); in Solo mode, finish above your starting stack to beat the house. Chips reset each match.
- **Set house rules before starting.** Choose rounds, starting chips, minimum bet, total wager cap, betting time, allowed bets, and bot risk. Use **Configure Roulette** to revise these rules in a waiting room.

Drop `roulette.jar` into `plugins/GameCraft/modules/` (Paper/Folia) or `config/gamecraft/modules/` (Fabric/NeoForge), enable `roulette`, and open `/gc play` → **Roulette**.

[Roulette setup, payouts, and configuration](docs/server-setup.md#roulette-host-settings) · [Build from source](docs/build.md)

---

## 🚀 What Makes GameCraft Different?

<table>
  <tr>
    <td width="50%" valign="top">
      <h3>🌍 249 Country Flags (Strictly Scoped)</h3>
      <ul>
        <li>Reads player flags automatically from <b>BetterChat</b> if installed.</li>
        <li>Otherwise ships all <b>249 Twemoji national flags + Earth</b> (<code>gamecraft:flags</code>), prompts players once on first play, and lets them change anytime with <code>/gc flag</code>.</li>
        <li>Displays <code>[flag] Name</code> <b>exclusively inside GameCraft</b> — never touching your server's global chat, nametags, or other plugins.</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>💬 Private Match Chat Channels</h3>
      <ul>
        <li>Multiplayer matches automatically place players into a private <code>[✦ Game]</code> Match Chat channel.</li>
        <li>Prefix any message with <code>!</code> to send to global chat, or toggle freely via <code>/gc chat</code>.</li>
        <li>Reflectively hooks <b>VentureChat</b> on Paper (restoring prior channels after matches) and guarantees <b>zero leaks to DiscordSRV</b>.</li>
      </ul>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>🏆 Database Leaderboards &amp; Live HUDs</h3>
      <ul>
        <li>Hardened <b>SQLite (WAL)</b> for single servers or <b>MariaDB</b> for multi-server networks.</li>
        <li>Tracks per-game &amp; overall <b>PvP ELO</b>, wins, losses, draws, winrate, and win streaks (<code>/gc lb</code>, <code>/gc stats</code>).</li>
        <li>Live <b>TabList</b> match rosters, turn <b>BossBars</b>, top-right <b>Toasts</b>, and automatic inventory save/restore.</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>🪑 Persistent &amp; Auto-Spawning Furniture</h3>
      <ul>
        <li><code>/gc play</code> binds to a nearby table or spawns a temporary 3×3 table that cleanly restores blocks when finished.</li>
        <li>WorldGuard-aware: in protected spawns, runs cleanly on a virtual anchor without touching a single block.</li>
        <li>Place permanent custom tables &amp; auto-facing chairs with <code>/gc furniture</code>.</li>
      </ul>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>🌐 Multi-Server Proxy Networks</h3>
      <ul>
        <li>Drop <code>gc-velocity.jar</code> (Velocity 3.4+/4.x) or <code>gc-bungeecord.jar</code> on your proxy.</li>
        <li>Enables network-wide match counts, cross-server <code>/gc invite &lt;player&gt;</code>, and one-click server switching right into the host's waiting room.</li>
        <li>Built-in client-spoof protection on <code>gamecraft:proxy</code>.</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>📦 Central <code>manifest.xml</code> Lifecycle</h3>
      <ul>
        <li>Drives live announcements (<code>/gc news</code>), admin join update reminders, and default resource pack prompting.</li>
        <li>Install or update the core or individual game modules directly in-game via <code>/gc update</code>.</li>
        <li>Shows matching Fabric/NeoForge 3D mod links to vanilla players via <code>/gc clientmod</code>.</li>
      </ul>
    </td>
  </tr>
</table>

---

## 🌐 Cross-Platform Matrix

All server platforms and client mods speak the exact same **Protocol v1** (`gamecraft:client`, `gamecraft:scene`, `gamecraft:furniture`) and load the **exact same 10 official game module JARs** (plus opt-in 3rd-party modules).

| Platform | Artifact | Versions | Role & Capabilities |
| :--- | :--- | :--- | :--- |
| **Paper / Folia** | `GameCraft.jar` | `1.21.11` – `26.3` | Full core plugin, 2D Dialogs, 3D bridge, 64 custom icons, 3rd-party module support, Bedrock bridge, SQLite/MariaDB, all plugin hooks, bStats `#35705` |
| **Fabric** *(Universal)* | `gamecraft-fabric-<mc>-*.jar` | `1.21.11`, `26.1.2`, `26.2`, `26.3` | Works in all 4 modes: **Client+Server**, **Dedicated Server-Only**, **Singleplayer**, and **Open to LAN** (zero mixins) |
| **NeoForge** *(Universal)* | `gamecraft-neoforge-<mc>-*.jar` | `1.21.11`, `26.1.2`, `26.2`, `26.3` | Works in all 4 modes: **Client+Server**, **Dedicated Server-Only**, **Singleplayer**, and **Open to LAN** (strictly isolated client entrypoint, `.optional()` channels) |
| **Velocity** | `gc-velocity.jar` | `3.4+` / `4.x` | Cross-server invites, auto-switch into waiting rooms, optional HMAC signing & `/gcnetwork` |
| **BungeeCord / Waterfall** | `gc-bungeecord.jar` | `1.21+` | Cross-server invites, auto-switch into waiting rooms, optional HMAC signing & `/gcnetwork` |
| **Geyser / Bedrock** | `gc-geyser-addon.jar` | Geyser `2.11.2+` | Auto-serves `gamecraft-bedrock.mcpack` & registers all **221** v2 custom item icons (+ optional `third-party/` `.mcpack`) |
| **Legacy Java** *(ViaVersion)* | Automatic fallback | `1.8.x` – `1.21.5` | Clickable chat Lobby & Board menus, legacy-safe items, safe text icon fallbacks & ActionBar notifications |

---

## ⚡ Quick Start

<details open>
<summary><b>📄 Paper / Folia Server</b></summary>

1. Drop `GameCraft.jar` into your server's `plugins/` folder and start once.
2. Drop your chosen game module JARs (`chess.jar`, `uno.jar`, `blackjack.jar`, etc.) into `plugins/GameCraft/modules/` *(or download them in-game with `/gc update module all`)*.
3. Enable them in `plugins/GameCraft/config.yml`:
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
       - blackjack
       - roulette
     third-party:
       enabled: false   # Opt-in! Set true or run /gc thirdparty enable to load modules/third-party/*.jar
   ```
4. Restart the server and run **`/gc play`**!
   - **Vanilla Java players** immediately play in **2D Dialogs** once they accept the automatic resource pack prompt.
   - **Modded Java players** drop the matching Fabric or NeoForge JAR into `.minecraft/mods/` to unlock **3D Tabletops**.

👉 Full guide: **[docs/server-setup.md](docs/server-setup.md)**

</details>

<details>
<summary><b>🧵 Fabric &amp; NeoForge (Client+Server, Dedicated Server-Only, Singleplayer &amp; LAN)</b></summary>

1. Drop the matching universal JAR (`gamecraft-fabric-<mc>-*.jar` or `gamecraft-neoforge-<mc>-*.jar`) into `mods/`.
   - *Fabric requires Fabric Loader (`>=0.18.4`) + Fabric API for your MC version.*
2. Start once to generate `config/gamecraft/`.
3. Copy any of the **10 official game module JARs** into `config/gamecraft/modules/` and enable them in `config/gamecraft/config.yml` (or via `/gc enable <module>`).
   - *To allow 3rd-party module JARs in `config/gamecraft/modules/third-party/`, set `modules.third-party.enabled: true` or run `/gc thirdparty enable`.*
4. Run **`/gc play`** in **Singleplayer**, **Open to LAN**, **Dedicated Server-Only** (vanilla clients play in 2D!), or **Client + Server** (3D tabletops)!

👉 Full guide: **[docs/fabric-and-neoforge.md](docs/fabric-and-neoforge.md)**

</details>

<details>
<summary><b>🌉 Velocity, BungeeCord &amp; Geyser / Bedrock</b></summary>

- **Bedrock Cross-Play:** Drop `gc-geyser-addon.jar` into Geyser's `extensions/` directory (works on Geyser-Spigot, Geyser-Velocity, Geyser-BungeeCord, and Geyser Standalone) and restart. `gamecraft-bedrock.mcpack` and all **221** custom item mappings are extracted and registered automatically!
- **Velocity / BungeeCord:** Drop `gc-velocity.jar` or `gc-bungeecord.jar` into the proxy's `plugins/` folder and set `proxy.type: velocity` (or `bungeecord`) in each Paper backend's `plugins/GameCraft/config.yml`.

👉 Full guide: **[docs/proxy-and-geyser.md](docs/proxy-and-geyser.md)**

</details>

---

## 🎮 Commands & Permissions

<details>
<summary><b>Click to expand complete command &amp; permission reference</b></summary>

| Command | Description | Permission |
| :--- | :--- | :--- |
| `/gc play [game] [mode] [diff] [seats]` | Open the Lobby Dialog or launch directly into a game | `gamecraft.use` |
| `/gc mode [2d\|3d\|auto]` | Switch between 2D Dialogs and 3D Tabletops | `gamecraft.mode.switch` |
| `/gc flag [country]` | Open the searchable 249-flag picker or set your country flag | `gamecraft.flag.change` |
| `/gc lb [game] [elo\|wins\|winrate\|streak]` | View database-backed leaderboards (`/gc leaderboard`, `/gc top`) | `gamecraft.leaderboard` |
| `/gc stats [player]` | View player flag, ELO, W-L-D & best streaks | `gamecraft.use` |
| `/gc chat [match\|global]` | Toggle private Match Chat vs. Global Chat (`!msg` escapes) | `gamecraft.chat.toggle` |
| `/gc invite <player>` / `/gc accept [host]` | Invite local or cross-server players to your room | `gamecraft.use` |
| `/gc room` / `/gc start` / `/gc cancel` | Inspect, start, or cancel your waiting room | `gamecraft.use` |
| `/gc timer [spec] [behavior]` | Configure match clocks in your waiting room (e.g. `unlimited`, `5+3`, `30s`, `5m` with `eliminate`, `auto-move`, `skip-turn`, or `draw-card`) | `gamecraft.use` |
| `/gc forfeit` | Forfeit your current match and restore inventory | `gamecraft.use` |
| `/gc sit` / `/gc stand` | Sit in or stand up from a nearby GameCraft chair | *none* |
| `/gc news` / `/gc pack` / `/gc clientmod` | Show announcements, re-send resource pack, or get 3D mod links | *none* |
| `/gc status` / `/gc worlds` | Inspect detected hooks, active client mode & world policies | *none* / `gamecraft.use` |
| `/gc modules [list\|official\|thirdparty\|info <id>\|reload]` | List official & 3rd-party modules, inspect metadata, or reload modules | *none* / `gamecraft.admin` (`reload`) |
| `/gc thirdparty [status\|list\|enable\|disable\|allow\|block\|unblock\|reload]` | Enable/disable 3rd-party modules (`false` by default) & manage allowlist/blocklist | `gamecraft.admin` |
| `/gc update [check\|core\|module <id\|all>]` | Check `manifest.xml` and stage core or module updates | `gamecraft.admin` |
| `/gc furniture table\|chair\|give\|remove` | Place, give, or remove permanent 3×3 tables & auto-facing chairs | `gamecraft.admin` |
| `/gc enable <id>` / `/gc disable <id>` / `/gc reload` | Toggle game modules or reload config & manifest | `gamecraft.admin` |
| `/gcnetwork [status\|join <host>]` | *(Proxy)* Show network match totals or jump into an invited room | *none* |

**Additional Permissions:** `gamecraft.play.*`, `gamecraft.play.<game>`, `gamecraft.bypass.world`, `gamecraft.bypass.cooldown`, `gamecraft.bypass.commands`

</details>

---

## 🔌 Modern Ecosystem Integrations

GameCraft hooks modern server plugins via **pure reflection** (zero GPL code bundled) and gracefully degrades whenever a plugin isn't installed:

| Plugin | What GameCraft Does Automatically |
| :--- | :--- |
| **PlaceholderAPI** | Non-blocking 15s-cached online/offline stats & top-10 leaderboard placeholders (`%gamecraft_elo_chess%`, `%gamecraft_top_uno_1_name%`, `%gamecraft_flag_glyph%`, `%gamecraft_network_games%`, etc.) |
| **LuckPerms 5.x** | Zero-I/O cached permission lookups + live `ContextCalculator` (`gamecraft:in-game`, `gamecraft:game`, `gamecraft:mode`, `gamecraft:in-match-chat`) |
| **ViaVersion / Backwards / Rewind** | Seamless clickable chat Lobby & Boards for `< 1.21.6` clients down to **1.8.x**, safe legacy items, emoji flag fallbacks & ActionBar toasts |
| **Multiverse-Core v4 & v5** | World blacklist/whitelist, per-game world restrictions, Multiverse aliases & automatic furniture resync on world load |
| **WorldGuard** | Respects `BUILD` flags — uses a virtual table anchor in protected spawns/hubs without modifying blocks |
| **DiscordSRV** | Styled match result & win-streak milestone embeds, optional linked-account mentions & guaranteed zero Match Chat leaks |
| **VentureChat** | Switches players into isolated Match Chat and restores their prior VentureChat channel on match end |
| **BetterChat** | Reads each player's existing BetterChat country flag automatically with zero double-prompting |
| **Geyser & Floodgate** | Auto-detects Bedrock players, skips Java `.zip` packs & serves native Cumulus `SimpleForm` UIs with 221 custom icons |

<details>
<summary><b>📊 PlaceholderAPI Reference (click to expand)</b></summary>

- **Server & Session:** `%gamecraft_modules_loaded%`, `%gamecraft_active_games%`, `%gamecraft_network_games%`, `%gamecraft_in_game%`, `%gamecraft_current_game%`, `%gamecraft_in_match_chat%`, `%gamecraft_mode%`, `%gamecraft_bedrock_player%`, `%gamecraft_player_sitting%`, `%gamecraft_ai_enabled%`
- **Client & World:** `%gamecraft_client_version%`, `%gamecraft_client_protocol%`, `%gamecraft_world_allowed%`, `%gamecraft_world_alias%`, `%gamecraft_luckperms_group%`
- **Flags:** `%gamecraft_flag%`, `%gamecraft_flag_glyph%`, `%gamecraft_flag_emoji%`, `%gamecraft_country%`
- **Stats (Overall & Per-Game):** `%gamecraft_elo%`, `%gamecraft_wins%`, `%gamecraft_losses%`, `%gamecraft_draws%`, `%gamecraft_games%`, `%gamecraft_winrate%`, `%gamecraft_streak%`, `%gamecraft_best_streak%` *(append `_<game>`, e.g. `%gamecraft_elo_chess%`)*
- **Top-10 Leaderboards:** `%gamecraft_top_<game|overall>_<1..10>_<name|elo|wins|losses|draws|winrate|streak|flag|flag_emoji|country>%`

</details>

---

## 🛠️ Building from Source & Repository Layout

Requires **JDK 25** (server, module, proxy & Geyser sources target Java 21 bytecode with zero NMS). Use `--max-workers=1` on low-RAM machines:

```bash
./gradlew check assembleDistribution --max-workers=1
```

All **26** installable release artifacts are collected in `build/distributions/`.

<details>
<summary><b>📁 Project Modules &amp; Documentation Links</b></summary>

| Directory | Purpose |
| :--- | :--- |
| `paper-core/` | Paper / Folia core plugin (`GameCraft.jar`), Dialogs, 2D/3D orchestration, custom emoji icons, 3rd-party module loader, Bedrock bridge, plugin hooks & bStats `#35705` |
| `mod-common/` | Shared pure-Java engine (YAML config, `ServiceLoader` modules + 3rd-party security gate, Rhea 2D renderer, 64 custom icons, flags, SQLite/JSON stats, `manifest.xml` client, furniture & HUDs) |
| `client-mods/fabric-*/` | Universal Fabric server + client mods (`1.21.11`, `26.1.2`, `26.2`, `26.3`) |
| `neoforge-mods/neoforge-*/` | Universal NeoForge server + client mods (`1.21.11`, `26.1.2`, `26.2`, `26.3`) |
| `gamecraft-api/` | Pure-Java stable SPI for third-party game module developers |
| `games/` | The 10 standalone official game modules (`gc-chess`, `gc-checkers`, `gc-ludo`, `gc-chinese-checkers`, `gc-monopoly`, `gc-uno`, `gc-solitaire`, `gc-sudoku`, `gc-blackjack`, `gc-roulette`) |
| `proxy-velocity/` & `proxy-bungeecord/` | Multi-server cross-lobby proxy companions (`gc-velocity.jar`, `gc-bungeecord.jar`) |
| `geyser-addon/` | Geyser 2.11+ extension (`gc-geyser-addon.jar`) with embedded `gamecraft-bedrock.mcpack` |
| `resource-packs/` | Single-step asset generator & unified Java + Bedrock pack compiler |
| `manifest.xml` | Central announcements, updates, 3D client mod links & resource pack manifest |

**Documentation:**
- [Documentation Index](docs/README.md) · [Server Setup](docs/server-setup.md) · [Fabric & NeoForge](docs/fabric-and-neoforge.md) · [Proxy & Geyser](docs/proxy-and-geyser.md)
- [Build Guide](docs/build.md) · [Module Releases](docs/module-release.md) · [QA & Tester Guide](docs/tester-guide.md) · [Third-Party Licenses](docs/third-party.md)
- **3rd-Party Module Development:** [Developer Hub](docs/game-development/README.md) · [Quickstart Tutorial](docs/game-development/quickstart-tutorial.md) · [Full API Reference](docs/game-development/api-reference.md) · [Rendering, UI, Icons & Protocol](docs/game-development/rendering-ui-and-protocol.md) · [Advanced Patterns, Testing & Publishing](docs/game-development/advanced-patterns-and-publishing.md) · [AI Agent Playbook](docs/game-development/ai-agent-guide.md)

</details>

---

## 💙 Credits & Attribution

GameCraft stands on the shoulders of awesome open-source projects, libraries, and design inspirations:

- **[Rhea](https://github.com/DRE2N/Rhea)** *(DRE2N)* — Inspired GameCraft's bitmap-font interactive 2D Dialog board engine (`Rhea2DBoardEngine`, `gamecraft:board2d`).
- **[open-toast](https://github.com/kxmpxtxnt/open-toast)** *(kxmpxtxnt)* — Inspired GameCraft's ephemeral advancement-packet Toast bridge for vanilla & Bedrock clients.
- **[BetterChat](https://github.com/TISnoob/BetterChat)** & **[Twemoji](https://github.com/twitter/twemoji)** *(CC BY 4.0)* — 249 national flag icons + Earth flag (`gamecraft:flags`, notice in [BetterChat-Twemoji-NOTICE.md](resource-packs/src/main/licenses/BetterChat-Twemoji-NOTICE.md)).
- **[Chess-Vs-Gemini](https://github.com/TIS199/Chess-Vs-Gemini)** — Crisp 2D Staunton chess piece sprites for 2D Chess & Bedrock packs.
- **[WannaPlayChess?](https://github.com/Field-Boy/WannaPlayChess)** *(FieldB0y — MIT)* — Basis for the 12 sculpted 3D chess-piece models ([WannaPlayChess-MIT.txt](resource-packs/src/main/licenses/WannaPlayChess-MIT.txt)).
- **[Chesslib](https://github.com/bhlangonijr/chesslib)** *(Apache-2.0)* & **[Stockfish](https://github.com/official-stockfish/Stockfish)** *(GPL-3.0, external / never bundled)* — Legal move validation & UCI engine target for Chess.
- **[ChessCraft](https://github.com/jpenilla/chesscraft)**, **[VentureChat](https://github.com/Aust1n46/VentureChat)**, **[DiscordSRV](https://github.com/discordsrv/discordsrv)** & **[discord-server-generator](https://github.com/TIS199/discord-server-generator)** — Design and pure-reflection integration references.
- Powered by **PaperMC / Folia**, **Fabric**, **NeoForge**, **Velocity**, **BungeeCord**, **GeyserMC / Floodgate**, and **bStats**. See [docs/third-party.md](docs/third-party.md) for complete third-party notices.

---

## 📜 License

GameCraft is licensed under the **[GNU Lesser General Public License v3.0 (LGPL-3.0)](LICENSE)** (incorporating the [GNU GPL v3.0](COPYING)):
- You are free to use, host, modify, and redistribute GameCraft, provided modifications to GameCraft itself remain open-source under **LGPL-3.0**.
- Third-party developers building external game modules against `gamecraft-api` may release their own modules under any license they choose.
- Bundled third-party assets retain their respective licenses (including [Twemoji](resource-packs/src/main/licenses/BetterChat-Twemoji-NOTICE.md) under **CC BY 4.0** and [WannaPlayChess?](resource-packs/src/main/licenses/WannaPlayChess-MIT.txt) base 3D models under **MIT**).

---

<div align="center">
  <sub>Proudly made with ♟️ in <b>Bangladesh 🇧🇩</b> by <a href="https://github.com/TIS199"><b>TIS199</b></a> · <a href="LICENSE">LGPL-3.0 License</a> · <a href="https://bstats.org/plugin/bukkit/GameCraft/35705">bStats Metrics</a> · <a href="https://github.com/TIS199/GameCraft/issues">Report an Issue</a></sub>
</div>
