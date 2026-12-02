# GameCraft QA & Tester Guide

This guide walks testers step-by-step through verifying every part of GameCraft: **Paper core**, **all 10 official games (including Roulette)**, **opt-in 3rd-party module gating**, **64 custom pixel-art UI emoji textures**, **UNO pacing & attribution**, **Fabric & NeoForge across all 4 deployment modes**, **unified Java & Bedrock resource packs**, **Geyser/Bedrock cross-play**, and **Velocity/BungeeCord multi-server rooms**.

---

## 1. Pre-Flight Build & Artifact Checklist

Run the full build and automated test suite first (requires JDK 25):

```sh
./gradlew check assembleDistribution --max-workers=1
```

Verify that `build/distributions/` contains all **26** expected files:

| Category | Expected Files in `build/distributions/` |
| --- | --- |
| Paper Core | `GameCraft.jar` |
| Official Game Modules (10) | `chess.jar`, `checkers.jar`, `ludo.jar`, `chinese-checkers.jar`, `monopoly.jar`, `uno.jar`, `solitaire.jar`, `sudoku.jar`, `blackjack.jar`, `roulette.jar` |
| Fabric Server + Client Mods (4) | `gamecraft-fabric-1.21.11-3.3.2+1.21.11.jar`, `gamecraft-fabric-26.1.2-3.3.2+26.1.2.jar`, `gamecraft-fabric-26.2-3.3.2+26.2.jar`, `gamecraft-fabric-26.3-3.3.2+26.3.jar` |
| NeoForge Server + Client Mods (4) | `gamecraft-neoforge-1.21.11-3.3.2+1.21.11.jar`, `gamecraft-neoforge-26.1.2-3.3.2+26.1.2.jar`, `gamecraft-neoforge-26.2-3.3.2+26.2.jar`, `gamecraft-neoforge-26.3-3.3.2+26.3.jar` |
| Proxy & Geyser (3) | `gc-velocity.jar`, `gc-bungeecord.jar`, `gc-geyser-addon.jar` |
| Unified Packs & Mappings (3) | `gamecraft-resource-pack.zip`, `gamecraft-bedrock.mcpack`, `gamecraft-mappings.json` |
| Developer SPI (do not install) | `gamecraft-api-3.3.2.jar` |

---

## 2. Test Suite 1 — Single-Server Paper & Java Client Setup

