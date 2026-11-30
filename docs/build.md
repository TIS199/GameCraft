# Build and install artifacts

## Requirements

- JDK 25 to run Gradle and build all server, proxy, Geyser, pack, and Fabric 26.x artifacts.
- Python 3 with Pillow (`python3 -m pip install Pillow`) if regenerating textures/models via `:resource-packs:generatePacks`.
- Gradle is provided by the checked-in wrapper (`./gradlew`).
- Server, module, proxy, and Geyser sources compile to Java 21 bytecode using public APIs without NMS.

## Build the distribution

```sh
./gradlew check assembleDistribution
```

This compiles, tests, and collects all **24** release artifacts into `build/distributions/`:

- `GameCraft.jar` — Paper/Folia core plugin (`paper-plugin.yml`, Paper 1.21.11+ / 26.x), with `packs/gamecraft-resource-pack.zip` embedded inside.
- `gamecraft-fabric-<minecraft-version>-3.2467+<minecraft-version>.jar` — Universal **Fabric server + client** mod (4 builds: `1.21.11`, `26.1.2`, `26.2`, `26.3`), bundling `mod-common`, `gamecraft-api`, `snakeyaml`, and all 200 assets via JiJ.
- `gamecraft-neoforge-<minecraft-version>-3.2467+<minecraft-version>.jar` — Universal **NeoForge server + client** mod (4 builds: `1.21.11`, `26.1.2`, `26.2`, `26.3`), bundling `mod-common`, `gamecraft-api`, `snakeyaml`, and all 200 assets via Jar-in-Jar.
- `gamecraft-api-<version>.jar` — compile-time pure-Java SPI JAR for third-party game module developers (do not place in `plugins/` or `mods/`).
- `chess.jar`, `ludo.jar`, `chinese-checkers.jar`, `checkers.jar`, `monopoly.jar`, `uno.jar`, `solitaire.jar`, `sudoku.jar`, `blackjack.jar` — standalone pure-Java game modules placed in `plugins/GameCraft/modules/` (Paper) or `config/gamecraft/modules/` (Fabric & NeoForge).
- `gc-velocity.jar` — Velocity 3.4+ / 4.x proxy plugin for cross-server invites, automatic server switching, and `/gcnetwork`.
- `gc-bungeecord.jar` — BungeeCord / Waterfall proxy plugin for cross-server invites, automatic server switching, and `/gcnetwork`.
- `gc-geyser-addon.jar` — Geyser 2.11+ extension (placed in Geyser's `extensions/` folder) with `packs/gamecraft-bedrock.mcpack` embedded and automatic v2 registration for all 200 custom items.
- `gamecraft-resource-pack.zip` — single unified Java 1.21.11+ / 26.x resource pack containing all 8 games' 200 `items/*.json`, `models/item/*.json`, square `textures/item/*.png` assets, 249 Twemoji country flags (`font/flags.json`), and all 15 Rhea 2D interactive board sprite sheets (`font/board2d.json`, including Staunton chess pieces) at once.
- `gamecraft-bedrock.mcpack` — single unified Bedrock Edition resource pack (`manifest.json`, `textures/item_texture.json`, `texts/en_US.lang`, and 200 custom `textures/items/gamecraft_*.png` icons including Staunton chess pieces) for Geyser or manual Bedrock installation.
- `manifest.xml` (repository root) — central XML manifest template for announcements, core & module versioned downloads, optional 3D client mod links, and default Java/Bedrock resource pack URLs + SHA-1 hashes.
- `gamecraft-mappings.json` — standalone Geyser format-v2 custom item mappings file (only needed if you prefer manual Geyser `custom_mappings/` + `packs/` folders instead of `gc-geyser-addon.jar`).

Per-project outputs are also written under each subproject's `build/libs/` directory, and compiled packs are written to `resource-packs/build/packs/`.

## Install the core and selected games

1. Copy `GameCraft.jar` to the Paper server's `plugins/` folder and start once.
2. Copy each desired game JAR to `plugins/GameCraft/modules/`.
3. Add each module ID to `modules.enabled-games` in `plugins/GameCraft/config.yml`, for example:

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

4. Restart the server. GameCraft generates module defaults under `plugins/GameCraft/games/<id>.yml` (configure Stockfish in `games/chess.yml` before playing Chess).
5. **Java players**: Install Fabric Loader + Fabric API and place the matching `gamecraft-client-<minecraft-version>-<version>.jar` in `.minecraft/mods/`.
6. **Bedrock players (optional)**: Drop `gc-geyser-addon.jar` into Geyser's `extensions/` directory. See [Proxy and Geyser setup](proxy-and-geyser.md) for Velocity, BungeeCord, Geyser, and Floodgate details.

To build only the Fabric client mods into `build/client-mods/`:

```sh
./gradlew assembleClientMods
```

To regenerate and compile both unified Java and Bedrock resource packs at once:

```sh
./gradlew :resource-packs:generatePacks :resource-packs:buildPacks
```

## Build individual artifacts

```sh
./gradlew :paper-core:jar
./gradlew :gamecraft-api:jar
./gradlew :games:gc-chess:jar
./gradlew :games:gc-ludo:jar
./gradlew :games:gc-chinese-checkers:jar
./gradlew :games:gc-checkers:jar
./gradlew :games:gc-monopoly:jar
./gradlew :games:gc-uno:jar
./gradlew :games:gc-solitaire:jar
./gradlew :games:gc-sudoku:jar
./gradlew :games:gc-blackjack:jar
./gradlew :proxy-velocity:jar
./gradlew :proxy-bungeecord:jar
./gradlew :geyser-addon:jar
./gradlew :client-mods:fabric-1.21.11:remapJar
./gradlew :client-mods:fabric-26.1.2:jar
./gradlew :client-mods:fabric-26.2:jar
./gradlew :client-mods:fabric-26.3:jar
./gradlew :neoforge-mods:neoforge-1.21.11:jar
./gradlew :neoforge-mods:neoforge-26.1.2:jar
./gradlew :neoforge-mods:neoforge-26.2:jar
./gradlew :neoforge-mods:neoforge-26.3:jar
./gradlew :mod-common:check
./gradlew :resource-packs:buildPacks
```

## Compatibility notes

- **Paper / Folia**: `GameCraft.jar` declares `api-version: '1.21.11'` in `paper-plugin.yml` and compiles to Java 21 bytecode using public Paper & Adventure APIs (Paper Dialogs, Brigadier `LifecycleEvents.COMMANDS`, `DataComponentTypes.ITEM_MODEL`, Adventure `ResourcePackRequest`, Folia region/entity schedulers). Run Paper 1.21.11 on Java 21+ and Paper 26.x on Java 25.
- **Fabric & NeoForge**: The universal JARs share `mod-common`, use zero mixins, and load the same pure-Java game module JARs from `config/gamecraft/modules/`. NeoForge builds use ModDevGradle's binary patching (`isDisableRecompilation = true`) with sequential Gradle execution (`org.gradle.parallel=false`) so builds stay fast and memory-friendly on 6–8 GB RAM machines. See [Fabric & NeoForge guide](fabric-and-neoforge.md).
- **Velocity & BungeeCord**: `gc-velocity.jar` compiles against Velocity API 3.4.0 (Java 21 bytecode) and runs on Velocity 3.4+ and 4.x. `gc-bungeecord.jar` compiles against BungeeCord API `26.1-R0.1-SNAPSHOT` with shaded Gson and runs on modern BungeeCord/Waterfall builds.
- **Geyser & Floodgate**: `gc-geyser-addon.jar` targets Geyser API `2.11.2+` (format v2 `CustomItemDefinition` + `GeyserDefineResourcePacksEvent`). Paper's `BedrockBridge` optionally hooks Floodgate `2.2.4+` and Geyser API `2.11.2+` for Cumulus `SimpleForm` UIs, and falls back to Geyser-translated Paper Dialogs when Geyser runs exclusively on a proxy without Floodgate on Paper.
