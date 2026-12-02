package io.github.tis199.gamecraft.mod.config;

import io.github.tis199.gamecraft.mod.manifest.ManifestService;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Core GameCraft configuration for Fabric & NeoForge servers ({@code config/gamecraft/config.yml}). */
public final class ModConfig {
    private static final String DEFAULT_YAML = """
            config-version: 4

            manifest:
              enabled: true
              url: https://github.com/TIS199/GameCraft/manifest.xml
              allow-custom-hosts: false
              show-announcements: true

            updates:
              remind-admins-on-join: true
              auto-download-modules: false
              require-checksum: false

            gameplay:
              # Vanilla Java players automatically play in 2D Rhea Dialog mode.
              # Modded clients default to 3D and can switch freely via /gc mode 2d|3d|auto.
              enable-2d-mode: true
              default-modded-mode: 3d
              auto-open-2d-board: true

            worlds:
              # mode: blacklist (allow all dimensions EXCEPT blocked-worlds) OR whitelist (ONLY allowed-worlds)
              # Use Minecraft dimension IDs such as minecraft:overworld, minecraft:the_nether, minecraft:the_end
              mode: blacklist
              allowed-worlds: []
              blocked-worlds: []
              allow-nether: true
              allow-end: true
              end-match-on-world-change: true

            behavior:
              # Anti-abuse and modern modpack server compatibility controls
              match-cooldown-seconds: 0
              max-concurrent-matches: 0
              max-matches-per-world: 0
              prevent-combat-in-match: true
              luckperms-enabled: true
              viaversion-enabled: true
              viaversion-legacy-mode: chat-fallback

            flags:
              # Standalone country flags strictly inside GameCraft UIs, match chat, and leaderboards.
              enabled: true
              prompt-on-first-play: true
              use-glyphs: true

            chat:
              # Automatically isolates multiplayer match participants into a private Match Chat channel.
              auto-match-channel: true
              global-prefix: "!"

            resource-pack:
              # Default 'manifest' prompts unmodded Java players using manifest.xml's resource pack URL & SHA-1.
              # Allowed values: manifest, custom, disabled
              enabled: true
              source: manifest
              prompt-on-join: true
              skip-if-modded: true
              required: false
              public-url: ""
              sha1: ""
              prompt: "Download the GameCraft 2D Boards, Flags, Custom Icons & 3D Pieces resource pack?"

            modules:
              # Drop official game module JARs (chess.jar, checkers.jar, ludo.jar, chinese-checkers.jar,
              # monopoly.jar, uno.jar, solitaire.jar, sudoku.jar, blackjack.jar, roulette.jar) into config/gamecraft/modules/.
              auto-load-all: true
              enabled-games: []
              disabled-games: []
              # Community / 3rd-party GameCraft modules (disabled by default for security).
              # Enable here or via /gc thirdparty enable, then drop JARs into config/gamecraft/modules/third-party/.
              third-party:
                enabled: false
                directory: third-party
                scan-main-modules-dir: true
                allow-unverified-jars: true
                allowed-ids: []
                blocked-ids: []
                extra-manifests: []

            bedrock:
              # Floodgate / Geyser Bedrock players strictly use 3D + Forms/Dialogs with Bedrock resource pack required.
              enabled: true
              auto-open-forms: true
              require-resource-pack: true

            ui:
              # Live in-game HUD notifications: top-right Toasts, TabList seat rosters, active-turn BossBars,
              # and custom pixel-art textures for every emoji/symbol in GameCraft chat and dialogs.
              toasts: true
              tablist: true
              bossbar: true
              custom-emoji-textures: true
            """;

    private final Path file;
    private volatile YamlModuleConfiguration yaml;

    public ModConfig(Path configDir) {
        this.file = configDir.resolve("config.yml");
        reload();
    }

    public void reload() {
        try {
            YamlModuleConfiguration.writeIfAbsent(file, DEFAULT_YAML);
        } catch (IOException ignored) { }
        this.yaml = YamlModuleConfiguration.load(file);
    }

    public boolean manifestEnabled() { return yaml.getBoolean("manifest.enabled", true); }
    public String manifestUrl() { return yaml.getString("manifest.url").orElse(ManifestService.DEFAULT_MANIFEST_URL); }
    public boolean manifestAllowCustomHosts() { return yaml.getBoolean("manifest.allow-custom-hosts", false); }
    public boolean manifestShowAnnouncements() { return yaml.getBoolean("manifest.show-announcements", true); }

    public boolean remindAdminsOnJoin() { return yaml.getBoolean("updates.remind-admins-on-join", true); }
    public boolean autoDownloadModules() { return yaml.getBoolean("updates.auto-download-modules", false); }
    public boolean requireUpdateChecksum() { return yaml.getBoolean("updates.require-checksum", false); }

