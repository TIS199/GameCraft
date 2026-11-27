# GameCraft QA & Tester Guide

This guide walks testers step-by-step through verifying every part of GameCraft: **Paper core**, **all 8 games**, **3D Fabric client rendering & border bounds**, **unified Java & Bedrock resource packs**, **Geyser/Bedrock cross-play**, and **Velocity/BungeeCord multi-server rooms**.

---

## 1. Pre-Flight Build & Artifact Checklist

Run the full build and automated test suite first (requires JDK 25):

```sh
./gradlew check assembleDistribution
```

Verify that `build/distributions/` contains all **24** expected files:

| Category | Expected Files in `build/distributions/` |
| --- | --- |
| Paper Core | `GameCraft.jar` |
| Game Modules (8) | `chess.jar`, `checkers.jar`, `ludo.jar`, `chinese-checkers.jar`, `monopoly.jar`, `uno.jar`, `solitaire.jar`, `sudoku.jar` |
| Fabric Server + Client Mods (4) | `gamecraft-fabric-1.21.11-3.2467+1.21.11.jar`, `gamecraft-fabric-26.1.2-3.2467+26.1.2.jar`, `gamecraft-fabric-26.2-3.2467+26.2.jar`, `gamecraft-fabric-26.3-3.2467+26.3.jar` |
| NeoForge Server + Client Mods (4) | `gamecraft-neoforge-1.21.11-3.2467+1.21.11.jar`, `gamecraft-neoforge-26.1.2-3.2467+26.1.2.jar`, `gamecraft-neoforge-26.2-3.2467+26.2.jar`, `gamecraft-neoforge-26.3-3.2467+26.3.jar` |
| Proxy & Geyser (3) | `gc-velocity.jar`, `gc-bungeecord.jar`, `gc-geyser-addon.jar` |
| Unified Packs & Mappings (3) | `gamecraft-resource-pack.zip`, `gamecraft-bedrock.mcpack`, `gamecraft-mappings.json` |
| Developer SPI (do not install) | `gamecraft-api-3.2467.jar` |

---

## 2. Test Suite 1 — Single-Server Paper & Java Client Setup

