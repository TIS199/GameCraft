# Server setup

## Install GameCraft and game modules

1. Build the release with `./gradlew assembleDistribution`, or obtain the release artifacts from `build/distributions/`.
2. Copy `GameCraft.jar` into the Paper/Folia server's `plugins/` directory and start the server once.
3. Copy each selected game JAR (`chess.jar`, `ludo.jar`, `chinese-checkers.jar`, `checkers.jar`, `monopoly.jar`, `uno.jar`, `solitaire.jar`, `sudoku.jar`, `blackjack.jar`, `roulette.jar`) into `plugins/GameCraft/modules/`.
4. **Java Edition clients (No mod required!)**:
   - **Vanilla Java clients** automatically play all 10 official games (plus opt-in 3rd-party modules) in interactive **2D Dialog mode** with **64 custom pixel-art UI icons** (accept the automatic resource pack prompt driven by `manifest.xml` or `config.yml`).
   - **Modded Java clients (optional 3D)** install the matching **Fabric** or **NeoForge** universal JAR (`gamecraft-fabric-<mc>-3.3.3+<mc>.jar` or `gamecraft-neoforge-<mc>-3.3.3+<mc>.jar` for `1.21.11`, `26.1.2`, `26.2`, or `26.3`) to unlock animated 3D tabletops and freely switch between 2D and 3D (`/gc mode 2d|3d|auto` or Lobby toggle).
5. **Bedrock Edition / Floodgate clients (optional)**: Place `gc-geyser-addon.jar` into Geyser's `extensions/` directory so Bedrock players automatically receive the required `gamecraft-bedrock.mcpack` and all 221 custom item icons. Floodgate/Bedrock players always use **3D tables + Cumulus Forms** (never Java-font 2D dialogs); see [Proxy and Geyser setup](proxy-and-geyser.md).
6. Add the selected module IDs to `modules.enabled-games` in `plugins/GameCraft/config.yml` (`config-version: 4`, or download official modules directly from `manifest.xml` with `/gc update module all`):

   ```yaml
   config-version: 4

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
       enabled: false                # Opt-in! Disabled by default for security
       directory: third-party        # plugins/GameCraft/modules/third-party/
       scan-main-modules-dir: true   # Also detect non-official JARs in modules/ when enabled
       allow-unverified-jars: true   # Allow local JARs without a registry checksum
       allowed-ids: []               # Empty = allow any non-blocked 3rd-party ID
       blocked-ids: []               # Always block these 3rd-party module IDs

   ui:
     toasts: true
     tablist: true
     bossbar: true
     custom-emoji-textures: true  # Render 64 bundled gamecraft:icons pixel-art textures
   ```

7. Restart the server (or run `/gc modules reload` when no matches are active). The core generates each module's defaults at `plugins/GameCraft/games/<id>.yml` (including `chess.yml`, `uno.yml`, `ludo.yml`, `monopoly.yml`, and `blackjack.yml`).

Vanilla Java players click pieces, cards, squares, and dice inside Rhea-engine **2D interactive Dialogs** (`gamecraft:board2d` bitmap font). Modded Java players play on 3D physical tabletops and can switch to 2D at any time between (or even during) matches. Bedrock players detected via Geyser/Floodgate play seamlessly alongside 2D and 3D Java players using Cumulus Forms and custom `.mcpack` hotbar controls.

### 3rd-Party Game Modules (Opt-In)

GameCraft supports community-built `gamecraft-api` game modules with a strict opt-in security gate:
- **Disabled by default**: `modules.third-party.enabled: false` in `config.yml`.
- Drop trusted community JARs into `plugins/GameCraft/modules/third-party/`, then enable them in `config.yml` or in-game with `/gc thirdparty enable`.
- Restrict exactly which 3rd-party IDs can load via `/gc thirdparty allow <id>`, `/gc thirdparty block <id>`, and `/gc thirdparty unblock <id>` (updates `modules.third-party.allowed-ids` and `blocked-ids`).
- 3rd-party modules automatically get generic 3×3 tables & chairs (`table-generic` / `chair-generic`), 2D Dialog menus, 3D clickable tabletop action pads, Bedrock Forms, Legacy Chat fallback, ELO/win leaderboards, PlaceholderAPI stats, LuckPerms contexts, and `/gc play` Lobby entries — see the **[3rd-Party Game Module Developer Suite](game-development/README.md)** ([Quickstart Tutorial](game-development/quickstart-tutorial.md)).