    public boolean enable2DMode() { return yaml.getBoolean("gameplay.enable-2d-mode", true); }
    public String defaultModdedMode() { return yaml.getString("gameplay.default-modded-mode").orElse("3d"); }
    public boolean autoOpen2DBoard() { return yaml.getBoolean("gameplay.auto-open-2d-board", true); }

    public String worldsMode() { return yaml.getString("worlds.mode").orElse("blacklist").toLowerCase(Locale.ROOT); }
    public List<String> allowedWorlds() { return yaml.getStringList("worlds.allowed-worlds"); }
    public List<String> blockedWorlds() { return yaml.getStringList("worlds.blocked-worlds"); }
    public boolean allowNether() { return yaml.getBoolean("worlds.allow-nether", true); }
    public boolean allowEnd() { return yaml.getBoolean("worlds.allow-end", true); }
    public boolean endMatchOnWorldChange() { return yaml.getBoolean("worlds.end-match-on-world-change", true); }

    public int matchCooldownSeconds() { return Math.max(0, yaml.getInt("behavior.match-cooldown-seconds", 0)); }
    public int maxConcurrentMatches() { return Math.max(0, yaml.getInt("behavior.max-concurrent-matches", 0)); }
    public int maxMatchesPerWorld() { return Math.max(0, yaml.getInt("behavior.max-matches-per-world", 0)); }
    public boolean preventCombatInMatch() { return yaml.getBoolean("behavior.prevent-combat-in-match", true); }
    public boolean luckPermsEnabled() { return yaml.getBoolean("behavior.luckperms-enabled", true); }
    public boolean viaVersionEnabled() { return yaml.getBoolean("behavior.viaversion-enabled", true); }
    public String viaVersionLegacyMode() { return yaml.getString("behavior.viaversion-legacy-mode").orElse("chat-fallback"); }

    public boolean isWorldAllowed(String dimensionKey) {
        if (dimensionKey == null || dimensionKey.isBlank()) return true;
        String lower = dimensionKey.toLowerCase(Locale.ROOT);
        String env = lower.contains("nether") ? "NETHER"
                : (lower.contains("the_end") || lower.equals("end")) ? "THE_END"
                : "NORMAL";
        io.github.tis199.gamecraft.mod.compat.WorldPolicyRules.Config policy =
                new io.github.tis199.gamecraft.mod.compat.WorldPolicyRules.Config(
                        "whitelist".equals(worldsMode()),
                        allowedWorlds(),
                        blockedWorlds(),
                        allowNether(),
                        allowEnd(),
                        java.util.Map.of());
        return io.github.tis199.gamecraft.mod.compat.WorldPolicyRules.evaluate(policy, dimensionKey, null, env, null).allowed();
    }

    public boolean flagsEnabled() { return yaml.getBoolean("flags.enabled", true); }
    public boolean promptFlagOnFirstPlay() { return yaml.getBoolean("flags.prompt-on-first-play", true); }
    public boolean flagGlyphsEnabled() { return yaml.getBoolean("flags.use-glyphs", true); }

    public boolean autoMatchChatEnabled() { return yaml.getBoolean("chat.auto-match-channel", true); }
    public String globalChatPrefix() { return yaml.getString("chat.global-prefix").orElse("!"); }

    public boolean resourcePackEnabled() { return yaml.getBoolean("resource-pack.enabled", true); }
    public String resourcePackSource() { return yaml.getString("resource-pack.source").orElse("manifest"); }
    public boolean resourcePackPromptOnJoin() { return yaml.getBoolean("resource-pack.prompt-on-join", true); }
    public boolean resourcePackSkipIfModded() { return yaml.getBoolean("resource-pack.skip-if-modded", true); }
    public boolean resourcePackRequired() { return yaml.getBoolean("resource-pack.required", false); }
    public String resourcePackPublicUrl() { return yaml.getString("resource-pack.public-url").orElse(""); }
    public String resourcePackSha1() { return yaml.getString("resource-pack.sha1").orElse(""); }
    public String resourcePackPrompt() {
        return yaml.getString("resource-pack.prompt")
                .orElse("Download the GameCraft 2D Boards, Flags & 3D Pieces resource pack?");
    }

    public boolean autoLoadAllModules() { return yaml.getBoolean("modules.auto-load-all", true); }
    public List<String> enabledGames() { return yaml.getStringList("modules.enabled-games"); }
    public List<String> disabledGames() { return yaml.getStringList("modules.disabled-games"); }

