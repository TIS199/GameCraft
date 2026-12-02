# GameCraft documentation

GameCraft is a modular **Paper/Folia**, **Fabric**, and **NeoForge** lobby-games platform with Velocity, BungeeCord, and Geyser/Bedrock cross-play support.

- [Paper/Folia server setup, commands, game installation, and configuration](server-setup.md)
- [Fabric & NeoForge server, client, and Singleplayer/LAN setup](fabric-and-neoforge.md)
- [Proxy (Velocity / BungeeCord) and Geyser / Bedrock setup](proxy-and-geyser.md)
- [QA & Tester Guide](tester-guide.md)
- [Build and artifact guide](build.md)
- [Game-module developer guide](game-development/README.md)
- [Module release registry and checksums](module-release.md)
- [Third-party libraries and engine licenses](third-party.md)
- [Third-party asset notices: WannaPlayChess (MIT)](../resource-packs/src/main/licenses/WannaPlayChess-MIT.txt) & [BetterChat / Twemoji Flags (CC BY 4.0)](../resource-packs/src/main/licenses/BetterChat-Twemoji-NOTICE.md)
- [Central `manifest.xml` template](../manifest.xml)
- [GameCraft License — GNU LGPL v3.0](../LICENSE) ([GNU GPL v3.0 base text](../COPYING))

> Proudly made in **Bangladesh 🇧🇩** by [TIS199](https://github.com/TIS199) and released under the **GNU LGPL-3.0** license.

## Current scope

The repository includes separate pure-Java source/build modules for **9 official games**: Chess, Ludo, Chinese Checkers, Checkers, Monopoly, UNO, Solitaire, Sudoku, and **Blackjack** (with customizable host casino rules), plus opt-in **3rd-party game module support** (`modules.third-party.enabled: false` by default). `assembleDistribution` emits a separate JAR for each official module. None of the server cores embed these games; install each selected module JAR under `plugins/GameCraft/modules/` (Paper) or `config/gamecraft/modules/` (Fabric & NeoForge) — or download them from `manifest.xml` via `/gc update module all`.

- **Paper / Folia core** (`GameCraft.jar`): Loads official and opt-in 3rd-party modules, renders 64 bundled custom pixel-art UI emoji textures (`gamecraft:icons`) with safe fallbacks, manages hardened SQLite WAL / MariaDB storage (profiles, flags, ELO, leaderboards, match history), Rhea 2D Dialog gameplay + 3D mod protocol with live 2D/3D switching, PlaceholderAPI (online/offline + top-10), LuckPerms (cached checks + live contexts), ViaVersion/ViaBackwards/ViaRewind (`1.8`–`1.21.5` chat fallback), Multiverse-Core v4/v5 + per-world/per-game policies, WorldGuard build awareness, DiscordSRV rich embeds, VentureChat & BetterChat reflection hooks, bStats (`#35705`), native PaperMC Dialogs, Brigadier commands (`/gc modules`, `/gc thirdparty`), persistent 3×3 tables & chairs, live TabList + BossBar + Toast HUDs, `manifest.xml` updater/announcements/resource pack prompting, Velocity/BungeeCord cross-server rooms (with optional HMAC signing), and Bedrock Forms.
- **Fabric & NeoForge universal server + client mods** (`gamecraft-fabric-<mc>-3.3.2+<mc>.jar` and `gamecraft-neoforge-<mc>-3.3.2+<mc>.jar` for `1.21.11`, `26.1.2`, `26.2`, `26.3`): Powered by shared pure-Java `mod-common`, working across all 4 deployment modes (**Client + Server**, **Dedicated Server-Only**, **Singleplayer**, and **Open to LAN**), running full GameCraft server hosting (2D Rhea Dialogs for unmodded Java + 3D mod protocol + 2D/3D switching, 64 custom pixel-art icons, standalone country flags, standalone Match Chat channels, database-backed ELO/Win leaderboards, `manifest.xml` updates/resource packs, native Minecraft Dialogs, Brigadier `/gc`, persistent furniture, TabList/BossBar/Toast HUDs, external official + opt-in 3rd-party `config/gamecraft/modules/*.jar`) AND full 3D client rendering across Paper, Fabric, and NeoForge servers.
- **Bedrock Edition / Geyser gameplay**: Strictly 3D tabletop + Cumulus Forms with `gamecraft-bedrock.mcpack` required via `gc-geyser-addon.jar` (which embeds `gamecraft-bedrock.mcpack` with crisp Staunton chess sprites, registers all **217** Geyser v2 custom item mappings automatically, and supports optional 3rd-party `.mcpack`/`.properties` extensions) plus Paper's `BedrockBridge`.
- **Velocity & BungeeCord multi-server support**: `gc-velocity.jar` and `gc-bungeecord.jar` synchronize active match counts and player presence across backend Paper lobbies over `gamecraft:proxy` (with debounced broadcasts and optional HMAC shared-secret verification) and handle cross-server `/gc invite` and automatic server switching into the host's waiting room.