### UNO, Ludo & Monopoly Bot Pacing & Attribution (`games/uno.yml`, `ludo.yml`, `monopoly.yml`)

- **`uno.yml`** (`bot-delay-ms: 1500`): Paces computer turns asynchronously with a `<Bot> is thinking...` indicator and broadcasts **who played which card** via personalized chat, top-right Toast showing the exact card icon, card-place sound, and persistent `Last:` attribution across 2D headers, 3D status, BossBar, ActionBar, and TabList.
- **`ludo.yml`** (`bot-delay-ms: 1500`, `bot-step-delay-ms: 1100`): Paces computer Ludo turns into two readable steps (Roll Die → Move Token) with clear `Move:` attribution, dice/move sounds, ActionBar, and Toasts in both vs-Computer and Multiplayer.
- **`monopoly.yml`** (`bot-delay-ms: 1500`, `bot-step-delay-ms: 1200`): Paces computer Monopoly turns across distinct steps (Roll & Land → Buy/Pass → End Turn) so players can watch every bot roll, landing, purchase, rent payment, and event card cleanly via chat, ActionBar, Toasts, and persistent `Last:` headers.

### Blackjack Host Customizations (`games/blackjack.yml`)

- In `/gc play` → **Blackjack**, the host can customize **Match Rounds** (`3`, `5`, `7`, `10`), **Starting Bankroll** (`$500`, `$1,000`, `$2,500`, `$5,000`), **Dealer Soft 17 Rule** (`S17` Stand vs `H17` Hit), **Casino Shoe Size** (`1`, `2`, or `6` decks), and **Late Surrender** (`true`/`false`), with server-wide defaults configurable in `plugins/GameCraft/games/blackjack.yml`.

### Roulette host settings

Roulette ships as an official GameCraft module (`roulette.jar`) in **v3.3.3+** (download from GitHub Releases, run `/gc update module roulette`, or follow the [build guide](build.md)). Copy `roulette.jar` into the platform's modules directory:

| Platform | Module directory | Server defaults |
| --- | --- | --- |
| Paper / Folia | `plugins/GameCraft/modules/` | `plugins/GameCraft/games/roulette.yml` |
| Fabric / NeoForge | `config/gamecraft/modules/` | `config/gamecraft/games/roulette.yml` |

Add `roulette` to `modules.enabled-games` or run `/gc enable roulette` as an admin. For Bedrock cross-play, install `gc-geyser-addon.jar` from the same build so the extension serves the Roulette assets.

#### Open a table

Open `/gc play` → **Roulette**. An automated dealer runs the wheel in every mode.

| Mode | Seating |
| --- | --- |
| Solo | One human with the dealer |
| vs Computer | One human and named bots, up to six seats |
| Multiplayer Room | Invite humans to a table with two to six seats. Enable **Fill open room seats with bots** to start with the humans who have joined. |

Choose the seat count when creating the game. In a waiting room, use **Configure Roulette** to revise the house rules before starting. The host can select **Server default** for any rule backed by `roulette.yml`.

| House rule | Bundled default | Host choices |
| --- | --- | --- |
| Rounds | 5 | 3, 5, 10, 15, or 20 |
| Starting chips | 1,000 | 250, 500, 1,000, 2,500, or 5,000 |
| Minimum bet | 10 | 5, 10, 25, or 50 chips |
| Total wager cap per seat per round | 250 | 50, 100, 250, 500, or 1,000 chips |
| Betting time per seat | 20 seconds | 10, 20, 30, 45, or 60 seconds |
| Allowed bets | Straight-up and outside | Both types, straight-up only, or outside only |
| Bot risk | Balanced | Conservative, balanced, or bold |
| Fill empty room seats with bots | Off | Off or on |

The cash balance limits your stake even when the wager cap is higher. Bot risk changes the bets and chip amounts bots choose. Everyone shares one wheel result per round.

#### Play and settle a round