### Setup steps
1. Start a clean **Paper 1.21.11** (Java 21+) or **Paper 26.x** (Java 25) test server with `GameCraft.jar` in `plugins/`.
2. Copy all 8 game JARs (`chess.jar` .. `sudoku.jar`) into `plugins/GameCraft/modules/`.
3. Edit `plugins/GameCraft/config.yml` and enable all 8 modules:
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
   ```
4. **Stockfish setup for Chess**:
   - Install Stockfish (`apt install stockfish` or download Stockfish 16 for your CPU) and either copy the binary to `plugins/GameCraft/games/chess/engines/stockfish-16` (`chmod +x`) or set `engine.path: "/usr/games/stockfish"` in `plugins/GameCraft/games/chess.yml`.
5. *(Optional Java pack hosting check)*: Set `resource-pack.enabled: true`, `resource-pack.host.enabled: true`, `resource-pack.host.port: 8765`, and `resource-pack.public-url: "http://127.0.0.1:8765/gamecraft.zip"` in `config.yml`.
6. Restart the Paper server.
7. Launch Minecraft Java with **Fabric Loader + Fabric API** and the matching `gamecraft-client-<mc-version>-3.2467.jar` in `.minecraft/mods/`.

### Pass criteria
- [ ] Server console logs all **8** modules loaded cleanly with zero exceptions.
- [ ] Joining with the Fabric client mod and running `/gc status` shows:
  - `Loaded modules: 8`
  - `Your client: ✓ Fabric 3D Mod Ready`
  - `In-Game HUD: Toasts=on • TabList=on • BossBar=on`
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
| **Ludo** (`ludo`) | `/gc play` -> Ludo -> 4 seats -> enable **2v2 Teams** or Free-for-All. Click the center 3D die (`Roll`). Test rolling a non-6 when all tokens are in the yard, rolling a 6, landing on an opponent vs a ★ safe square. | Full 15×15 Ludo cross board renders cleanly inside the 3×3 table. Rolling non-6 with no movable tokens cleanly passes turn after updating the die face (`dice-1`..`dice-6`). Rolling 6 exits the yard and grants a bonus roll. |
| **Chinese Checkers** (`chinese-checkers`) | `/gc play` -> Chinese Checkers -> vs Computer (2–6 seats). Click a marble, inspect adjacent steps and multi-hop chain destinations across other marbles. | All 121 star holes align with the hexagram board art; outer star tips stay inside the wooden border. Multi-hop destinations highlight and animate smoothly. |
| **Monopoly** (`monopoly`) | `/gc play` -> Monopoly -> vs Computer (4 seats). Click `Roll`, land on an unowned property, click the 3D `Buy` or `Skip` pad, then `End Turn`. | Tokens move clockwise around the 24 perimeter spaces with per-seat offsets so 4–6 tokens on `GO` never overlap or clip the rim. Cash, ownership markers, rent, and Chance/Chest messages update accurately. |
| **UNO** (`uno`) | `/gc play` -> UNO -> vs Computer (4 seats). Play matching color/number cards from the bottom card fan or press **Hotbar Slot 3** (*UNO Hand* overlay). Play a Wild card, pick a color pad, and test **UNO!** call when at 2 cards. | Card fan (even at 12+ cards) stays strictly inside the table border. Playing a Wild card shows Red/Yellow/Green/Blue pads on the table. Forgetting to call UNO before playing down to 1 card applies the penalty draw. |
| **Solitaire** (`solitaire`) | `/gc play` -> Solitaire (Draw-1 and Draw-3). Click the top-left Stock pile until empty, then click the empty slot to recycle Waste. Click a mid-stack face-up tableau card to move a partial run, and move Aces to Foundations. | Cards have proper playing-card proportions (`10×14`) with crisp rank/suit faces. Empty stock recycles waste cleanly. Deep tableau stacks compress spacing automatically so card 19 never crosses the south table rim. |
| **Sudoku** (`sudoku`) | `/gc play` -> Sudoku (`easy`). Click an empty cell on the 9×9 grid, then click a digit (`1`–`9`) on the south tray. Re-select that cell and test changing/clearing it or clicking `Cancel`. | Pre-filled puzzle **clue tiles** render with darker locked styling and cannot be overwritten; player-placed tiles use bright styling. Filling the board conflict-free wins the match and restores inventory. |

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

## 7. Test Suite 6 — Fabric & NeoForge Dedicated Servers + Cross-Loader Play

### Setup steps
1. **Fabric server** (`1.21.11` or `26.x`): Drop `gamecraft-fabric-<mc>-3.2467+<mc>.jar` + Fabric API into `mods/`. Drop all 8 game module JARs (`chess.jar` .. `sudoku.jar`) into `config/gamecraft/modules/`, enable them in `config/gamecraft/config.yml`, and configure Stockfish in `config/gamecraft/games/chess.yml`.
2. **NeoForge server** (`1.21.11` or `26.x`): Drop `gamecraft-neoforge-<mc>-3.2467+<mc>.jar` into `mods/`. Drop the exact same 8 game module JARs into `config/gamecraft/modules/`, enable them in `config/gamecraft/config.yml`, and configure Stockfish in `config/gamecraft/games/chess.yml`.

### Pass criteria
- [ ] Both Fabric and NeoForge dedicated servers boot cleanly with zero client-classloading crashes (`NoClassDefFoundError`) and log all 8 loaded modules.
- [ ] Running `/gc status` shows `Platform: Fabric` (or `Platform: NeoForge`), `Loaded modules: 8`, and `Your client: ✓ 3D Mod Ready`.
- [ ] **Cross-loader play**:
  - A **Fabric client** connects to a **NeoForge server** (and a **NeoForge client** connects to a **Paper** or **Fabric** server), opens `/gc play` native Dialogs, plays a full match on the 3D animated tabletop, sees live TabList + BossBar + Top-Right Toasts, and gets its saved inventory restored cleanly on exit.
- [ ] **Singleplayer / LAN**: Dropping `gamecraft-fabric-*.jar` or `gamecraft-neoforge-*.jar` into `.minecraft/mods/` with modules in `.minecraft/config/gamecraft/modules/` lets a solo player run `/gc play` directly in a Singleplayer world.

---

## 8. Test Suite 7 — Edge Cases, Security & Resilience

- [ ] **Mid-match disconnect**: Pull one player's connection mid-match. Verify the session ends cleanly, temporary tables (if auto-spawned) revert to air/original blocks, and the disconnected player gets their full inventory back on reconnect.
- [ ] **Spectator / grief check**: Have a 3rd player not in the match click pieces on an active table or try breaking/pistoning the table blocks — verify moves are ignored and blocks cannot be broken or pushed.
- [ ] **Server stop during active match**: Stop the server (`/stop`) while a match is in progress on a temporary table — verify inventories restore and temporary blocks clean up during `onDisable`.

---

## 9. Quick Troubleshooting Reference

| Symptom | Cause & Fix |
| --- | --- |
| `chess` is missing from `/gc play` | Stockfish binary is not configured or not executable. Check `plugins/GameCraft/games/chess.yml` (`engine.path`) and run `chmod +x` on the Stockfish binary, then restart. |
| Java player gets "Install the GameCraft Fabric client mod" | Client is vanilla or running a mismatched Minecraft version. Install Fabric Loader + Fabric API + matching `gamecraft-client-<version>-3.2467.jar` (`1.21.11`, `26.1.2`, `26.2`, or `26.3`). |
| Bedrock player sees plain paper icons in hotbar | `gc-geyser-addon.jar` is not in Geyser's `extensions/` folder, or Geyser wasn't restarted after adding it. Check Geyser startup logs for `Registered 200 GameCraft custom item definitions`. |
| Bedrock player gets a 2-column Dialog instead of icon `SimpleForm` | Geyser is running on a proxy without `floodgate-spigot` on Paper. Both UIs are fully playable; install `floodgate-spigot` (with proxy `send-floodgate-data: true`) on Paper if you want Cumulus `SimpleForm` button icons. |
| Cross-server `/gc invite` says player is offline | Verify `proxy.type` is set to `velocity` or `bungeecord` in `plugins/GameCraft/config.yml` on **every** Paper backend, and `gc-velocity.jar` / `gc-bungeecord.jar` is loaded on the proxy. |
