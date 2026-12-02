# Proxy (Velocity / BungeeCord) & Geyser / Bedrock Setup Guide

GameCraft supports **Bedrock Edition cross-play** via GeyserMC + Floodgate and **multi-lobby networks** via Velocity or BungeeCord.

---

## Part 1: Geyser & Bedrock Edition Support

### Architecture overview

| Layer | Artifact | Role |
| --- | --- | --- |
| Geyser Extension | `gc-geyser-addon.jar` | Registers `gamecraft-bedrock.mcpack` (v1.2.1) automatically, maps all **221** Paper `DataComponentTypes.ITEM_MODEL` items (`minecraft:paper`) to Bedrock custom items + icons using Geyser's v2 `CustomItemDefinition` API, and optionally loads 3rd-party `.mcpack` / `.properties` packs from `extensions/gamecraft/third-party/`. |
| Bedrock Resource Pack | `gamecraft-bedrock.mcpack` | Single compiled Bedrock pack (v1.2.1) with `manifest.json`, `textures/item_texture.json`, `texts/en_US.lang`, and **221** square `textures/items/gamecraft_*.png` icons (including Blackjack casino chips/actions and `table-generic`/`chair-generic` for 3rd-party modules; already embedded inside `gc-geyser-addon.jar`, and also output standalone in `build/distributions/`). |
| Paper Bedrock Bridge | `GameCraft.jar` (`BedrockBridge`) | Detects Bedrock players (via Floodgate XUID `00000000-0000-0000-...`, Floodgate API, or Geyser API), bypasses the Java mod check, skips sending the Java `.zip` resource pack, strips MiniMessage tags & converts emoji symbols to clean Bedrock-safe text, gives a **Slot 3 "Open Board & Move"** hotbar item, and sends interactive Cumulus `SimpleForm` UIs (with custom `.mcpack` button icons) or Geyser-translated Paper Dialogs. |

### Option A (Recommended): Install `gc-geyser-addon.jar`

Works identically on **Geyser-Spigot**, **Geyser-Velocity**, **Geyser-BungeeCord**, and **Geyser Standalone** (`2.11.2+`):

1. Copy `build/distributions/gc-geyser-addon.jar` into Geyser's `extensions/` directory:
   - Geyser-Spigot: `plugins/Geyser-Spigot/extensions/gc-geyser-addon.jar`
   - Geyser-Velocity: `plugins/geyser-velocity/extensions/gc-geyser-addon.jar`
   - Geyser-BungeeCord: `plugins/Geyser-BungeeCord/extensions/gc-geyser-addon.jar`
   - Geyser Standalone: `extensions/gc-geyser-addon.jar`
2. Restart Geyser / the server.
3. On startup, Geyser logs:
   ```text
   GameCraft Geyser extension enabled (bedrockPack=true, customItemModels=221; Floodgate/Bedrock uses 3D tables + Cumulus Forms with bundled Bedrock pack).
   ```
   You do **not** need to copy `gamecraft-bedrock.mcpack` or `gamecraft-mappings.json` manually when using `gc-geyser-addon.jar`.