1. When your seat is active, select a chip and choose one or more bets on the 2D grid, 3D tabletop, or Bedrock form. Use **Undo last wager** if needed.
2. Lock your wagers or pass. When the clock expires, the dealer locks the wagers already entered or passes an empty seat.
3. The dealer spins once after all eligible seats finish and settles every wager. In multiplayer or vs Computer tables, the highest bankroll wins after the final round (ties draw). In Solo play, finishing above your starting bankroll beats the house, breaking even draws, and finishing below awards the round to the Roulette Dealer. Chips are virtual and reset each match.

| Winning bet | Net payout |
| --- | --- |
| Straight-up number (0–36) | 35 to 1 |
| Red/black, odd/even, or 1–18/19–36 | 1 to 1 |
| Dozen or column | 2 to 1 |

A winning bet also returns its original stake. Zero is green, so all outside bets lose on zero.

Server owners can change the bundled defaults and the dealer pacing in `roulette.yml`. The `bot-delay-ms`, `spin-duration-ms`, and `result-display-ms` values are in milliseconds.

When a match starts, GameCraft saves and clears each participant's inventory and populates hotbar controls:
- **Slot 1**: Forfeit match (opens confirmation dialog)
- **Slot 2**: Offer/Accept Draw (in Chess/Checkers) or Board Status
- **Slot 3**: **🗺 Open 2D Board** (2D Java players), **🎮 Open Board & Move** (Bedrock players), **UNO Hand screen** (3D Java UNO), or Match Help
- **Slots 4–8**: Contextual quick actions (Roll Dice, Call UNO, Pass, Buy, End Turn, Cancel, etc.)

Saved inventories are automatically restored when the match finishes, is forfeited, or when a player disconnects.

## Commands

| Command | Purpose | Permission |
| --- | --- | --- |
| `/gamecraft help` | Show commands and game-start syntax | none |
| `/gamecraft status` | Show core/server version, 2D/3D/legacy client mode, world status, and all detected plugin hooks (LuckPerms, PAPI, Via, Multiverse, DiscordSRV, WorldGuard, VentureChat, BetterChat) | none |
| `/gamecraft worlds` | Show configured world policy (`blacklist`/`whitelist`), Multiverse alias, and whether GameCraft is allowed in your current world | `gamecraft.use` |
| `/gamecraft modules [list\|official\|thirdparty\|info <id>\|reload]` | List official & 3rd-party modules, inspect version/author/status, or hot-reload modules (`reload` requires admin) | none / `gamecraft.admin` |
| `/gamecraft thirdparty [status\|list\|enable\|disable\|allow <id>\|block <id>\|unblock <id>\|reload]` | Toggle 3rd-party module loading (`false` by default) and manage the allowlist/blocklist | `gamecraft.admin` |
| `/gc play` | Open the Paper Dialog lobby (prompts for country flag on first play if BetterChat is absent) | `gamecraft.use` |
| `/gc mode [2d\|3d\|auto]` | Switch between 2D Dialogs and 3D Tabletops (modded Java; shows 3D mod downloads for vanilla) | `gamecraft.mode.switch` |
| `/gc flag [country]` | Open the searchable 249-flag picker GUI or set your GameCraft country flag directly | `gamecraft.flag.change` |
| `/gc leaderboard [game] [elo\|wins\|winrate\|streak]` | Open database-backed Leaderboards (`/gc lb`, `/gc top`) with player flags | `gamecraft.leaderboard` |
| `/gc stats [player]` | Inspect a player's GameCraft profile, flag, ELO, and per-game W-L-D & streaks | `gamecraft.use` |
| `/gc chat [match\|global]` | Toggle between private multiplayer Match Chat and Global Chat (`!msg` sends one global message) | `gamecraft.chat.toggle` |
| `/gc news` | Show announcements from `manifest.xml` | none |
| `/gc pack` | Re-send the Java GameCraft resource pack prompt (2D boards + flags + 3D models) | none |
| `/gc clientmod` | Open download links from `manifest.xml` for optional 3D Fabric/NeoForge client mods | none |
| `/gc invite <player>` | Invite a local or cross-server network player to your waiting room | `gamecraft.use` |
| `/gc accept [host]` | Accept a local or cross-server room invitation | `gamecraft.use` |
| `/gc start` / `/gc room` / `/gc cancel` | Start, inspect, or cancel your multiplayer waiting room | `gamecraft.use` |
| `/gc timer [spec] [behavior]` | Configure room match clocks (e.g. `unlimited`, `5+3`, `10+0`, `30s`, `5m` and `eliminate`, `auto-move`, `skip-turn`, or `draw-card`) | `gamecraft.use` |
| `/gamecraft forfeit` | End your active match | `gamecraft.use` |
| `/gamecraft sit` / `/gamecraft stand` | Sit in a nearby GameCraft chair or stand up | none |
| `/gc update [check\|core [ver]\|module <id\|all> [ver]]` | Check `manifest.xml` and download core (`plugins/update/`) or game modules (latest or selected version) | `gamecraft.admin` |
| `/gc furniture table\|chair\|give\|remove` | Place, give, or remove persistent 3×3 game tables and auto-facing chairs | `gamecraft.admin` |
| `/gamecraft enable <module-id>` / `disable <module-id>` | Enable or disable a module | `gamecraft.admin` |
| `/gamecraft reload` | Reload core config and refresh `manifest.xml` | `gamecraft.admin` |
| `/gcnetwork [status\|join <host>]` | *(Proxy command on Velocity/BungeeCord)* Show network match totals or switch servers into an invited room | none |

