# Rendering, UI, Icons, HUDs & Protocol Guide

One of GameCraft's greatest superpowers is **write once, render everywhere**: a single call to `services.boards().publish(...)` renders your 3rd-party module simultaneously across **4 completely different Minecraft client types**, plus your player's Hotbar, ActionBar, BossBar, TabList, and Top-Right Toasts.

This guide documents **every exact rendering rule, reserved prefix, icon ID, custom emoji glyph, MiniMessage tag, JSON packet format, and Bedrock extension hook** verified directly from GameCraft's renderer implementations.

---

## Table of Contents

1. [How `GameBoardService.publish(...)` Drives All 4 Client Renderers](#1-how-gameboardservicepublish-drives-all-4-client-renderers)
2. [`MenuOption` Conventions, Reserved IDs & Private Hands](#2-menuoption-conventions-reserved-ids--private-hands)
3. [Hotbar Controls (Slots 1–8) & Free Built-In Custom Icons](#3-hotbar-controls-slots-18--free-built-in-custom-icons)
4. [Complete Catalog of All 64 Custom Pixel-Art Emoji Icons (`gamecraft:icons`)](#4-complete-catalog-of-all-64-custom-pixel-art-emoji-icons-gamecrafticons)
5. [Cross-Platform MiniMessage Formatting Reference](#5-cross-platform-minimessage-formatting-reference)
6. [Live Match HUDs: BossBar, TabList, Toasts, ActionBar & Sounds](#6-live-match-huds-bossbar-tablist-toasts-actionbar--sounds)
7. [Protocol v1 Wire Schema (`gamecraft:scene`, `gamecraft:client`, `gamecraft:furniture`)](#7-protocol-v1-wire-schema)
8. [Custom Bedrock Assets for 3rd-Party Modules (Geyser Extension)](#8-custom-bedrock-assets-for-3rd-party-modules-geyser-extension)

---

## 1. How `GameBoardService.publish(...)` Drives All 4 Client Renderers

When your module calls:

```java
services.boards().publish(session, activePlayerId, title, options, actionType);
```

GameCraft immediately fans out your state snapshot to every participant according to their client:

### 1.1 Vanilla Java Edition — Interactive 2D Dialogs (`Rhea2DBoardEngine.buildGenericFallback`)

For every non-official (3rd-party) `moduleId`, GameCraft builds a clean native Minecraft Dialog:
- **Dialog Title**: `✦ <moduleId> • 2D` (gold-orange gradient).
- **Header Body**:
  1. Turn badge: `✦ YOUR TURN` (green) when `privatePlayerId == null || privatePlayerId.equals(viewerId)`, otherwise `⏳ WAITING` (yellow) — followed by `• <title>`.
  2. Flagged player matchup bar (`[flag] You vs [flag] Opponent` + timer summary badge if timed).
  3. Status headline from the first `MenuOption` whose `id` is `"status"` or `"board"` (`status.title()`).
  4. Up to **12 lines** from `status.description()` rendered cleanly below the header (`Math.min(12, status.description().size())`).
- **Action Buttons**:
  - When it is the viewer's turn, every `MenuOption` whose `id` is **not** `"status"`, `"board"`, or `"draw-offer"` becomes a clickable gold button (`width = 140`, arranged in up to **4 columns**) with `description.get(0)` as its hover tooltip!
  - Standard buttons appended automatically:
    - `🤝 <Offer Draw>` (if `draw-offer` is in `options` and `supportsDrawOffer()` is `true`)
    - `🎲 Switch to 3D` (if the player has the Fabric/NeoForge client mod installed)
    - `🏳 Forfeit`
    - `Close (Slot 3 Reopens)`

> **Important Escaping Rule for `MenuOption`s:** Inside `buildGenericFallback`, GameCraft **escapes MiniMessage tags** inside `title`, `status.title()`, `status.description()`, and button `option.title()`. Therefore:
> - Put **clean plain text + Unicode emojis** (from the 64-icon table below!) inside `MenuOption` titles and descriptions — do **not** put raw `<green>` tags inside `MenuOption` strings!
> - Use full MiniMessage tags (`<#51CF66>`, `<gradient:#A:#B>`, `<bold>`) inside `session.broadcastMessage(...)`, `session.sendMessage(...)`, `session.broadcastPersonalized(...)`, `session.sendActionBar(...)`, `session.notifyToast(...)`, and `session.updateMatchHud(...)`!

### 1.2 Modded Fabric & NeoForge Java Clients — 3D Tabletops (`GameBoardRenderer.addGeneric` & `clickGeneric`)

For every 3rd-party `moduleId`, modded clients render your match on a sculpted 3×3 block **`table-generic`** tabletop (`±1.3125m` playable area at `origin.y + 0.01`, `SlabType.TOP`) surrounded by **`chair-generic`** seats:
- Filters `options` excluding `id.equals("status")`, `id.equals("board")`, and `id.startsWith("info:")`.
- Takes up to **12 clickable action pads** (`.limit(12)`) and arranges them in a neat auto-centered grid:
  - Columns: `Math.min(4, Math.max(1, n))` (up to 4 columns × 3 rows)
  - Spacing: `0.56m` on X and Z (fits cleanly inside the `±1.3125m` wooden table rim!)
  - Models: green `chess-move-marker` pad + `gamecraft-control` token above each pad.
  - Click radius: right-clicking within `0.26m` of any pad sends `GameAction(actionType, playerId, Map.of("choice", option.id()))` to the server!
- If there are **0** clickable options (e.g., waiting for opponent or bot), displays a single centered `gamecraft-control` token on the table.
- Players with the 3D mod can also click **Hotbar Slots 4–8** or press **Switch to 2D (`/gc mode 2d`)** anytime!

> **3D UX Design Tip:** Because `addGeneric` shows up to **12** tabletop pads (4×3) and Hotbar Slots 4–8 show up to **5** quick-actions, designing your turns around **2–12 clear choices** (or a 2-step **Pick Category/Row → Pick Square/Move** flow for larger boards!) makes your 3rd-party game feel super crisp in BOTH 2D and 3D!

### 1.3 Bedrock Edition — Geyser & Floodgate (`BedrockBridge`)

When a Bedrock player plays your 3rd-party module on Paper:
- **With Floodgate or Geyser-Spigot on Paper**: Opens a native **Cumulus `SimpleForm`** showing:
  - Title: `GameCraft • <title>`
  - Content: Turn banner + `status.title()` + every line of `status.description()` (with MiniMessage stripped and emojis converted via `GameCraftIcons.toFallbackText(...)` so zero tofu boxes ever appear!)
  - Buttons: Every playable option (skipping `status`, `board`, `selected:*`, `promoting:*`, `hand:*`), each automatically paired with a `.mcpack` button icon (`textures/items/gamecraft_table_generic.png` or a matching built-in icon if you reuse a well-known action ID — see Section 3!).
  - Bottom button: `"Look at Table (Use Slot 3 to Re-open)"`.
- **Proxy-only Geyser (no Floodgate on Paper)**: Automatically falls back to a 2-column Paper Dialog that Geyser `2.11+` translates into a Bedrock Form!

### 1.4 Legacy Java Clients (`1.8.x` – `1.21.5`, ViaVersion / ViaBackwards / ViaRewind)

When `integrations.viaversion.legacy-mode: chat-fallback` is active (the default):
- Displays your `title`, `status` lines, and clickable `[Button]` chat links invoking `/gc _choice` or `/gc _c` — so players all the way down to **Minecraft 1.8.9** can play your 3rd-party module!

---

## 2. `MenuOption` Conventions, Reserved IDs & Private Hands

### 2.1 Special & Reserved Option IDs

| Option ID / Prefix | Meaning Across Renderers |
| :--- | :--- |
| `"status"` or `"board"` | **Display-only state block** (never rendered as a clickable button/pad). `title` is the status headline; `description` holds up to **12** display lines for 2D/Bedrock/Legacy views. Always put this first in `options`! |
| `"info:*"` | Ignored by 3D `addGeneric` pads and rendered as plain text by `DialogMenuService`. (In 2D `buildGenericFallback`, put read-only lines inside `"status"` rather than `"info:*"` so they don't appear as buttons.) |
| `"draw-offer"` | Reserved for PvP draw offers when `module.supportsDrawOffer() == true`. Validated specially by `GameBoardServiceImpl.isValidChoice(...)` and mapped to Hotbar Slot 2 & the 2D standard Draw button. |
| `"play:*"` and `"hand:*"` | **Private hand options** when `module.hasPrivateHands() == true`! See Section 2.2 below. |
| `"selected:*"`, `"promoting:*"`, `"square:*"`, `"destination:*"`, `"cell:*"`, `"select:*"` | **Suppressed from Hotbar Slots 4–8** (so grid/board selection markers don't flood the player's hotbar). Also `selected:*`, `promoting:*`, and `hand:*` are skipped as Bedrock Form buttons. |

### 2.2 Implementing Private Hand Card Games (`hasPrivateHands() == true`)

If you are building a hidden-information card game (Poker, Crazy Eights, Hearts, Spades, Exploding Kittens, etc.):
1. Override `hasPrivateHands()` to return `true`.
2. When publishing for the active player (`privatePlayerId = activeHuman`), give playable cards IDs starting with **`play:`** (e.g. `"play:0"`, `"play:ace-spades"`) and unplayable/hold cards IDs starting with **`hand:`** (e.g. `"hand:2"`).
3. What GameCraft does for you automatically:
   - **Anti-Cheat Privacy**: In 3D `scene` packets sent to spectators and other players (whose UUID `!= privatePlayerId`), GameCraft **strips every `play:*` and `hand:*` option** before sending bytes over the network — other clients never receive your secret cards!
   - **2D Non-Turn Hand Viewing**: GameCraft caches each player's last private hand snapshot and automatically shows their own held cards (with `play:` downgraded to non-clickable `hand:`) while they wait for opponents' turns!
   - **Hotbar Slot 3 (`[3]`) on 3D Clients**: Automatically becomes **`🃏 My Cards`** (`open-hand`), letting the player inspect their hand screen!

### 2.3 Server-Side Validation, Rate-Limiting & Payload Size Limits

- **Snapshot Validation (`isValidChoice`)**: Before forwarding any 2D, 3D, Bedrock, or Legacy click to `module.onPlayerAction(action)`, GameCraft verifies:
  1. The session exists and is `IN_PROGRESS`.
  2. The clicking player is in `session.players()`.
  3. `actionType` matches the latest `publish(...)`.
  4. Either `privatePlayerId == null` or `privatePlayerId.equals(playerId)`.
  5. `choice` exists verbatim in the latest published `options` list (or is `"draw-offer"` when `supportsDrawOffer()` is true in PvP).
- **60ms Click Debounce**: GameCraft drops duplicate clicks from the same player within `60ms` (`60_000_000ns`).
- **30,000-Byte Scene Cap**: The JSON serialized `gamecraft:scene` packet must be `<= 30,000` UTF-8 bytes (and raw plugin message framing caps at `32,700` bytes). Keep option lists concise (typically `< 40` options) and descriptions brief so you stay well under ~5 KB!

---

## 3. Hotbar Controls (Slots 1–8) & Free Built-In Custom Icons

During any active match, GameCraft clears the participant's inventory (after saving it safely) and populates Slots 1–8 (indices `0..7`):

| Hotbar Slot (1-based) | Index | Control | Automatic Behavior |
| :---: | :---: | :--- | :--- |
| **Slot 1** | `0` | **✕ Forfeit** (`BARRIER`) | Opens Forfeit confirmation dialog |
| **Slot 2** | `1` | **🤝 Offer Draw** (`WHITE_BANNER`) **or** **✦ Match Status** (`gamecraft-control`) | Shows Offer Draw when `supportsDrawOffer() == true` in 2+P PvP; otherwise opens Match Status dialog |
| **Slot 3** | `2` | Mode-dependent primary button (`table-generic` for 3rd-party!) | • Vanilla 2D Java: **🗺 Open 2D Board**<br>• Bedrock: **🎮 Open Board & Move**<br>• Legacy `<1.21.6`: **💬 Show Moves (Chat)**<br>• Modded 3D + `hasPrivateHands()`: **🃏 My Cards**<br>• Modded 3D otherwise: **✦ Controls & Help** |
| **Slots 4–8** | `3..7` | **Up to 5 Quick-Action Items** | Automatically filled from your published `options` (first 5 options whose IDs are NOT `status`, `board`, `selected:*`, `promoting:*`, `square:*`, `destination:*`, `hand:*`, `play:*`, `cell:*`, `select:*`)! Remember: pass `activePlayerId` (non-null) as `privatePlayerId` so Slots 4–8 populate on **both** Paper AND Fabric/NeoForge! |

### Free Built-In Custom Icons for Your Action IDs!

If your 3rd-party module uses any of these **well-known `MenuOption.id()` values**, GameCraft automatically gives that Hotbar quick-action slot (AND its Bedrock Cumulus Form button!) a crisp custom item model instead of a generic Lime Dye:

| `MenuOption.id()` | Hotbar & 3D Model (`gamecraft:*`) | Bedrock Form Icon (`textures/items/*.png`) | Great For |
| :--- | :--- | :--- | :--- |
| `"roll"` | `dice` | `gamecraft_dice.png` | Dice / tabletop games |
| `"draw"` | `solitaire-deck` | `gamecraft_solitaire_deck.png` | Drawing a card / tile |
| `"pass"` | `uno-pass` | `gamecraft_uno_pass.png` | Passing a turn |
| `"buy"` | `action-buy` | `gamecraft_action_buy.png` | Buying / purchasing |
| `"skip"` | `action-skip` | `gamecraft_action_skip.png` | Skipping a step |
| `"end"` | `action-end` | `gamecraft_action_end.png` | Ending a turn |
| `"cancel"` / `"back"` | `action-cancel` | `gamecraft_action_cancel.png` | Going back / deselecting |
| `"hit"` | `action-hit` | `gamecraft_action_hit.png` | Card games (Hit / Take) |
| `"stand"` | `action-stand` | `gamecraft_action_stand.png` | Card games (Stand / Hold) |
| `"double"` | `action-double` | `gamecraft_action_double.png` | Doubling wager / move |
| `"split"` | `action-split` | `gamecraft_action_split.png` | Splitting a hand |
| `"deal"` | `action-deal` | `gamecraft_action_deal.png` | Starting a round / deal |
| `"insurance"` | `action-insurance` | `gamecraft_action_insurance.png` | Insurance / shield action |
| `"surrender"` | `action-surrender` | `gamecraft_action_surrender.png` | Folding / surrendering |
| `"bet:10"`, `"bet:25"`, `"bet:50"`, `"bet:100"`, `"bet:250"` | `blackjack-chip-<amt>` | `gamecraft_blackjack_chip_<amt>.png` | Wagering / betting games |
| `"wild:red"`, `"wild:yellow"`, `"wild:green"`, `"wild:blue"` | `uno-wild-<color>` | `gamecraft_uno_wild_<color>.png` | Color picker actions |
| `"promote:q"`, `"promote:r"`, `"promote:b"`, `"promote:n"` | `chess-white-<piece>` | `gamecraft_chess_white_<piece>.png` | Piece upgrade / promotion |
| Any other ID (e.g. `"col:0"`) | Vanilla `LIME_DYE` (enchanted glint) | `gamecraft_table_generic.png` | Custom game actions |

---

## 4. Complete Catalog of All 64 Custom Pixel-Art Emoji Icons (`gamecraft:icons`)

Normal Unicode emojis often render as missing-glyph tofu boxes (`☐`) in Minecraft. GameCraft automatically scans **every** MiniMessage string and plain UI text for these **64 registered emoji codepoints** and rewrites them into crisp 16×16 bundled pixel-art textures (`font: gamecraft:icons`, PUA `U+E700..U+E73F`) — and automatically degrades them to the safe **Fallback** text on Bedrock, `<1.16` ViaVersion clients, declined resource packs, or server console logs!

**You do NOT need to type PUA codepoints!** Simply write the normal Unicode emoji (e.g. `"🏆 Victory!"`, `"⏱ 0:30"`, `"🎲 Roll Dice"`) in your strings and GameCraft transforms it automatically.

- **Full-Color Icons (`#0`–`#59`, `U+E700..U+E73B`)**: Rendered with explicit `#FFFFFF` color so surrounding MiniMessage tags never tint the sprite.
- **Tintable Icons (`#60`–`#63`, `U+E73C..U+E73F`)**: Inherit the surrounding MiniMessage color (e.g. `<#51CF66>★</#51CF66>` turns the star emerald green!).

| # | Name | PUA | Emoji Trigger(s) (Use These in Java Strings!) | Unicode Hex | Tintable? | Safe Fallback |
| :-: | :--- | :---: | :---: | :--- | :---: | :--- |
| 0 | `trophy` | `U+E700` | 🏆 | `U+1F3C6` | No | `[WIN]` |
| 1 | `fire` | `U+E701` | 🔥 | `U+1F525` | No | `[HOT]` |
| 2 | `dice` | `U+E702` | 🎲 | `U+1F3B2` | No | `[DICE]` |
| 3 | `joker` | `U+E703` | 🃏 🎴 | `U+1F0CF`, `U+1F3B4` | No | `[CARD]` |
| 4 | `top_hat` | `U+E704` | 🎩 | `U+1F3A9` | No | `[HAT]` |
| 5 | `stopwatch` | `U+E705` | ⏱ ⏰ | `U+23F1`, `U+23F0` | No | `[TIME]` |
| 6 | `hourglass` | `U+E706` | ⏳ ⌛ | `U+23F3`, `U+231B` | No | `[WAIT]` |
| 7 | `warning` | `U+E707` | ⚠ | `U+26A0` | No | `[!]` |
| 8 | `lightning` | `U+E708` | ⚡ | `U+26A1` | No | `[!]` |
| 9 | `boom` | `U+E709` | 💥 | `U+1F4A5` | No | `[BOOM]` |
| 10 | `map` | `U+E70A` | 🗺 | `U+1F5FA` | No | `[MAP]` |
| 11 | `coffee` | `U+E70B` | ☕ | `U+2615` | No | `[COZY]` |
| 12 | `numbers` | `U+E70C` | 🔢 | `U+1F522` | No | `[#]` |
| 13 | `gear` | `U+E70D` | ⚙ | `U+2699` | No | `[CFG]` |
| 14 | `robot` | `U+E70E` | 🤖 | `U+1F916` | No | `[AI]` |
| 15 | `globe` | `U+E70F` | 🌍 🌐 🌎 🌏 | `U+1F30D`, `U+1F310`, `U+1F30E`, `U+1F30F` | No | `[NET]` |
| 16 | `police` | `U+E710` | 🚔 🚓 | `U+1F694`, `U+1F693` | No | `[JAIL]` |
| 17 | `house` | `U+E711` | 🏠 🏡 🏘 | `U+1F3E0`, `U+1F3E1`, `U+1F3D8` | No | `[HOME]` |
| 18 | `lock` | `U+E712` | 🔒 | `U+1F512` | No | `[LOCK]` |
| 19 | `unlock` | `U+E713` | 🔓 | `U+1F513` | No | `[OPEN]` |
| 20 | `money_bag` | `U+E714` | 💰 | `U+1F4B0` | No | `[$]` |
| 21 | `gamepad` | `U+E715` | 🎮 | `U+1F3AE` | No | `[PLAY]` |
| 22 | `chat` | `U+E716` | 💬 | `U+1F4AC` | No | `[CHAT]` |
| 23 | `medal_gold` | `U+E717` | 🥇 | `U+1F947` | No | `[1st]` |
| 24 | `medal_silver` | `U+E718` | 🥈 | `U+1F948` | No | `[2nd]` |
| 25 | `medal_bronze` | `U+E719` | 🥉 | `U+1F949` | No | `[3rd]` |
| 26 | `bank` | `U+E71A` | 🏦 | `U+1F3E6` | No | `[BANK]` |
| 27 | `search` | `U+E71B` | 🔎 🔍 | `U+1F50E`, `U+1F50D` | No | `[FIND]` |
| 28 | `flying_money` | `U+E71C` | 💸 | `U+1F4B8` | No | `[-$]` |
| 29 | `cash` | `U+E71D` | 💵 | `U+1F4B5` | No | `[$]` |
| 30 | `handshake` | `U+E71E` | 🤝 | `U+1F91D` | No | `[DRAW]` |
| 31 | `bell` | `U+E71F` | 🔔 | `U+1F514` | No | `[!]` |
| 32 | `flag_white` | `U+E720` | 🏳 🚩 | `U+1F3F3`, `U+1F6A9` | No | `[QUIT]` |
| 33 | `envelope` | `U+E721` | 📩 ✉ | `U+1F4E9`, `U+2709` | No | `[INV]` |
| 34 | `check` | `U+E722` | ✔ ✓ ✅ | `U+2714`, `U+2713`, `U+2705` | No | `✓` |
| 35 | `cross` | `U+E723` | ✖ ✕ ❌ | `U+2716`, `U+2715`, `U+274C` | No | `✕` |
| 36 | `play` | `U+E724` | ▶ | `U+25B6` | No | `>` |
| 37 | `skip` | `U+E725` | ⏭ | `U+23ED` | No | `>>` |
| 38 | `download` | `U+E726` | ⬇ | `U+2B07` | No | `[DL]` |
| 39 | `undo` | `U+E727` | ↩ ↺ | `U+21A9`, `U+21BA` | No | `[BACK]` |
| 40 | `refresh` | `U+E728` | ⟳ 🔄 🔁 ♻ | `U+27F3`, `U+1F504`, `U+1F501`, `U+267B` | No | `[SYNC]` |
| 41 | `infinity` | `U+E729` | ∞ | `U+221E` | No | `∞` |
| 42 | `sparkle` | `U+E72A` | ✦ ✨ 🎉 | `U+2726`, `U+2728`, `U+1F389` | No | `*` |
| 43 | `chip` | `U+E72B` | 🎰 🪙 | `U+1F3B0`, `U+1FA99` | No | `[BJ]` |
| 44 | `suit_heart` | `U+E72C` | ♥ | `U+2665` | No | `♥` |
| 45 | `suit_diamond` | `U+E72D` | ♦ | `U+2666` | No | `♦` |
| 46 | `suit_club` | `U+E72E` | ♣ | `U+2663` | No | `♣` |
| 47 | `suit_spade` | `U+E72F` | ♠ | `U+2660` | No | `♠` |
| 48 | `chess_w_king` | `U+E730` | ♔ | `U+2654` | No | `♔` |
| 49 | `chess_w_queen` | `U+E731` | ♕ | `U+2655` | No | `♕` |
| 50 | `chess_w_rook` | `U+E732` | ♖ | `U+2656` | No | `♖` |
| 51 | `chess_w_bishop` | `U+E733` | ♗ | `U+2657` | No | `♗` |
| 52 | `chess_w_knight` | `U+E734` | ♘ | `U+2658` | No | `♘` |
| 53 | `chess_b_king` | `U+E735` | ♚ | `U+265A` | No | `♚` |
| 54 | `chess_b_queen` | `U+E736` | ♛ | `U+265B` | No | `♛` |
| 55 | `chess_b_rook` | `U+E737` | ♜ | `U+265C` | No | `♜` |
| 56 | `chess_b_bishop` | `U+E738` | ♝ | `U+265D` | No | `♝` |
| 57 | `chess_b_knight` | `U+E739` | ♞ | `U+265E` | No | `♞` |
| 58 | `chess_pawn` | `U+E73A` | ♙ ♟ | `U+2659`, `U+265F` | No | `♙` |
| 59 | `checker_disc` | `U+E73B` | ⛀ ⛁ ⛂ ⛃ | `U+26C0`–`U+26C3` | No | `O` |
| 60 | `star` | `U+E73C` | ★ ⭐ | `U+2605`, `U+2B50` | **Yes** | `★` |
| 61 | `diamond_bullet` | `U+E73D` | ◆ | `U+25C6` | **Yes** | `◆` |
| 62 | `arrow_left` | `U+E73E` | ← ◀ | `U+2190`, `U+25C0` | **Yes** | `←` |
| 63 | `arrow_right` | `U+E73F` | → | `U+2192` | **Yes** | `→` |

> **Tip:** Optional emoji variation selector `U+FE0F` (e.g. `⏱️` vs `⏱`) is automatically consumed by `GameCraftIcons`, so both variants work identically. Avoid unregistered Unicode emojis (like 🐸 or 🚀) because Minecraft has no glyphs for them and will display tofu boxes!

---

## 5. Cross-Platform MiniMessage Formatting Reference

Paper uses Kyori Adventure `MiniMessage`, while Fabric & NeoForge use GameCraft's zero-dependency `MiniMessageParser`. Stick to this **guaranteed cross-platform tag subset** so your messages look 100% identical on Paper, Folia, Fabric, and NeoForge:

| Tag Syntax | Example | Supported on Paper + Fabric + NeoForge? |
| :--- | :--- | :---: |
| Named colors | `<gold>`, `<green>`, `<red>`, `<yellow>`, `<aqua>`, `<blue>`, `<gray>`, `<grey>`, `<dark_gray>`, `<dark_grey>`, `<white>`, `<black>`, `<dark_blue>`, `<dark_green>`, `<dark_aqua>`, `<dark_red>`, `<dark_purple>`, `<light_purple>` | **Yes** |
| 24-bit Hex RGB | `<#51CF66>Emerald</#51CF66>`, `<#FFD43B>Gold</#FFD43B>`, `<#FF6B6B>Coral</#FF6B6B>`, `<#74C0FC>Sky</#74C0FC>` | **Yes** |
| 2-Color Gradient | `<gradient:#FFB703:#FB8500>Title</gradient>` | **Yes** |
| Bold / Italic | `<bold>`, `<b>`, `<bold:false>`, `<!bold>`, `<italic>`, `<i>`, `<italic:false>`, `<!italic>` | **Yes** |
| Line breaks & Reset | `<newline>`, `<br>`, `<reset>` | **Yes** |
| Custom Font | `<font:namespace:key>...</font>` | **Yes** |
| Escaping literal `<` or `\` | `value.replace("\\", "\\\\").replace("<", "\\<")` | **Yes** |
| `<hover:...>`, `<click:...>`, `<rainbow>`, `<obfuscated>`, `<strikethrough>`, `<underlined>` | Paper Adventure only — **ignored/literal on Fabric & NeoForge!** | Paper only |

> **Security Rule:** ALWAYS escape player usernames and any dynamic strings before interpolating them into MiniMessage strings:
> ```java
> private static String escapeMini(String value) {
>     return value == null ? "" : value.replace("\\", "\\\\").replace("<", "\\<");
> }
> ```

---

## 6. Live Match HUDs: BossBar, TabList, Toasts, ActionBar & Sounds

### 6.1 Top-Right Toasts (`session.notifyToast`)

```java
session.notifyToast(
    playerId,         // UUID for one player, or null for ALL players in session
    "table-generic",  // Item model key under gamecraft:* (see list below)
    "<#FFD43B><bold>✦ Connect Four!</bold></#FFD43B>",
    "<#51CF66>Your turn to drop a disc</#51CF66>",
    "turn"            // Frame style!
);
```

- **Valid `frame` values**:
  - `"info"` (default) — Sky blue accent (`#4DABF7`), `TASK` advancement frame on vanilla/Bedrock.
  - `"goal"` or `"turn"` — Emerald green accent (`#51CF66`), `GOAL` advancement frame.
  - `"challenge"` or `"victory"` — Gold accent (`#FFD43B`), `CHALLENGE` advancement frame.
  - `"warning"` or `"danger"` — Coral red accent (`#FF6B6B`), `TASK` advancement frame.
- **Deduplication**: Identical toasts `(playerId, icon, plainTitle, plainSubtitle)` within **400ms** are automatically deduplicated.
- **Legacy `< 1.12` (ViaRewind)**: Automatically degrades to an ActionBar message so old clients are never kicked.
- **Useful Built-In `iconModel` Keys**:
  `"table-generic"`, `"gamecraft-control"`, `"dice"`, `"dice-1"`..`"dice-6"`, `"blackjack-chip-10"`, `"blackjack-chip-25"`, `"blackjack-chip-50"`, `"blackjack-chip-100"`, `"blackjack-chip-250"`, `"action-buy"`, `"action-skip"`, `"action-end"`, `"action-cancel"`, `"action-hit"`, `"action-stand"`, `"action-double"`, `"action-split"`, `"action-deal"`, `"action-insurance"`, `"action-surrender"`, `"solitaire-deck"`, `"uno-draw-pile"`, `"chess-white-king"`, `"chess-move-marker"`.

### 6.2 BossBar & TabList Match Roster (`session.updateMatchHud`)

```java
session.updateMatchHud(
    activePlayerId, // UUID of active human (BossBar GREEN for them, YELLOW for others), or null (PURPLE)
    progress,       // 0.0f..1.0f (use 1.0f when untimed, or timerRemaining/timerTotal when timed)
    urgent,         // true turns BossBar RED (use when <= 10 seconds left!)
    viewerId -> /* turn banner MiniMessage for BossBar & Tab header */,
    viewerId -> /* List<String> of MiniMessage lines for TabList footer seat roster */
);
```

- GameCraft automatically saves each player's original TabList header/footer/name on first update and **restores them cleanly** when the match ends or the player quits/forfeits!
- **Naming Convention**: Always personalize for `viewerId` — call the viewing player **`You`** (`<#51CF66><bold>You</bold></#51CF66>`), other human players by `escapeMini(session.playerName(id))` (`<#4DABF7>`), and bots by memorable names (`Bot Atlas`, `Bot Nova`, etc. in `<#FF922B>`).

### 6.3 ActionBar & Sound Effects

```java
session.sendActionBar(playerId, "<#FF6B6B>⚠ That column is full!</#FF6B6B>");
session.playSound(null, "minecraft:block.amethyst_block.place", 0.75f, 1.1f);
```

Recommended vanilla Minecraft sound IDs (work across `1.21.11` – `26.3` with zero custom pack needed):
- **Move / piece place**: `"minecraft:block.amethyst_block.place"` or `"minecraft:block.wood.place"`
- **Card deal / flip**: `"minecraft:item.book.page_turn"`
- **Dice roll**: `"minecraft:block.bone_block.place"` or `"minecraft:ui.stonecutter.take_result"`
- **Turn chime / alert**: `"minecraft:block.note_block.pling"`
- **Urgent tick (<= 5s)**: `"minecraft:block.note_block.hat"`
- **Error / timeout buzz**: `"minecraft:block.note_block.bass"`

---

## 7. Protocol v1 Wire Schema

Modules do **not** construct raw packets directly (always call `GameBoardService.publish`), but understanding the exact wire JSON helps when debugging with modded clients:

### Channels
- **`gamecraft:scene`** (Server → Client, VarInt-prefixed UTF-8 JSON, max 30,000 bytes):
  - `hello_ack`: `{"protocol":1,"kind":"hello_ack"}`
  - `scene`:
    ```json
    {
      "protocol": 1,
      "kind": "scene",
      "session": "550e8400-e29b-41d4-a716-446655440000",
      "game": "connect-four",
      "world": "minecraft:overworld",
      "x": 100.5,
      "y": 65.0,
      "z": -42.5,
      "title": "Connect Four • Alice's Turn (Red)",
      "actionType": "connect-four-drop",
      "options": [
        {"id": "status", "title": "Alice's Turn (Red)", "description": ["...", "..."]},
        {"id": "col:0", "title": "Drop Col 1", "description": ["Drop your Red disc into column 1"]}
      ]
    }
    ```
  - `open_hand`: Same schema as `scene` with `"kind": "open_hand"` (sent only to the owning player when `hasPrivateHands() == true`).
  - `toast`: `{"protocol":1,"kind":"toast","icon":"table-generic","frame":"info","title":"...","subtitle":"...","accent":-11684873}`
  - `clear`: `{"protocol":1,"kind":"clear","session":"550e8400-e29b-41d4-a716-446655440000"}`
- **`gamecraft:client`** (Client → Server, max 4,096 bytes):
  - `hello`: `{"protocol":1,"kind":"hello"}`
  - `action`: `{"protocol":1,"kind":"action","session":"<uuid>","actionType":"<type>","choice":"<optionId>"}`
  - `open_hand`: `{"protocol":1,"kind":"open_hand","session":"<uuid>"}`
- **`gamecraft:furniture`** (Server → Client): Syncs persistent and temporary tables/chairs (`table-generic` / `chair-generic` for 3rd-party modules) within 64 blocks.

---

## 8. Custom Bedrock Assets for 3rd-Party Modules (Geyser Extension)

If you want custom Bedrock icons/textures for your 3rd-party module alongside `gc-geyser-addon.jar`, GameCraft's Geyser extension automatically loads companion packs and item mappings dropped into:

```text
<geyser-data>/extensions/gamecraft/third-party/
├── connect-four-bedrock.mcpack       (any .mcpack or .zip is auto-registered!)
└── connect-four.properties           (optional custom item definitions)
```

### Exact `.properties` File Format

Verified directly from `GameCraftGeyserExtension.java`:

```properties
# Format: <java-model-id>=<bedrock_icon_key>|<Display Name>
# Maps Java minecraft:paper DataComponentTypes.ITEM_MODEL "gamecraft:<java-model-id>"
# to Bedrock CustomItemDefinition "gamecraft:<safe_name>" using icon "<bedrock_icon_key>"!

connect-four-red=connect_four_red|Connect Four Red Disc
connect-four-yellow=connect_four_yellow|Connect Four Yellow Disc
```

- Lines starting with `#` or blank lines are ignored.
- `<java-model-id>` is lowercased and registered under namespace `gamecraft:<java-model-id>`.
- `<bedrock_icon_key>` must match a key inside your `.mcpack`'s `textures/item_texture.json` (e.g. `"connect_four_red": { "textures": "textures/items/connect_four_red" }`).
- `<Display Name>` is optional (defaults to `<java-model-id>`).
- Restart Geyser and confirm startup logs show `thirdPartyPacks=1` and an increased `customItemModels=` count!

---

## Next Step

Proceed to **[Advanced Patterns, Concurrency, Testing & Publishing](advanced-patterns-and-publishing.md)** for deep guidance on Folia thread safety, 3+ player forfeits, `StorageService`, security hardening, troubleshooting, and shipping your module to server owners.