4. *(Optional 3rd-party module Bedrock packs)*: Place any community `.mcpack` or `.zip` resource packs — plus optional `.properties` custom item definitions using the format `<java-model-id>=<bedrock_icon_key>|<Display Name>` (see [Rendering, UI, Icons & Protocol Guide](game-development/rendering-ui-and-protocol.md#8-custom-bedrock-assets-for-3rd-party-modules-geyser-extension)) — inside `extensions/gamecraft/third-party/` and restart Geyser.

### Option B (Manual Geyser folders without the extension)

If you prefer not to run Geyser extensions:
1. Copy `build/distributions/gamecraft-bedrock.mcpack` into Geyser's `packs/` folder.
2. Copy `build/distributions/gamecraft-mappings.json` into Geyser's `custom_mappings/` folder.
3. Restart Geyser.

### Floodgate & Paper `config.yml` settings

On each Paper backend server running `GameCraft.jar`, check `plugins/GameCraft/config.yml`:

```yaml
bedrock:
  enabled: true
  auto-open-forms: true
  require-resource-pack: true
```

- **With Floodgate (`floodgate-spigot` on Paper, or `floodgate-velocity`/`floodgate-bungee` with `send-floodgate-data: true`) or `Geyser-Spigot` on Paper**:
  - `BedrockBridge` sends native **Cumulus `SimpleForm`s** complete with custom item icons (`textures/items/gamecraft_*.png`) for chess pieces, dice, UNO cards, wild colors, Sudoku digits, and action buttons.
- **Proxy-only Geyser without Floodgate on Paper**:
  - As long as player UUIDs use standard Floodgate XUID formatting (`00000000-0000-0000-...`), `BedrockBridge` still detects Bedrock players automatically and opens clean 2-column Paper Dialogs, which Geyser `2.11+` natively translates into Bedrock Forms!

### How Bedrock players play & cross-play with Java players

1. Join from Minecraft Bedrock Edition — Geyser prompts/downloads the GameCraft Bedrock pack automatically.
2. Run `/gc play` (or tap a GameCraft table) to open the game lobby dialog, start a solo/bot game, or join a Java player's room.
3. Whenever it is the Bedrock player's turn (and `bedrock.auto-open-forms: true`), the **GameCraft Board & Move** form pops up showing:
   - Current turn banner and board status summary
   - Every legal move/card/piece/destination button with its custom GameCraft icon
   - A **"Look at Table (Use Slot 3 to Re-open)"** button so the player can close the form anytime and re-open it on demand using **Hotbar Slot 3 (`🎮 Open Board & Move`)**.
4. In mixed **Java + Bedrock** matches, Java players see and click the animated 3D tabletop in the world while Bedrock players make moves from their Form — moves sync instantly in both directions.

---

## Part 2: Velocity & BungeeCord Multi-Server Support

### Features

- **Cross-server room invitations**: `/gc invite <player>` (and the `/gc play` -> *Manage Room* invite list) finds players across **all** Paper lobbies on the proxy, not just the host's current server.
- **One-click server switch & auto-seat**: Invited players on another server receive a clickable **`[Accept & Switch to <server>]`** chat button (or can run `/gc accept <host>` / `/gcnetwork join <host>`). The proxy switches them to the host's Paper server and automatically seats them in the waiting room upon arrival.
- **Network-wide match & player telemetry**: Backends exchange heartbeats with the proxy every 10 seconds over `gamecraft:proxy` (with 2-second debounced roster broadcasts to avoid login/switch packet storms), powering `/gcnetwork status` and PlaceholderAPI's `%gamecraft_network_games%`.
- **Client-spoof protection + Optional HMAC-SHA256 signing**: Both `gc-velocity.jar` and `gc-bungeecord.jar` intercept all `gamecraft:proxy` packets and strictly reject any packet whose sender is a player connection rather than a registered backend server. For extra defense-in-depth, you may optionally configure a shared secret (`proxy.secret` in Paper `config.yml`, matching `secret.txt` in the proxy plugin data directory or `GAMECRAFT_PROXY_SECRET` env var) so every `gamecraft:proxy` payload is HMAC-SHA256 authenticated.

### Velocity setup (`gc-velocity.jar`)

1. Copy `build/distributions/gc-velocity.jar` into Velocity's `plugins/` folder.
2. Ensure Velocity player info forwarding (`modern` or `bungeeguard`) is configured between Velocity and your Paper backends so player UUIDs match across servers.
3. On **each** Paper backend server, edit `plugins/GameCraft/config.yml`:
   ```yaml
   proxy:
     type: velocity
     secret: "" # Optional shared HMAC secret matching Velocity's plugins/gamecraft-velocity/secret.txt
   ```
4. *(Optional)* If you want shared persistent storage across lobbies, switch `storage.type` from `sqlite` to `mariadb` in `plugins/GameCraft/config.yml`.
5. Restart Velocity and the Paper backend servers.
6. Verify with `/gcnetwork status` (proxy command) and `/gc status` (Paper command).

### BungeeCord / Waterfall setup (`gc-bungeecord.jar`)

1. Copy `build/distributions/gc-bungeecord.jar` into BungeeCord's `plugins/` folder.
2. Enable `ip_forward: true` in BungeeCord `config.yml` and `proxies.bungee-cord.online-mode` in Paper `config/paper-global.yml` so UUIDs match across servers.
3. On **each** Paper backend server, edit `plugins/GameCraft/config.yml`:
   ```yaml
   proxy:
     type: bungeecord
     secret: "" # Optional shared HMAC secret matching BungeeCord's plugins/GameCraftBungee/secret.txt
   ```
4. Restart BungeeCord and the Paper backend servers.
5. Verify with `/gcnetwork status` and `/gc status`.