Difficulty values are `easy`, `medium`, `hard`, and `expert`. Direct single-command launch is also supported for solo or computer matches:

```text
/gamecraft play chess computer hard
/gamecraft play monopoly computer medium 4
/gamecraft play solitaire solo
```

## Furniture, 3D boards, and unified resource packs

Furniture uses standard server-side blocks (`SPRUCE_SLAB` across a uniform `3×3` footprint for tables, and invisible `BARRIER` blocks with a marker seat entity for chairs) so collision and seating work cleanly without NMS, while the Fabric client mod renders custom wooden frames, felt/board surfaces, legs, and upholstered chairs oriented toward the table. Every game's pieces, cards, dice, and status trays are mathematically bounded inside the table's inner border (`±1.3125m` inside the `3.0m × 3.0m` tabletop).

`/gc play` automatically binds to the nearest matching table within 16 blocks, or spawns a temporary 3×3 table five blocks ahead of the host and restores the original blocks when the match ends. Permanent tables placed via `/gc furniture table <game>` or `/gc furniture give table <game>` persist across restarts in `plugins/GameCraft/furniture.json` (re-attaching automatically as worlds load) and are protected against breaking, pistons, and explosions until removed by an admin (`/gc furniture remove` or sneak + break with `gamecraft.admin`).

### Unified Java resource pack (`gamecraft-resource-pack.zip`) & `manifest.xml`

All 10 official games' **221** Java item models (including Blackjack casino tables/chips/actions and `table-generic`/`chair-generic` for 3rd-party modules), square textures, **64** custom 16×16 pixel-art emoji icons (`font/icons.json`, `U+E700..U+E73F`), **249** Twemoji country flags (`font/flags.json`), and **16** Rhea 2D interactive board sheets (`font/board2d.json`) are compiled into a single unified `gamecraft-resource-pack.zip` embedded inside `GameCraft.jar` (and copied to `build/distributions/gamecraft-resource-pack.zip`).

If a player declines the Java resource pack, joins via Bedrock/Geyser, joins from `< 1.16` via ViaVersion, or if `ui.custom-emoji-textures: false` is set, GameCraft automatically renders clean ASCII/symbol fallbacks (e.g., `[WIN]`, `[BJ]`, `[!]`) so players never see missing-glyph tofu boxes.

By default, `resource-pack.source: manifest` prompts unmodded Java players using the URL & SHA-1 configured in [`manifest.xml`](../manifest.xml) (`https://github.com/TIS199/GameCraft/manifest.xml`), which also powers `/gc news`, admin update reminders, `/gc update core|module`, and `/gc clientmod`. You can override the resource pack source in `config.yml`:

```yaml
resource-pack:
  enabled: true
  source: manifest # manifest | custom | self-hosted | disabled
  prompt-on-join: true
  skip-if-modded: true
  required: false
  public-url: "http://games.example.net:8765/gamecraft.zip"
  sha1: ""
  host:
    enabled: false
    bind-address: 0.0.0.0
    port: 8765
```

