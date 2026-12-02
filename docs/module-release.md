# Publishing a game module

GameCraft supports both **official modules** (listed in `manifest.xml` and `modules/manifest.json`) and **opt-in 3rd-party modules** loaded locally from `plugins/GameCraft/modules/third-party/` (Paper) or `config/gamecraft/modules/third-party/` (Fabric & NeoForge).

`modules/manifest.json` lists all 9 official GameCraft modules (`chess`, `checkers`, `ludo`, `chinese-checkers`, `monopoly`, `uno`, `solitaire`, `sudoku`, `blackjack`) with their release URLs and SHA-256 checksums. You can install official modules automatically via `/gc update module all`, or install local/3rd-party module JARs by copying them into the `modules/` or `modules/third-party/` folder.

> **3rd-Party Module Security Gate:** For server safety, 3rd-party modules are **disabled by default** (`modules.third-party.enabled: false` in `config.yml`). Server admins must opt in via `config.yml` or `/gc thirdparty enable`, and can enforce allowlists/blocklists with `/gc thirdparty allow <id>` and `/gc thirdparty block <id>`.

## Release steps

1. Build the module JAR and verify it loads on the GameCraft API version it declares (`apiVersion() <= 1`).
2. Publish the JAR as an asset on a GitHub release (or distribute it directly for `modules/third-party/`). Use a stable HTTPS asset URL that returns the JAR bytes.
3. Compute the SHA-256 of the exact uploaded file:

   ```sh
   sha256sum example.jar
   ```

4. *(For official or self-hosted JSON registries)* Add/update its manifest entry in `modules/manifest.json` and publish that registry at a GitHub or `raw.githubusercontent.com` URL.
5. For **3rd-party modules**, ask server owners to:
   - Drop `example.jar` into `plugins/GameCraft/modules/third-party/` (Paper) or `config/gamecraft/modules/third-party/` (Fabric/NeoForge).
   - Run `/gc thirdparty enable` (or set `modules.third-party.enabled: true` in `config.yml`), optionally allowlist the ID with `/gc thirdparty allow example`, and run `/gc modules reload` (or restart).

Never edit the checksum after upload unless the asset bytes also change. The loader validates it before the file is moved into the module cache.

## Manifest schema

The root object requires `schemaVersion`, `apiVersion`, and `modules`. Each module entry requires `id`, `version`, `url`, and `sha256`:

```json
{
  "schemaVersion": 1,
  "apiVersion": 1,
  "modules": [
    {
      "id": "example",
      "version": "0.1.0",
      "url": "https://github.com/OWNER/REPOSITORY/releases/download/example-v0.1.0/example.jar",
      "sha256": "REPLACE_WITH_64_HEX_CHARACTERS_FROM_SHA256SUM"
    }
  ]
}
```

Use a real 64-character hexadecimal checksum in a published manifest. Module IDs must match `[a-z][a-z0-9-]{1,31}` and the module descriptor ID. The loader currently accepts only HTTPS URLs whose host is `github.com`, `raw.githubusercontent.com`, or a subdomain of `githubusercontent.com`. The manifest schema and API version must be `1` or an API version supported by the installed core; a registry API version greater than the core's version is rejected.

## Cache and activation

Official modules are cached as `plugins/GameCraft/modules/<id>.jar` (Paper) or `config/gamecraft/modules/<id>.jar` (Fabric/NeoForge), while 3rd-party modules live in the configured `modules/third-party/` subfolder. A first download is saved directly as `<id>.jar`. If a module JAR already exists and its checksum changes, the new JAR is staged as `<id>.pending.jar` and promoted automatically on the next startup or module reload.

When **zero matches are active**, server operators (or Singleplayer world owners) can safely reload modules without restarting the server via `/gc modules reload` or `/gc thirdparty reload`. During a reload, GameCraft disables every loaded `GameModule` (`onDisable()`), closes its isolated `URLClassLoader`, promotes any `.pending.jar` files, re-reads `config.yml`, and re-scans `modules/` and `modules/third-party/`. If any match is currently in progress, the reload is refused cleanly so active sessions are never disrupted.

The loader verifies SHA-256 checksums during download, uses atomic file moves when available, and discovers `GameModule` providers through Java `ServiceLoader`. It also validates descriptor IDs (`[a-z][a-z0-9-]{1,31}`) and rejects modules whose `apiVersion()` is newer than the installed core (`1`). Keep old releases available if servers may still run older module versions.

## Compatibility, trust, and 3rd-party publishing

Declare the lowest GameCraft API version the module actually needs (`1`). Compile against the separate `gamecraft-api-3.3.2.jar` artifact as `compileOnly` and **never** shade or package duplicate `io.github.tis199.gamecraft.api.*` classes into your module JAR. Test the module JAR and its dependency packaging on both Paper and Fabric/NeoForge before publishing. The checksum detects accidental or uncoordinated changes; it does not replace reviewing and trusting the code publisher, since the server runs downloaded module code.

For a full walkthrough on packaging, shading private dependencies, writing JUnit 5 tests, and publishing community modules, see **[Advanced Patterns, Testing & Publishing](game-development/advanced-patterns-and-publishing.md)**.
