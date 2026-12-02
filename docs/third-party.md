# License & Third-party libraries and engines

## GameCraft license

GameCraft is proudly developed in **Bangladesh 🇧🇩** by [TIS199](https://github.com/TIS199) and licensed under the **[GNU Lesser General Public License v3.0 (LGPL-3.0)](../LICENSE)** (which incorporates the [GNU GPL v3.0](../COPYING)). Third-party game modules linking against `gamecraft-api` may be distributed under any license (open-source or proprietary) — see the **[3rd-Party Game Module Developer Guide](game-development/README.md)**.

Third-party libraries and assets retain their own respective licenses listed below.

## Chess

- [Chesslib](https://github.com/bhlangonijr/chesslib) provides move generation and chess-state validation for `chess.jar`. It is distributed under Apache License 2.0. Its license and notice files are included in the shaded Chess JAR.
- [Stockfish](https://github.com/official-stockfish/Stockfish) is the default UCI engine target, but no executable is bundled. Stockfish is GPLv3. Server owners who distribute a Stockfish executable must follow the upstream license terms for that binary.

Stockfish 16 is the default target, and the configured executable must identify itself as Stockfish during the UCI handshake. The version and path are server-owner settings. A server owner distributing the executable must follow Stockfish's license terms.

## Other games

The current Ludo, Chinese Checkers, Checkers, Monopoly, UNO, Solitaire, Sudoku, and Blackjack rules and lightweight opponents are implemented in this repository. They do not depend on an external game engine. New contributors and 3rd-party module authors should include the license and notices for any added library or engine in the module's packaged JAR and document the upstream source here.

## Design references & helper projects

- **[Rhea](https://github.com/DRE2N/Rhea)** *(DRE2N)* inspired GameCraft's bitmap-font interactive 2D Dialog board layout engine (`Rhea2DBoardEngine`, `gamecraft:board2d`). No Rhea source or binaries are bundled.
- **[open-toast](https://github.com/kxmpxtxnt/open-toast)** *(kxmpxtxnt)* inspired GameCraft's ephemeral hidden-advancement packet Toast dispatcher (`OpenToastPacketBridge`) for vanilla Java and Bedrock clients. No open-toast source or binaries are bundled.
- **[BetterChat](https://github.com/TISnoob/BetterChat)** provided the 249 country flag PNGs + rectangular Earth flag (`gamecraft:flags`, PUA `0xE000`–`0xE6FF`) and Paper flag integration pattern. National flag graphics originate from **[Twemoji](https://github.com/twitter/twemoji)** (CC BY 4.0 — see `resource-packs/src/main/licenses/BetterChat-Twemoji-NOTICE.md`).
- **[Chess-Vs-Gemini](https://github.com/TIS199/Chess-Vs-Gemini)** provided the 2D Staunton chess piece sprites rendered on GameCraft's 2D Chess board and Bedrock pack.
- **[ChessCraft](https://github.com/jpenilla/chesscraft)** *(Apache-2.0)* was consulted for in-world chess presentation and engine configuration ideas. No ChessCraft source files or assets are included.
- The 12 white and black 3D chess-piece models in the resource packs and Fabric/NeoForge client mods are based on **[WannaPlayChess? by FieldB0y](https://github.com/Field-Boy/WannaPlayChess)** *(MIT)*, with attribution and license text packaged in each Java pack and in the client JAR at `META-INF/NOTICE`.
- **[VentureChat](https://github.com/Aust1n46/VentureChat)** *(GPL-3.0)* and **[DiscordSRV](https://github.com/discordsrv/discordsrv)** *(GPL-3.0)* were consulted for pure-reflection runtime hooks (match chat channel isolation, JDA embeds, and Multiverse-Core v4/v5 lookup patterns). Neither plugin is compile-linked or bundled into any GameCraft artifact.
- **[discord-server-generator](https://github.com/TIS199/discord-server-generator)** *(TIS199)* was consulted as a reference for community Discord server generation patterns.
- The local `PlayingCards-1.16.4-main` source *(GPL-3.0)* was consulted as a design reference for physical card objects.

Card, casino chip, custom pixel-art UI icon (`gamecraft:icons`, 64 icons at `U+E700..U+E73F`), and furniture textures are generated from GameCraft's own pixel-art source. Third-party asset notices are stored under `resource-packs/src/main/licenses/`.