GameCraft automatically skips sending `gamecraft-resource-pack.zip` to Bedrock/Geyser players so it never conflicts with Geyser's required `gamecraft-bedrock.mcpack`.

### VentureChat, BetterChat, Flags & Match Chat

- **Match Chat Channels (`chat.auto-match-channel: true`)**: When a multiplayer match (2+ human players) starts, GameCraft automatically places participants into a private match chat channel (`[✦ Game] [flag] Name: message`). Prefixing a message with `!` sends it to global chat, and `/gc chat [match|global]` toggles anytime. When **VentureChat** is installed, GameCraft hooks it reflectively (zero GPL code bundled) and restores each player's previous VentureChat channel when the match finishes; when absent, GameCraft manages match chat standalone without touching non-match players.
- **BetterChat & Standalone National Flags (`flags.enabled: true`)**: When **BetterChat** is installed, GameCraft reads player flags from BetterChat without double-prompting. When BetterChat is NOT installed, GameCraft prompts players once on their first `/gc play` (changeable anytime via `/gc flag` GUI/command) and renders `[flag] PLAYER_NAME` **strictly inside GameCraft** (match messages, match chat, dialogs, match TabList HUD, and leaderboards) — never modifying global server chat, nametags, or other plugins, and never translating messages.

## Chess engine setup

Chess is configured in `plugins/GameCraft/games/chess.yml`. By default it looks for a Stockfish UCI binary at `plugins/GameCraft/games/chess/engines/stockfish-16`. Place an executable Stockfish binary at that path (with `chmod +x` on Linux/macOS), point `engine.path` to a system path such as `/usr/games/stockfish`, or configure a SHA-256 verified HTTPS binary download:

```yaml
engine:
  version: 16
  path: engines/stockfish-16
  download-url: ""
  download-sha256: ""
  timeout-ms: 15000
  max-threads: 2
  max-memory-mb: 128
  options:
    threads: 2
    hash-mb: 128
  difficulty:
    easy: { move-time-ms: 500 }
    medium: { move-time-ms: 1500 }
    hard: { move-time-ms: 3000 }
    expert: { move-time-ms: 5000 }
```

Stockfish is mandatory for the Chess module: if no valid Stockfish executable is installed, Chess logs a warning and stays unloaded without using random fallback moves. Every UCI move is validated against Chesslib's legal move generator.

## Core configuration & PlaceholderAPI

`plugins/GameCraft/config.yml` configures enabled modules, SQLite/MariaDB storage, optional AI text provider settings, Java resource-pack hosting, Bedrock support (`bedrock.enabled`, `bedrock.auto-open-forms`), in-game HUD & notifications (`ui.toasts`, `ui.tablist`, `ui.bossbar`), and proxy integration (`proxy.type: none | velocity | bungeecord`).

### Personalized names, In-Game Toasts, TabList & BossBar HUD

- **Personalized seat & bot naming**: All chat messages, dialogs, actionbars, BossBars, TabLists, and Toasts address the viewing player as **`You`** (with their exact piece/token color, e.g. `You (● Red)`), show real Minecraft usernames for other human seats (`Alex (● Blue)`), and assign distinct memorable personas to computer seats (`Stockfish [Hard]` in Chess; `Bot Atlas`, `Bot Nova`, `Bot Orion`, `Bot Vega`, `Bot Lyra`, etc. in multi-bot games).
- **Top-right Toasts (`ui.toasts: true`)**: Modded Java clients render a headerless `GameCraftToast` with custom 20×20 GameCraft item icons; unmodded lobby clients and Geyser/Bedrock clients receive ephemeral advancement toast packets (inspired by `open-toast`). Toasts fire on room invites, match start, your turn, captures/checks/UNO calls, rent/jail/bankruptcy, and match results.
- **Live Match TabList & BossBar (`ui.tablist: true`, `ui.bossbar: true`)**: Pressing **TAB** during any match displays every human and computer seat, their piece/token color, and live standings (cash, properties, cards remaining, tokens home, or cells solved), and automatically restores the player's previous TabList header/footer/name when the match ends.

## Modern Plugin Integrations, World Policies & Behavior Config