    public boolean thirdPartyEnabled() { return yaml.getBoolean("modules.third-party.enabled", false); }
    public String thirdPartyDirectory() {
        String dir = yaml.getString("modules.third-party.directory").orElse("third-party").trim();
        return dir.isEmpty() || dir.contains("..") || dir.contains("/") || dir.contains("\\") ? "third-party" : dir;
    }
    public boolean thirdPartyScanMainModulesDir() { return yaml.getBoolean("modules.third-party.scan-main-modules-dir", true); }
    public boolean thirdPartyAllowUnverifiedJars() { return yaml.getBoolean("modules.third-party.allow-unverified-jars", true); }
    public List<String> thirdPartyAllowedIds() { return yaml.getStringList("modules.third-party.allowed-ids"); }
    public List<String> thirdPartyBlockedIds() { return yaml.getStringList("modules.third-party.blocked-ids"); }
    public List<String> thirdPartyExtraManifests() { return yaml.getStringList("modules.third-party.extra-manifests"); }

    public boolean bedrockEnabled() { return yaml.getBoolean("bedrock.enabled", true); }
    public boolean bedrockAutoOpenForms() { return yaml.getBoolean("bedrock.auto-open-forms", true); }
    public boolean bedrockRequireResourcePack() { return yaml.getBoolean("bedrock.require-resource-pack", true); }

    public boolean toastsEnabled() { return yaml.getBoolean("ui.toasts", true); }
    public boolean tablistEnabled() { return yaml.getBoolean("ui.tablist", true); }
    public boolean bossbarEnabled() { return yaml.getBoolean("ui.bossbar", true); }
    public boolean customEmojiTexturesEnabled() { return yaml.getBoolean("ui.custom-emoji-textures", true); }

    public void setModuleEnabled(String id, boolean enabled) throws IOException {
        List<String> enabledList = new ArrayList<>(enabledGames());
        List<String> disabledList = new ArrayList<>(disabledGames());
        if (enabled) {
            disabledList.remove(id);
            if (!enabledList.contains(id)) enabledList.add(id);
        } else {
            enabledList.remove(id);
            if (!disabledList.contains(id)) disabledList.add(id);
        }
        writeConfig(enabledList, disabledList, thirdPartyEnabled(),
                new ArrayList<>(thirdPartyAllowedIds()), new ArrayList<>(thirdPartyBlockedIds()));
    }

    public void setThirdPartyEnabled(boolean enabled) throws IOException {
        writeConfig(new ArrayList<>(enabledGames()), new ArrayList<>(disabledGames()),
                enabled, new ArrayList<>(thirdPartyAllowedIds()), new ArrayList<>(thirdPartyBlockedIds()));
    }

    public void setThirdPartyAllowed(String id, boolean add) throws IOException {
        String norm = id.toLowerCase(Locale.ROOT);
        List<String> allowed = new ArrayList<>(thirdPartyAllowedIds());
        List<String> blocked = new ArrayList<>(thirdPartyBlockedIds());
        if (add) {
            blocked.removeIf(s -> s.equalsIgnoreCase(norm));
            if (allowed.stream().noneMatch(s -> s.equalsIgnoreCase(norm))) allowed.add(norm);
        } else {
            allowed.removeIf(s -> s.equalsIgnoreCase(norm));
        }
        writeConfig(new ArrayList<>(enabledGames()), new ArrayList<>(disabledGames()),
                thirdPartyEnabled(), allowed, blocked);
    }

    public void setThirdPartyBlocked(String id, boolean block) throws IOException {
        String norm = id.toLowerCase(Locale.ROOT);
        List<String> allowed = new ArrayList<>(thirdPartyAllowedIds());
        List<String> blocked = new ArrayList<>(thirdPartyBlockedIds());
        if (block) {
            allowed.removeIf(s -> s.equalsIgnoreCase(norm));
            if (blocked.stream().noneMatch(s -> s.equalsIgnoreCase(norm))) blocked.add(norm);
        } else {
            blocked.removeIf(s -> s.equalsIgnoreCase(norm));
        }
        writeConfig(new ArrayList<>(enabledGames()), new ArrayList<>(disabledGames()),
                thirdPartyEnabled(), allowed, blocked);
    }

