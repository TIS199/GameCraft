# Build and install artifacts

## Requirements

- JDK 25 to run Gradle and build all server, proxy, Geyser, pack, and Fabric/NeoForge 26.x artifacts.
- Optional: Python 3 with Pillow (`python3 -m pip install Pillow`) to regenerate base sprites via `generate_java_packs.py`; `:resource-packs:generateJavaPacks` also runs pure-Java `SyncNewAssets.java` automatically (no Python required) to compile all 64 custom emoji icons, Blackjack & 3rd-party assets, and sync all 8 Fabric/NeoForge mods.
- Gradle is provided by the checked-in wrapper (`./gradlew`).
- Server, module, proxy, and Geyser sources compile to Java 21 bytecode using public APIs without NMS.

## Build the distribution

```sh
./gradlew check assembleDistribution --max-workers=1
```

This compiles, tests, and collects all **25** release artifacts into `build/distributions/`:

- `GameCraft.jar` — Paper/Folia core plugin (`paper-plugin.yml`, Paper 1.21.11+ / 26.x), with `packs/gamecraft-resource-pack.zip` embedded inside.
- `gamecraft-fabric-<minecraft-version>-3.3.2+<minecraft-version>.jar` — Universal **Fabric server + client** mod (4 builds: `1.21.11`, `26.1.2`, `26.2`, `26.3`), bundling `mod-common`, `gamecraft-api`, `snakeyaml`, 217 3D models, 64 custom pixel-art icons, 249 flags & 16 2D board sheets via JiJ.
- `gamecraft-neoforge-<minecraft-version>-3.3.2+<minecraft-version>.jar` — Universal **NeoForge server + client** mod (4 builds: `1.21.11`, `26.1.2`, `26.2`, `26.3`), bundling `mod-common`, `gamecraft-api`, `snakeyaml`, and all assets via Jar-in-Jar (`FMLModType: GAMELIBRARY`).
- `gamecraft-api-<version>.jar` — compile-time pure-Java SPI JAR for third-party game module developers (declare as `compileOnly` in your module project; do **not** place in `plugins/` or `mods/`). See the [3rd-Party Quickstart Tutorial](game-development/quickstart-tutorial.md).
- `chess.jar`, `ludo.jar`, `chinese-checkers.jar`, `checkers.jar`, `monopoly.jar`, `uno.jar`, `solitaire.jar`, `sudoku.jar`, `blackjack.jar` — 9 standalone pure-Java official game modules placed in `plugins/GameCraft/modules/` (Paper) or `config/gamecraft/modules/` (Fabric & NeoForge).
- `gc-velocity.jar` — Velocity 3.4+ / 4.x proxy plugin for cross-server invites, automatic server switching, optional HMAC signing, and `/gcnetwork`.
- `gc-bungeecord.jar` — BungeeCord / Waterfall proxy plugin for cross-server invites, automatic server switching, optional HMAC signing, and `/gcnetwork`.
- `gc-geyser-addon.jar` — Geyser 2.11+ extension (placed in Geyser's `extensions/` folder) with `packs/gamecraft-bedrock.mcpack` (v1.2.0) embedded and automatic v2 registration for all **217** custom items (+ optional `third-party/` packs).
- `gamecraft-resource-pack.zip` — single unified Java 1.21.11+ / 26.x resource pack containing all 9 official games' + generic 3rd-party **217** `items/*.json`, `models/item/*.json`, square `textures/item/*.png` assets, **64** custom 16×16 pixel-art emoji icons (`font/icons.json`), **249** Twemoji country flags (`font/flags.json`), and all **16** Rhea 2D interactive board sprite sheets (`font/board2d.json`, including Staunton chess pieces and Blackjack cards/felt).
- `gamecraft-bedrock.mcpack` — single unified Bedrock Edition resource pack (v1.2.0: `manifest.json`, `textures/item_texture.json`, `texts/en_US.lang`, and **217** custom `textures/items/gamecraft_*.png` icons) for Geyser or manual Bedrock installation.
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
       - blackjack
     third-party:
       enabled: false   # Opt-in for community modules in modules/third-party/
   ```

4. Restart the server (or run `/gc modules reload` when no matches are active). GameCraft generates module defaults under `plugins/GameCraft/games/<id>.yml` (configure Stockfish in `games/chess.yml` before playing Chess).
5. **Java players (optional 3D)**: Vanilla Java players automatically play in 2D Dialogs! For 3D tabletops, install Fabric Loader + Fabric API + `gamecraft-fabric-<mc>-3.3.2+<mc>.jar` (or NeoForge + `gamecraft-neoforge-<mc>-3.3.2+<mc>.jar`) in `.minecraft/mods/`.
6. **Bedrock players (optional)**: Drop `gc-geyser-addon.jar` into Geyser's `extensions/` directory. See [Proxy and Geyser setup](proxy-and-geyser.md) for Velocity, BungeeCord, Geyser, and Floodgate details.

To build only the Fabric & NeoForge universal mods into `build/client-mods/`:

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

## Automated Builds & Releases via GitHub Actions

If you do not want to compile all 19 subprojects locally (e.g., on a low-RAM machine), GameCraft ships two ready-to-use GitHub Actions workflows on `ubuntu-latest` with Temurin JDK 25:

1. **Continuous Integration ([`.github/workflows/ci.yml`](../.github/workflows/ci.yml))**:
   - Runs automatically on every push to `main` and every pull request (or manually from the **Actions** tab).
   - Executes `./gradlew check assembleDistribution`, dynamically verifies every official game module + core/mod/pack artifact and Fabric/NeoForge Jar-in-Jar packaging, and uploads the compiled artifacts for 14 days.
2. **Compile & Publish Release ([`.github/workflows/release.yml`](../.github/workflows/release.yml))**:
   - Triggers automatically when you push a version tag such as `v3.3.3` (`git tag v3.3.3 && git push origin v3.3.3`), **or** manually via **Actions → Release — Compile & Publish GitHub Release → Run workflow**!
   - **Multi-Branch & Pre-Release Support**:
     - Enter any development branch in the **`branch`** input (e.g. `feat/roulette`) or select it via GitHub's *Use workflow from* dropdown.
     - Non-`main` branches are **always published as GitHub Pre-releases** (`--prerelease --latest=false`) so they never overwrite the stable `Latest` release.
     - Every pre-release version **always embeds the 7-char git commit ID** (prefixed with `g` for strict SemVer 2.0.0 compatibility across Paper, Fabric, and NeoForge) — e.g. `3.3.3-feat-roulette.g7995bc5` (or custom `prerelease_label` like `3.3.3-rc.1.g7995bc5`).
     - When `update_manifests` is enabled, `.github/scripts/update_manifest_hashes.py` refreshes `manifest.xml` and `modules/manifest.json` (including auto-discovering new game module JARs and normalizing mod URLs to GitHub Releases `%2B` encoding) and commits them **only back to that target branch** (never touching `main` during a feature-branch pre-release).
     - Optional `draft` (for review before going public) and `skip_tests` (allowed on pre-releases only; stable `main` releases always run the full `check` suite).
     - Generates a full changelog + ready-to-paste `config.yml` `manifest.url` snippet pointing to `https://raw.githubusercontent.com/TIS199/GameCraft/<branch>/manifest.xml` so testers can point a staging server directly at a development branch!

## Compatibility notes

- **Paper / Folia**: `GameCraft.jar` declares `api-version: '1.21.11'` in `paper-plugin.yml` and compiles to Java 21 bytecode using public Paper & Adventure APIs (Paper Dialogs, Brigadier `LifecycleEvents.COMMANDS`, `DataComponentTypes.ITEM_MODEL`, Adventure `ResourcePackRequest`, Folia region/entity schedulers). Run Paper 1.21.11 on Java 21+ and Paper 26.x on Java 25.
- **Fabric & NeoForge**: All 4 Fabric universal JARs and 4 NeoForge universal JARs share `mod-common`, use zero mixins, and load the exact same 9 official (plus opt-in 3rd-party) pure-Java game module JARs from `config/gamecraft/modules/`. NeoForge builds use ModDevGradle's binary patching (`isDisableRecompilation = true`) with sequential Gradle execution (`org.gradle.parallel=false`) so builds stay fast and memory-friendly on 6–8 GB RAM machines. See [Fabric & NeoForge guide](fabric-and-neoforge.md).
- **Velocity & BungeeCord**: `gc-velocity.jar` compiles against Velocity API 3.4.0 (Java 21 bytecode) and runs on Velocity 3.4+ and 4.x. `gc-bungeecord.jar` compiles against BungeeCord API `26.1-R0.1-SNAPSHOT` with shaded Gson and runs on modern BungeeCord/Waterfall builds.
- **Geyser & Floodgate**: `gc-geyser-addon.jar` targets Geyser API `2.11.2+` (format v2 `CustomItemDefinition` + `GeyserDefineResourcePacksEvent`). Paper's `BedrockBridge` optionally hooks Floodgate `2.2.4+` and Geyser API `2.11.2+` for Cumulus `SimpleForm` UIs, and falls back to Geyser-translated Paper Dialogs when Geyser runs exclusively on a proxy without Floodgate on Paper.