GameCraft uses **pure-reflection hooks** (zero GPL plugin code bundled) so it works seamlessly alongside modern server ecosystems:

### 1. World Policies & Multiverse-Core (v4 & v5)
Control exactly which worlds or games are playable under `worlds:` in `config.yml` (supports exact names, trailing `*` wildcards, Nether/End toggles, per-game overrides, and **Multiverse-Core v4 & v5** world aliases):

```yaml
worlds:
  mode: blacklist          # blacklist | whitelist
  allowed-worlds:
    - world
    - lobby*
  blocked-worlds:
    - pvp_arena
  per-game-worlds:
    # Restrict specific games to specific worlds (optional)
    # monopoly: [arcade_world]
  allow-nether: true
  allow-end: true
  end-match-on-world-change: true
  sync-furniture-on-world-load: true
  use-multiverse-aliases: true
```

Run `/gc worlds` in-game to inspect your current world, its Multiverse alias, and whether matches are allowed. Players with `gamecraft.bypass.world` bypass world restrictions.

### 2. Plugin Behavior & WorldGuard Protection (`behavior:`)
Fine-tune match rules and anti-abuse controls in `config.yml`:
- `behavior.block-commands-in-match` & `behavior.allowed-commands-in-match` — prevents `/spawn`, `/home`, `/tpa`, etc. during active matches (bypassable via `gamecraft.bypass.commands`)
- `behavior.prevent-portal-in-match`, `behavior.prevent-teleport-in-match`, `behavior.prevent-combat-in-match`, `behavior.combat-tag-block-seconds`
- `behavior.match-cooldown-seconds` (bypassable via `gamecraft.bypass.cooldown`)
- `behavior.max-concurrent-matches` & `behavior.max-matches-per-world`
- `behavior.max-distance-from-table` — optional tether ending a match if a player walks away
- `behavior.allowed-gamemodes` & `behavior.require-on-ground`
- `behavior.respect-worldguard-protection: true` — checks WorldGuard `BUILD` permission before spawning temporary 3×3 tables; in protected spawns/hubs, GameCraft automatically uses a virtual anchor without modifying spawn blocks!

### 3. LuckPerms Optimization & Dynamic Contexts
When **LuckPerms 5.x** is installed (`integrations.luckperms.enabled: true`):
- **Cached permission optimization**: Reads LuckPerms' in-memory `User.getCachedData().getPermissionData()` with zero blocking I/O.
- **Fine-grained permission nodes**: `gamecraft.use`, `gamecraft.play.*`, `gamecraft.play.<game>`, `gamecraft.mode.switch`, `gamecraft.flag.change`, `gamecraft.chat.toggle`, `gamecraft.leaderboard`, `gamecraft.bypass.world`, `gamecraft.bypass.cooldown`, `gamecraft.bypass.commands`, `gamecraft.admin`.
- **Live ContextCalculator**: Exposes `gamecraft:in-game` (`true`/`false`), `gamecraft:game` (`chess`, `uno`, ...), `gamecraft:mode` (`2d`/`3d`/`bedrock`), and `gamecraft:in-match-chat` (`true`/`false`) so you can attach conditional LuckPerms permissions or chat prefixes while players are in a match (e.g., `/lp group default permission set some.perm false gamecraft:in-game=true`).

### 4. ViaVersion, ViaBackwards & ViaRewind Support
When **ViaVersion / ViaBackwards / ViaRewind** is installed (`integrations.viaversion.enabled: true`):
- **Minecraft `1.21.6+` (protocol `>= 771`)**: Full native 2D Dialogs (vanilla) or 3D Tables (modded).
- **Minecraft `1.8`–`1.21.5` (protocol `< 771`)**: Automatically switches to interactive **clickable chat Lobby, Setup, and Board menus** (`legacy-mode: chat-fallback`, or configure `allow-dialog` / `block`).
- **Minecraft `< 1.21.4` (`< 769`)**: Automatically omits `minecraft:item_model` DataComponents on hotbar controls for clean vanilla items.
- **Minecraft `< 1.16` (`< 735`)**: Automatically falls back from custom bitmap flag fonts (`gamecraft:flags`) to safe emoji/country badges.
- **Minecraft `< 1.12` (`< 335`, ViaRewind)**: Automatically sends ActionBar notifications instead of Advancement Toast packets (`safe-legacy-toasts: true`).