    private void writeConfig(List<String> enabledList, List<String> disabledList,
                             boolean tpEnabled, List<String> tpAllowed, List<String> tpBlocked) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("config-version: 4\n\nmanifest:\n")
                .append("  enabled: ").append(manifestEnabled()).append('\n')
                .append("  url: ").append(manifestUrl()).append('\n')
                .append("  allow-custom-hosts: ").append(manifestAllowCustomHosts()).append('\n')
                .append("  show-announcements: ").append(manifestShowAnnouncements()).append('\n');
        sb.append("\nupdates:\n")
                .append("  remind-admins-on-join: ").append(remindAdminsOnJoin()).append('\n')
                .append("  auto-download-modules: ").append(autoDownloadModules()).append('\n')
                .append("  require-checksum: ").append(requireUpdateChecksum()).append('\n');
        sb.append("\ngameplay:\n")
                .append("  enable-2d-mode: ").append(enable2DMode()).append('\n')
                .append("  default-modded-mode: ").append(defaultModdedMode()).append('\n')
                .append("  auto-open-2d-board: ").append(autoOpen2DBoard()).append('\n');
        sb.append("\nworlds:\n")
                .append("  mode: ").append(worldsMode()).append('\n');
        appendList(sb, "  ", "allowed-worlds", allowedWorlds());
        appendList(sb, "  ", "blocked-worlds", blockedWorlds());
        sb.append("  allow-nether: ").append(allowNether()).append('\n')
                .append("  allow-end: ").append(allowEnd()).append('\n')
                .append("  end-match-on-world-change: ").append(endMatchOnWorldChange()).append('\n');
        sb.append("\nbehavior:\n")
                .append("  match-cooldown-seconds: ").append(matchCooldownSeconds()).append('\n')
                .append("  max-concurrent-matches: ").append(maxConcurrentMatches()).append('\n')
                .append("  max-matches-per-world: ").append(maxMatchesPerWorld()).append('\n')
                .append("  prevent-combat-in-match: ").append(preventCombatInMatch()).append('\n')
                .append("  luckperms-enabled: ").append(luckPermsEnabled()).append('\n')
                .append("  viaversion-enabled: ").append(viaVersionEnabled()).append('\n')
                .append("  viaversion-legacy-mode: ").append(viaVersionLegacyMode()).append('\n');
        sb.append("\nflags:\n")
                .append("  enabled: ").append(flagsEnabled()).append('\n')
                .append("  prompt-on-first-play: ").append(promptFlagOnFirstPlay()).append('\n')
                .append("  use-glyphs: ").append(flagGlyphsEnabled()).append('\n');
        sb.append("\nchat:\n")
                .append("  auto-match-channel: ").append(autoMatchChatEnabled()).append('\n')
                .append("  global-prefix: \"").append(globalChatPrefix().replace("\"", "\\\"")).append("\"\n");
        sb.append("\nresource-pack:\n")
                .append("  enabled: ").append(resourcePackEnabled()).append('\n')
                .append("  source: ").append(resourcePackSource()).append('\n')
                .append("  prompt-on-join: ").append(resourcePackPromptOnJoin()).append('\n')
                .append("  skip-if-modded: ").append(resourcePackSkipIfModded()).append('\n')
                .append("  required: ").append(resourcePackRequired()).append('\n')
                .append("  public-url: \"").append(resourcePackPublicUrl().replace("\"", "\\\"")).append("\"\n")
                .append("  sha1: \"").append(resourcePackSha1().replace("\"", "\\\"")).append("\"\n")
                .append("  prompt: \"").append(resourcePackPrompt().replace("\"", "\\\"")).append("\"\n");
        sb.append("\nmodules:\n");
        sb.append("  auto-load-all: ").append(autoLoadAllModules()).append('\n');
        appendList(sb, "  ", "enabled-games", enabledList);
        appendList(sb, "  ", "disabled-games", disabledList);
        sb.append("  third-party:\n")
                .append("    enabled: ").append(tpEnabled).append('\n')
                .append("    directory: ").append(thirdPartyDirectory()).append('\n')
                .append("    scan-main-modules-dir: ").append(thirdPartyScanMainModulesDir()).append('\n')
                .append("    allow-unverified-jars: ").append(thirdPartyAllowUnverifiedJars()).append('\n');
        appendList(sb, "    ", "allowed-ids", tpAllowed);
        appendList(sb, "    ", "blocked-ids", tpBlocked);
        appendList(sb, "    ", "extra-manifests", thirdPartyExtraManifests());
        sb.append("\nbedrock:\n  enabled: ").append(bedrockEnabled())
                .append("\n  auto-open-forms: ").append(bedrockAutoOpenForms())
                .append("\n  require-resource-pack: ").append(bedrockRequireResourcePack()).append('\n');
        sb.append("\nui:\n  toasts: ").append(toastsEnabled())
                .append("\n  tablist: ").append(tablistEnabled())
                .append("\n  bossbar: ").append(bossbarEnabled())
                .append("\n  custom-emoji-textures: ").append(customEmojiTexturesEnabled()).append('\n');
        Files.createDirectories(file.getParent());
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
        reload();
    }

    private static void appendList(StringBuilder sb, String indent, String key, List<String> items) {
        sb.append(indent).append(key).append(':');
        if (items == null || items.isEmpty()) {
            sb.append(" []\n");
            return;
        }
        sb.append('\n');
        for (String s : items) sb.append(indent).append("  - ").append(s).append('\n');
    }
}