### Setup steps
1. Start a clean **Paper 1.21.11** (Java 21+) or **Paper 26.x** (Java 25) test server with `GameCraft.jar` in `plugins/`.
2. Copy all 10 official game JARs from `build/distributions/` into `plugins/GameCraft/modules/`.
3. Edit `plugins/GameCraft/config.yml` and enable all 9 modules:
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
       enabled: false
   ```
4. **Stockfish setup for Chess**:
   - Install Stockfish (`apt install stockfish` or download Stockfish 16 for your CPU) and either copy the binary to `plugins/GameCraft/games/chess/engines/stockfish-16` (`chmod +x`) or set `engine.path: "/usr/games/stockfish"` in `plugins/GameCraft/games/chess.yml`.
5. *(Optional self-hosted Java pack check)*: Set `resource-pack.enabled: true`, `resource-pack.source: self-hosted`, `resource-pack.host.enabled: true`, `resource-pack.host.port: 8765`, and `resource-pack.public-url: "http://127.0.0.1:8765/gamecraft.zip"` in `config.yml`.
6. Restart the Paper server.
7. Launch Minecraft Java with **Fabric Loader (>=0.18.4) + Fabric API** and the matching `gamecraft-fabric-<mc-version>-3.3.2+<mc-version>.jar` (or NeoForge with `gamecraft-neoforge-<mc-version>-3.3.2+<mc-version>.jar`) in `.minecraft/mods/`.

### Pass criteria
- [ ] Server console logs all **10** official modules loaded cleanly with zero exceptions.
- [ ] Joining with the Fabric/NeoForge client mod and running `/gc status` shows:
  - `Loaded modules: 10`
  - `3D Mod Connected`
  - `In-Game HUD: Toasts=on • TabList=on • BossBar=on • Icons=on`
  - `3rd-Party Modules: off`
- [ ] **Custom Pixel-Art Emoji Textures (`gamecraft:icons`)**:
  - Open `/gc play`, `/gc lb`, `/gc status`, and finish a match — verify every badge (trophy, dice, playing card, casino chip, warning, clock, star, medal, checkmark) renders as a crisp custom 16×16 pixel-art icon with **zero missing-glyph tofu rectangles**.
  - Decline the resource pack on a vanilla client (or set `ui.custom-emoji-textures: false`) — verify clean readable fallbacks (`[WIN]`, `[BJ]`, `[!]`) appear with zero tofu boxes.
- [ ] **Match Timers (`/gc timer` & Setup Dialog)**: Test configuring clocks via both the Match Setup Dialog and `/gc timer 5+3`, `/gc timer 30s auto-move`, and `/gc timer unlimited` inside a waiting room — verify BossBar countdown progress, urgency color shifts (`<= 10s`), low-time Toast warnings, and timeout behavior (`eliminate`, `auto-move`, `skip-turn`, `draw-card`).
- [ ] **3rd-Party Module Gating**:
  - Place a 3rd-party `gamecraft-api` module JAR into `plugins/GameCraft/modules/third-party/` and run `/gc modules reload` while `modules.third-party.enabled: false` -> verify `/gc modules thirdparty` lists it as `BLOCKED` and it does **not** appear in `/gc play`.
  - Run `/gc thirdparty enable` -> verify it loads cleanly, appears in `/gc play` and `/gc lb`, renders its 2D Dialog buttons, 3D clickable pads, and Bedrock Form, and spawns on a `table-generic` / `chair-generic` table.
  - Test `/gc thirdparty allow <id>`, `/gc thirdparty block <id>`, `/gc thirdparty unblock <id>`, and `/gc thirdparty disable`.
- [ ] During any match in Suite 3 below, verify:
  - Your own moves and prompts always call you **`You`** (with your piece/token color, e.g. `You (● Red)`), other humans show their **Minecraft username**, and every computer bot has a **unique name + color** (`Stockfish [Easy]` in Chess; `Bot Nova (Yellow)`, `Bot Orion (Blue)`, `Bot Vega (Green)`, etc. in multi-bot games) — never generic `"Seat 1"` or `"Player 1"`.
  - Pressing **TAB** shows the live **GameCraft Match Players & Seats** scoreboard in the Tab header/footer, and your original TabList restores cleanly as soon as the match ends.
  - Top-right **GameCraft Toasts** slide in with custom GameCraft item icons on room invites, match start, turn switches, checks/captures/UNO calls, and match victory.
- [ ] If `resource-pack.enabled: true`, the client receives and loads `gamecraft-resource-pack.zip` (from `manifest.xml` by default or `config.yml`) with zero missing-texture purple/black checkerboards in the client log.
- [ ] Joining with a **vanilla Java client** (without the Fabric/NeoForge mod) shows `Your profile: [flag] Name • ✓ Vanilla Java (2D Dialog Mode)` in `/gc status`, prompts for their country flag on first `/gc play` (when BetterChat is absent), and launches every game directly in clickable **2D Rhea Dialogs** (Hotbar Slot 3 = `🗺 Open 2D Board`).
- [ ] Joining with the **Fabric/NeoForge client mod** defaults to **3D Tabletop** mode and allows switching freely via `/gc mode 2d`, `/gc mode 3d`, `/gc mode auto`, or the Lobby Dialog toggle button.
- [ ] **Flags & BetterChat isolation**: Verify `[flag] PLAYER_NAME` renders inside GameCraft match messages, Match Chat, TabList match HUD, and `/gc lb` leaderboards — and when BetterChat is NOT installed, verify outside global server chat and nametags are completely untouched. Test changing flags via `/gc flag` GUI and `/gc flag BD`.
- [ ] **Match Chat & VentureChat**: Start a 2-player multiplayer match and send normal chat — verify only match participants receive `[✦ Game] [flag] Name: msg`, prefixing with `!hello` sends to global chat, `/gc chat global` / `/gc chat match` toggles cleanly, and match end restores players to their previous chat channel (including VentureChat channels if installed).
- [ ] **Leaderboards & Database**: Complete a PvP match and a vs-Computer match, then open `/gc lb`, `/gc lb chess elo`, `/gc lb overall wins`, and `/gc stats` — verify flags, ELO ratings, W-L-D counts, and win streaks persist across server restart.
- [ ] **Central `manifest.xml`**: Configure `manifest.xml` URLs/hashes, then test `/gc news`, `/gc clientmod`, `/gc pack`, `/gc update check`, `/gc update core`, and `/gc update module chess`.
- [ ] **Modern Plugin Integrations & World/Behavior Policies**:
  - **PlaceholderAPI**: Run `/papi parse me %gamecraft_in_game%`, `%gamecraft_elo_chess%`, `%gamecraft_top_overall_1_name%`, `%gamecraft_world_alias%`, `%gamecraft_client_version%`.
  - **LuckPerms**: Verify `/gc status` shows `LuckPerms=hooked+ctx`, revoke `gamecraft.play.chess` on a test user (should block Chess only), and verify live context `gamecraft:in-game=true` updates when entering/exiting a match.
  - **ViaVersion / ViaBackwards / ViaRewind**: Connect with a `1.20.4` or `1.8.9` client via ViaBackwards/ViaRewind -> `/gc play` opens clickable chat Lobby/Setup/Board menus with zero packet kick/errors, and ViaRewind `1.8.9` receives ActionBar toasts instead of Advancement packets.
  - **Multiverse-Core & World Config**: Add a world (or its Multiverse alias) to `worlds.blocked-worlds` -> `/gc worlds` reports `Blocked` and `/gc play` refuses in that world (unless `gamecraft.bypass.world` is granted). Test `behavior.block-commands-in-match` (e.g. `/spawn` blocked mid-match) and `behavior.respect-worldguard-protection` (temporary tables in a WorldGuard spawn do not modify spawn blocks).
  - **DiscordSRV**: Finish a PvP or vs-Computer match longer than `min-duration-seconds` -> verify the styled match embed posts to the configured DiscordSRV channel, and verify private GameCraft Match Chat messages do **not** leak into Discord!

---

## 3. Test Suite 2 — Furniture, 3D Ratios & Table Border Bounds

Run as an operator (`gamecraft.admin`):

1. **Place every game's table & chair**:
   ```text
   /gc furniture table chess
   /gc furniture chair chess
   /gc furniture give table ludo
   /gc furniture give chair ludo
   ```
2. Right-click the ground with the given **Ludo Table** item and place **Ludo Chairs** on all 4 sides of the table.
3. Right-click a chair (or run `/gc sit`), then press Shift or run `/gc stand`.
4. Try breaking a table in Survival or Creative **without sneaking** (should be blocked), then **sneak + break** as admin or look at the table and run `/gc furniture remove`.

### Pass criteria
- [ ] Every game table occupies a clean **3×3 block (`3.0m × 3.0m`)** footprint (`SPRUCE_SLAB` server collision) with crisp, non-stretched square textures and 4 corner legs.
- [ ] Chairs placed next to any side of a table **automatically rotate** so their backrest faces outward and the seat faces the table.
- [ ] Right-clicking any GameCraft table opens the `/gc play` Paper Dialog (never a chest GUI).
- [ ] During active games in Suite 3 below, inspect all 4 edges of the wooden table border (`±1.3125m` inner rim): **no piece, card, promotion tray, dice pad, or selection marker renders outside the wooden border**.

---

## 4. Test Suite 3 — Per-Game Gameplay & Rules Matrix

Start each game via `/gc play` (test both **Play vs Computer** and **Create Multiplayer Room** where applicable). Verify that your survival/creative inventory is saved before the match and **100% restored** after `/gc forfeit` or match completion.

| Game | How to Test | Expected Result / Pass Criteria |
| --- | --- | --- |
| **Chess** (`chess`) | `/gc play` -> Chess -> vs Computer (`easy`). Move a pawn (`e2` -> `e4`), test canceling selection, test Hotbar Slot 2 (*Offer Draw*), and advance a pawn to the 8th rank for promotion. | Clicking a piece highlights it in gold and shows green legal destination markers. Stockfish replies within configured move time. Reaching the 8th rank displays Queen/Rook/Bishop/Knight + Cancel inside the near table rim. |
| **Checkers** (`checkers`) | `/gc play` -> Checkers -> vs Computer. Advance diagonally until a capture is available; set up a double-jump. | Compulsory capture rule is enforced (non-capture moves are not offered when a jump exists). Multi-jump chains keep the turn on the jumping piece until complete; 8th-row men crown into stacked Kings. |
| **Ludo** (`ludo`) | `/gc play` -> Ludo -> 4 seats -> enable **2v2 Teams** or Free-for-All. Click the center 3D die (`Roll`), watch computer bots take turns, and test captures & safe squares. | Full 15×15 Ludo cross board renders cleanly inside the 3×3 table. Bot turns pace in 2 readable steps (`bot-delay-ms: 1500` before rolling, `bot-step-delay-ms: 1100` before moving the chosen token) with clear `Move:` attribution, ActionBar, and Toasts in both vs-Computer and Multiplayer. Rolling 6 exits the yard and grants a bonus roll. |
| **Chinese Checkers** (`chinese-checkers`) | `/gc play` -> Chinese Checkers -> vs Computer (2–6 seats). Click a marble, inspect adjacent steps and multi-hop chain destinations across other marbles. | All 121 star holes align with the hexagram board art; outer star tips stay inside the wooden border. Multi-hop destinations highlight and animate smoothly. |
| **Monopoly** (`monopoly`) | `/gc play` -> Monopoly -> vs Computer (4 seats) **and** Multiplayer. Click `Roll`, land on an unowned property, click `Buy`/`Skip`, then `End Turn`, and watch bot turns. | Tokens move clockwise around the perimeter with per-seat offsets so 4–6 tokens never overlap. Bot turns pace across 3 readable phases (`bot-delay-ms: 1500` to roll → `bot-step-delay-ms: 1200` to buy/pass → `1200ms` to end turn) with clear `Last:` attribution, ActionBar, and Toasts for rolls, purchases, rent, and Chance/Chest events. |
| **UNO** (`uno`) | `/gc play` -> UNO -> vs Computer (4 seats) **and** Multiplayer (2+ humans). Play matching color/number cards, watch bots take turns, play Wild cards, and test **UNO!** calls. | Computer turns pause ~1.5s (`bot-delay-ms: 1500` in `uno.yml`) showing `<Bot> is thinking...` instead of instant moves. Every human or bot play clearly announces **who played which card** via chat, top-right Toast with that exact card's icon, card-place sound, and persistent `Last:` attribution across 2D header, 3D table status, BossBar, ActionBar, and TabList. Card fan stays strictly inside the table border. |
| **Solitaire** (`solitaire`) | `/gc play` -> Solitaire (Draw-1 and Draw-3). Click the top-left Stock pile until empty, then click the empty slot to recycle Waste. Click a mid-stack face-up tableau card to move a partial run, and move Aces to Foundations. | Cards have proper playing-card proportions (`10×14`) with crisp rank/suit faces. Empty stock recycles waste cleanly. Deep tableau stacks compress spacing automatically so card 19 never crosses the south table rim. |
| **Sudoku** (`sudoku`) | `/gc play` -> Sudoku (`easy`). Click an empty cell on the 9×9 grid, then click a digit (`1`–`9`) on the south tray. Re-select that cell and test changing/clearing it or clicking `Cancel`. | Pre-filled puzzle **clue tiles** render with darker locked styling and cannot be overwritten; player-placed tiles use bright styling. Filling the board conflict-free wins the match and restores inventory. |
| **Blackjack** (`blackjack`) | `/gc play` -> Blackjack -> customize **Rounds** (`3`/`5`/`7`/`10`), **Bankroll** (`$500`–`$5,000`), **Dealer Soft 17** (`S17`/`H17`), **Shoe Decks** (`1`/`2`/`6`), and **Late Surrender**; test Solo, vs Computer, and Multiplayer Room. | Custom host rules appear in the header (`Rules: ...`). Place a wager (`$10`–`$250` chips or All-In), then verify **Hit**, **Stand**, **Double Down**, **Split** (on pairs), **Insurance** (vs Dealer Ace), and **Late Surrender** (50% refund). Dealer reveals hole card and draws to 17 (respecting S17/H17), pays 3:2 on Natural Blackjack, and crowns the chip leader after the final round! |
| **Roulette** (`roulette`) | Start solo, with bots, and a room with bot fill enabled. Change host rules, place several wagers, undo one, and let a seat time out. | All players see one result per round. Outside bets lose on zero, straight-up zero pays, and the total stake respects the round cap. Verify that every client can lock wagers and sees the same winning pocket. |

---

## 5. Test Suite 4 — Geyser & Bedrock Edition Cross-Play

### Setup steps
1. Install **Geyser-Spigot** (or Geyser on Velocity/BungeeCord + Floodgate) on your test setup.
2. Copy `build/distributions/gc-geyser-addon.jar` into Geyser's `extensions/` folder (`plugins/Geyser-Spigot/extensions/`).
3. Ensure `bedrock.enabled: true` and `bedrock.auto-open-forms: true` in `plugins/GameCraft/config.yml`, then restart.

### Test cases & pass criteria
1. **Auto resource pack & custom items**:
   - Connect from **Minecraft Bedrock Edition** (Windows, Android, iOS, or Console).
   - [ ] Bedrock client automatically downloads and applies **GameCraft Bedrock Pack** (`gamecraft-bedrock.mcpack`) on join.
   - [ ] Bedrock client is **not** sent the Java `gamecraft-resource-pack.zip`.
   - [ ] `/gc status` on the Bedrock client shows `Client mod: Bedrock/Geyser (Forms UI)`.
2. **Solo / vs Computer on Bedrock**:
   - Run `/gc play` on Bedrock -> select **Checkers** or **Ludo** -> **Play vs Computer**.
   - [ ] Bedrock player enters the match without needing any Fabric mod.
   - [ ] Hotbar displays custom GameCraft icons (Forfeit, Status, **Slot 3: 🎮 Open Board & Move**, contextual actions) rather than plain paper items.
   - [ ] On the Bedrock player's turn, the **GameCraft Board & Move** `SimpleForm` opens automatically with custom icons next to each move button.
   - [ ] Tapping **"Look at Table (Use Slot 3 to Re-open)"** closes the form, and using **Hotbar Slot 3** re-opens the form immediately with current legal moves.
3. **Java + Bedrock cross-play room**:
   - Have a **Java** player (with Fabric mod) run `/gc play` -> **UNO** or **Chess** -> **Create Multiplayer Room (2 players)** -> invite the **Bedrock** player.
   - [ ] Bedrock player accepts via `/gc accept` or the `/gc room` dialog.
   - [ ] Host starts the match: the Java player sees and clicks the 3D animated tabletop while the Bedrock player plays via Cumulus Forms; turns alternate cleanly until match end.

---

## 6. Test Suite 5 — Velocity & BungeeCord Multi-Server Testing

### Setup steps
1. Configure a **Velocity** (`gc-velocity.jar` in Velocity `plugins/`) or **BungeeCord** (`gc-bungeecord.jar` in BungeeCord `plugins/`) proxy in front of **two** Paper backend servers (`lobby-1` and `lobby-2`), both running `GameCraft.jar` + game modules.
2. Set `proxy.type: velocity` (or `bungeecord`) in `plugins/GameCraft/config.yml` on **both** `lobby-1` and `lobby-2`.
3. Restart the proxy and both Paper servers.

### Test cases & pass criteria
1. **Network telemetry & status**:
   - Connect **Player A** to `lobby-1` and **Player B** to `lobby-2`.
   - Run `/gcnetwork status` and `/gc status`.
   - [ ] `/gcnetwork status` reports `2 backend(s)` and `2 player(s)`.
   - [ ] Starting a solo game on `lobby-1` increments active games in `/gcnetwork status` (and `%gamecraft_network_games%` on `lobby-2` if PlaceholderAPI is installed) within 10 seconds.
2. **Cross-server invite & automatic room transfer**:
   - On `lobby-1`, **Player A** creates a 2-player Checkers/UNO room via `/gc play` and invites **Player B** (`/gc invite <PlayerB>` or via the *Manage Room* dialog button labeled `Invite <PlayerB> (lobby-2)`).
   - [ ] **Player B** (while still on `lobby-2`) receives the yellow/green chat invite: `[Accept & Switch to lobby-1]`.
   - [ ] **Player B** clicks `[Accept & Switch to lobby-1]` (or runs `/gc accept <PlayerA>` / `/gcnetwork join <PlayerA>`).
   - [ ] Proxy transfers **Player B** from `lobby-2` to `lobby-1` and **automatically seats Player B in Player A's waiting room** (`2/2` filled) without needing a second command!
   - [ ] **Player A** clicks **Start Match** and both play normally.

---

## 7. Test Suite 6 — Fabric & NeoForge (All 4 Deployment Modes)

### Setup steps
1. **Fabric server** (`1.21.11` or `26.x`): Drop `gamecraft-fabric-<mc>-3.3.2+<mc>.jar` + Fabric API into `mods/`. Drop all 10 official game module JARs into `config/gamecraft/modules/`, enable them in `config/gamecraft/config.yml`, and configure Stockfish in `config/gamecraft/games/chess.yml`.
2. **NeoForge server** (`1.21.11` or `26.x`): Drop `gamecraft-neoforge-<mc>-3.3.2+<mc>.jar` into `mods/`. Drop the exact same 10 official game module JARs into `config/gamecraft/modules/`, enable them in `config/gamecraft/config.yml`, and configure Stockfish in `config/gamecraft/games/chess.yml`.

### Pass criteria (All 4 Modes for Both Fabric & NeoForge)
- [ ] **Mode 1 — Dedicated Server-Only (Vanilla Java Guests)**: Both Fabric and NeoForge dedicated servers boot cleanly with zero client-classloading crashes (`NoClassDefFoundError`) and log all 10 loaded modules. An **unmodded vanilla Java client** joins, runs `/gc play`, and completes a match in 2D Rhea Dialogs!
- [ ] **Mode 2 — Client + Server (Cross-Loader 3D)**: A **Fabric client** connects to a **NeoForge server** (and a **NeoForge client** connects to a **Paper** or **Fabric** server). `/gc status` shows `3D Mod Connected`, `/gc play` opens native Dialogs, 3D tabletop + TabList + BossBar + Toasts work, and `/gc mode 2d|3d` switches live.
- [ ] **Mode 3 — Singleplayer (Cheats OFF & Cheats ON)**: Drop the Fabric or NeoForge JAR into `.minecraft/mods/` with modules in `.minecraft/config/gamecraft/modules/`. Create a new Singleplayer world with **Allow Cheats: OFF** -> verify `/gc play`, `/gc timer`, `/gc modules`, `/gc thirdparty status`, and `/gc furniture` work cleanly for the Singleplayer owner, 3×3 temporary tables align cleanly on `SlabType.TOP` (`cy + 1.0`), GameCraft logs appear cleanly in `logs/latest.log`, and the 3D handshake succeeds immediately on world join.
- [ ] **Mode 4 — Open to LAN**: From Singleplayer, click **Open to LAN**. Have both a **modded LAN client** (3D tabletop) and a **vanilla LAN client** (2D Dialog) join the LAN world and play a multiplayer Blackjack or UNO match together!
- [ ] **Death & Restart Inventory Safety**: Die mid-match (or stop the server mid-match) -> verify saved inventory in `config/gamecraft/saved-inventories/` is cleanly restored on respawn or reconnect.

---

## 8. Test Suite 7 — Edge Cases, Security & Resilience

- [ ] **Mid-match disconnect or death**: Disconnect or die mid-match. Verify the session ends cleanly (or removes the player in 3+ player matches), temporary tables revert to original blocks, and the player gets their full inventory back on respawn/reconnect.
- [ ] **Spectator / grief check**: Have a 3rd player not in the match click pieces on an active table or try breaking/pistoning the table blocks — verify moves are ignored and blocks cannot be broken or pushed.
- [ ] **Server stop during active match**: Stop the server (`/stop`) while a match is in progress on a temporary table — verify inventories restore and temporary blocks clean up during shutdown.

---

## 9. Quick Troubleshooting Reference

| Symptom | Cause & Fix |
| --- | --- |
| `chess` is missing from `/gc play` | Stockfish binary is not configured or not executable. Check `plugins/GameCraft/games/chess.yml` (`engine.path`) and run `chmod +x` on the Stockfish binary, then restart. |
| 3rd-party module in `modules/third-party/` doesn't load | 3rd-party modules default to `modules.third-party.enabled: false` for safety. Run `/gc thirdparty enable` (or edit `config.yml`) and check `/gc modules thirdparty`. |
| Vanilla Java player sees tofu boxes instead of custom icons | Ensure the player accepted `gamecraft-resource-pack.zip` (`/gc pack`), or set `ui.custom-emoji-textures: false` in `config.yml` for ASCII fallbacks. |
| Java player wants 3D instead of 2D Dialogs | Install the matching universal mod (`gamecraft-fabric-<mc>-3.3.2+<mc>.jar` or `gamecraft-neoforge-<mc>-3.3.2+<mc>.jar`) in `.minecraft/mods/`. |
| Bedrock player sees plain paper icons in hotbar | `gc-geyser-addon.jar` is not in Geyser's `extensions/` folder, or Geyser wasn't restarted after adding it. Check Geyser startup logs for `GameCraft Geyser extension enabled (bedrockPack=true, customItemModels=221`. |
| Bedrock player gets a 2-column Dialog instead of icon `SimpleForm` | Geyser is running on a proxy without `floodgate-spigot` on Paper. Both UIs are fully playable; install `floodgate-spigot` (with proxy `send-floodgate-data: true`) on Paper if you want Cumulus `SimpleForm` button icons. |
| Cross-server `/gc invite` says player is offline | Verify `proxy.type` is set to `velocity` or `bungeecord` in `plugins/GameCraft/config.yml` on **every** Paper backend (and matching `proxy.secret` if enabled), and `gc-velocity.jar` / `gc-bungeecord.jar` is loaded on the proxy. |