### 5. DiscordSRV Hook
When **DiscordSRV** is installed (`integrations.discordsrv.enabled: true`):
- Posts styled Discord embeds (or plain text) on match completions, win-streak milestones (`announce-streak-milestone: 5`), and optional multiplayer room openings (`announce-rooms: false`) to any configured DiscordSRV channel name (`global`) or numeric Discord channel ID.
- Optionally mentions linked Discord accounts (`mention-linked-accounts: false`).
- **Zero match-chat leaks**: Private GameCraft Match Chat cancels Paper's `AsyncChatEvent` at `EventPriority.HIGH` (before VentureChat and DiscordSRV's `MONITOR` listener), ensuring private match conversations never leak to Discord.

### 6. PlaceholderAPI (`%gamecraft_*%`)
When **PlaceholderAPI** is installed, GameCraft registers a non-blocking, 15-second cached expansion supporting both **online and offline players**:

| Placeholder | Output |
| --- | --- |
| `%gamecraft_modules_loaded%` / `%gamecraft_active_games%` / `%gamecraft_network_games%` | Loaded modules, local active matches, proxy network active matches |
| `%gamecraft_in_game%` / `%gamecraft_current_game%` / `%gamecraft_in_match_chat%` | `true`/`false`, active game ID (`chess` or `none`), match chat state |
| `%gamecraft_mode%` / `%gamecraft_bedrock_player%` / `%gamecraft_player_sitting%` | `2D` / `3D` / `Bedrock 3D` / `Legacy Chat`, Bedrock flag, chair state |
| `%gamecraft_client_version%` / `%gamecraft_client_protocol%` | ViaVersion client release label (e.g. `1.21.11`, `1.20.4`, `1.8.x`) & protocol |
| `%gamecraft_world_allowed%` / `%gamecraft_world_alias%` | Whether current world permits games & Multiverse alias |
| `%gamecraft_luckperms_group%` | Player's cached LuckPerms primary group |
| `%gamecraft_flag%` / `%gamecraft_flag_glyph%` / `%gamecraft_flag_emoji%` / `%gamecraft_country%` | ISO code (`BD`), PUA glyph, Unicode emoji, English country name |
| `%gamecraft_elo%`, `%gamecraft_wins%`, `%gamecraft_losses%`, `%gamecraft_draws%`, `%gamecraft_games%`, `%gamecraft_winrate%`, `%gamecraft_streak%`, `%gamecraft_best_streak%` | Overall player stats (append `_<game>` for per-game stats, e.g. `%gamecraft_elo_chess%`, `%gamecraft_winrate_uno%`) |
| `%gamecraft_top_<game>_<1..10>_<name\|elo\|wins\|losses\|draws\|winrate\|streak\|flag\|flag_emoji\|country>%` | Cached top-10 leaderboard entries for holograms/scoreboards (e.g. `%gamecraft_top_chess_1_name%`, `%gamecraft_top_overall_3_elo%`) |
| `%gamecraft_ai_enabled%` | `true` / `false` whether optional AI text service is configured |

Anonymous usage metrics are reported via bStats 3.2.1 under project ID `35705` (with 9 custom pie charts: loaded modules, matches by game, player client modes, match types, hooked plugins, storage backend, gameplay mode config, proxy type, and resource pack source).

## Platform notes

- **Vanilla Java clients** automatically play all 10 official games (plus enabled 3rd-party modules) in **2D interactive Dialogs** with custom pixel-art UI icons (accepting the GameCraft resource pack from `manifest.xml` or `config.yml`).
- **Modded Java clients** (Fabric or NeoForge universal mod for `1.21.11`, `26.1.2`, `26.2`, or `26.3`) default to animated **3D tabletops** and can switch freely between 2D and 3D via `/gc mode 2d|3d|auto` or the Lobby toggle.
- **Bedrock / Floodgate clients** connect through Geyser (`2.11.2+`) with `gc-geyser-addon.jar` enforcing `gamecraft-bedrock.mcpack` and strictly play via **3D tables + Cumulus `SimpleForm` UI** (never Java-font 2D dialogs).
