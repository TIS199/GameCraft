package io.github.tis199.gamecraft.mod.module;

import io.github.tis199.gamecraft.api.GameCraftServices;
import io.github.tis199.gamecraft.api.GameModule;
import io.github.tis199.gamecraft.api.GameModuleContext;
import io.github.tis199.gamecraft.mod.config.ModConfig;
import io.github.tis199.gamecraft.mod.config.YamlModuleConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Discovers and loads official and opt-in 3rd-party GameCraft game module JARs from
 * {@code config/gamecraft/modules/} and {@code config/gamecraft/modules/third-party/}.
 */
public final class ModModuleManager implements AutoCloseable {
    private static final int CORE_API_VERSION = 1;
    public static final Set<String> OFFICIAL_MODULE_IDS = Set.of(
            "chess", "checkers", "ludo", "chinese-checkers",
            "monopoly", "uno", "solitaire", "sudoku", "blackjack", "roulette");

    public enum ModuleOrigin { OFFICIAL, THIRD_PARTY }

    public enum LoadStatus {
        LOADED,
        DISABLED,
        BLOCKED_THIRD_PARTY_OFF,
        BLOCKED_NOT_ALLOWLISTED,
        BLOCKED_BY_LIST,
        API_MISMATCH,
        ERROR
    }

    public record DiscoveredModule(
            String id,
            String displayName,
            String version,
            String author,
            String description,
            Path jarPath,
            ModuleOrigin origin,
            LoadStatus status,
            String note
    ) { }

    private final Path configDir;
    private final Path modulesDir;
    private final Path gamesConfigDir;
    private final ModConfig config;
    private final GameCraftServices services;
    private final Logger logger;
    private final Map<String, LoadedModule> loaded = new ConcurrentHashMap<>();
    private final Map<String, DiscoveredModule> discovered = new ConcurrentHashMap<>();

    public ModModuleManager(Path configDir, ModConfig config, GameCraftServices services, Logger logger) {
        this.configDir = configDir;
        this.modulesDir = configDir.resolve("modules");
        this.gamesConfigDir = configDir.resolve("games");
        this.config = config;
        this.services = services;
        this.logger = logger;
    }

    public Path thirdPartyDir() {
        return modulesDir.resolve(config.thirdPartyDirectory());
    }

    public static boolean isOfficialId(String id) {
        return id != null && OFFICIAL_MODULE_IDS.contains(id.toLowerCase(Locale.ROOT));
    }

    public synchronized void loadAllModules() {
        discovered.clear();
        Path tpDir = thirdPartyDir();
        try {
            Files.createDirectories(modulesDir);
            Files.createDirectories(tpDir);
            Files.createDirectories(gamesConfigDir);
        } catch (IOException exception) {
            logger.warning("Could not create GameCraft module directories: " + exception.getMessage());
            return;
        }
        promotePendingModules(modulesDir);
        promotePendingModules(tpDir);

        Set<String> disabled = Set.copyOf(config.disabledGames().stream().map(s -> s.toLowerCase(Locale.ROOT)).toList());
        Set<String> enabled = Set.copyOf(config.enabledGames().stream().map(s -> s.toLowerCase(Locale.ROOT)).toList());
        Set<String> tpAllowed = Set.copyOf(config.thirdPartyAllowedIds().stream().map(s -> s.toLowerCase(Locale.ROOT)).toList());
        Set<String> tpBlocked = Set.copyOf(config.thirdPartyBlockedIds().stream().map(s -> s.toLowerCase(Locale.ROOT)).toList());
        boolean autoLoad = config.autoLoadAllModules();
        boolean tpEnabled = config.thirdPartyEnabled();
        boolean scanMainForThirdParty = config.thirdPartyScanMainModulesDir();

        for (Path jar : listJars(modulesDir)) {
            loadJar(jar, false, autoLoad, enabled, disabled, tpEnabled, scanMainForThirdParty, tpAllowed, tpBlocked);
        }
        for (Path jar : listJars(tpDir)) {
            loadJar(jar, true, autoLoad, enabled, disabled, tpEnabled, true, tpAllowed, tpBlocked);
        }

        long thirdPartyLoaded = loaded.values().stream().filter(m -> m.origin() == ModuleOrigin.THIRD_PARTY).count();
        long thirdPartySkipped = discovered.values().stream()
                .filter(d -> d.origin() == ModuleOrigin.THIRD_PARTY && d.status() != LoadStatus.LOADED).count();
        logger.info("Loaded " + loaded.size() + " GameCraft game module(s) ("
                + (loaded.size() - thirdPartyLoaded) + " official, " + thirdPartyLoaded + " 3rd-party"
                + (thirdPartySkipped > 0 ? ", " + thirdPartySkipped + " 3rd-party skipped/blocked" : "")
                + ") from " + modulesDir.toAbsolutePath());
    }

    /**
     * Safely reloads modules when no active matches are running.
     * Returns a human-readable summary of loaded/skipped modules.
     */
    public synchronized String reloadModules() {
        if (services != null && services.sessions() != null && !services.sessions().getActiveSessions().isEmpty()) {
            return "Cannot hot-reload game modules while matches are active ("
                    + services.sessions().getActiveSessions().size() + " running). Finish active matches first.";
        }
        close();
        loadAllModules();
        long tp = loaded.values().stream().filter(m -> m.origin() == ModuleOrigin.THIRD_PARTY).count();
        return "Reloaded " + loaded.size() + " GameCraft module(s) (" + (loaded.size() - tp)
                + " official, " + tp + " 3rd-party).";
    }

    private List<Path> listJars(Path dir) {
        List<Path> jars = new ArrayList<>();
        if (!Files.isDirectory(dir)) return jars;
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(p -> {
                        if (!Files.isRegularFile(p)) return false;
                        String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
                        return name.endsWith(".jar") && !name.endsWith(".pending.jar");
                    })
                    .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .forEach(jars::add);
        } catch (IOException exception) {
            logger.warning("Failed to scan GameCraft module folder " + dir + ": " + exception.getMessage());
        }
        return jars;
    }

    private void promotePendingModules(Path dir) {
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> stream = Files.list(dir)) {
            List<Path> pending = stream.filter(p -> Files.isRegularFile(p)
                            && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pending.jar"))
                    .toList();
            for (Path staged : pending) {
                String name = staged.getFileName().toString();
                String targetName = name.substring(0, name.length() - ".pending.jar".length()) + ".jar";
                Path target = dir.resolve(targetName);
                try {
                    Files.move(staged, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    logger.info("Promoted staged GameCraft module update: " + targetName);
                } catch (IOException ex) {
                    logger.warning("Could not promote pending module " + name + ": " + ex.getMessage());
                }
            }
        } catch (IOException ex) {
            logger.warning("Failed checking pending GameCraft modules in " + dir + ": " + ex.getMessage());
        }
    }

    private void loadJar(Path jar, boolean fromThirdPartyDir, boolean autoLoad, Set<String> enabled,
                         Set<String> disabled, boolean tpEnabled, boolean scanMainForThirdParty,
                         Set<String> tpAllowed, Set<String> tpBlocked) {
        URLClassLoader loader = null;
        boolean kept = false;
        try {
            loader = new URLClassLoader(new URL[]{jar.toUri().toURL()}, GameModule.class.getClassLoader());
            ServiceLoader<GameModule> serviceLoader = ServiceLoader.load(GameModule.class, loader);
            for (GameModule module : serviceLoader) {
                var desc = module.descriptor();
                String id = desc.id().toLowerCase(Locale.ROOT);
                String author = safeAuthor(module);
                ModuleOrigin origin = (!fromThirdPartyDir && isOfficialId(id)) ? ModuleOrigin.OFFICIAL : ModuleOrigin.THIRD_PARTY;

                if (origin == ModuleOrigin.THIRD_PARTY && !fromThirdPartyDir && !scanMainForThirdParty) {
                    recordDiscovered(desc.id(), desc.displayName(), desc.version(), author, desc.description(),
                            jar, origin, LoadStatus.BLOCKED_THIRD_PARTY_OFF,
                            "Move JAR into modules/" + config.thirdPartyDirectory() + "/ or enable scan-main-modules-dir");
                    continue;
                }
                if (origin == ModuleOrigin.THIRD_PARTY && !tpEnabled) {
                    recordDiscovered(desc.id(), desc.displayName(), desc.version(), author, desc.description(),
                            jar, origin, LoadStatus.BLOCKED_THIRD_PARTY_OFF,
                            "3rd-party modules disabled (run /gc thirdparty enable or set modules.third-party.enabled: true)");
                    logger.info("Skipped 3rd-party GameCraft module '" + id + "' (" + jar.getFileName()
                            + ") because modules.third-party.enabled is false.");
                    continue;
                }
                if (origin == ModuleOrigin.THIRD_PARTY && tpBlocked.contains(id)) {
                    recordDiscovered(desc.id(), desc.displayName(), desc.version(), author, desc.description(),
                            jar, origin, LoadStatus.BLOCKED_BY_LIST, "Blocked by modules.third-party.blocked-ids");
                    logger.info("Blocked 3rd-party GameCraft module '" + id + "' (" + jar.getFileName() + ").");
                    continue;
                }
                if (origin == ModuleOrigin.THIRD_PARTY && !tpAllowed.isEmpty() && !tpAllowed.contains(id)) {
                    recordDiscovered(desc.id(), desc.displayName(), desc.version(), author, desc.description(),
                            jar, origin, LoadStatus.BLOCKED_NOT_ALLOWLISTED,
                            "Not listed in modules.third-party.allowed-ids (run /gc thirdparty allow " + id + ")");
                    logger.info("Skipped 3rd-party GameCraft module '" + id + "' (not in allowed-ids).");
                    continue;
                }
                if (disabled.contains(id) || (!autoLoad && !enabled.contains(id))) {
                    recordDiscovered(desc.id(), desc.displayName(), desc.version(), author, desc.description(),
                            jar, origin, LoadStatus.DISABLED, "Disabled in config.yml");
                    logger.info("Skipping disabled GameCraft module '" + id + "' (" + jar.getFileName() + ").");
                    continue;
                }
                if (desc.apiVersion() > CORE_API_VERSION) {
                    recordDiscovered(desc.id(), desc.displayName(), desc.version(), author, desc.description(),
                            jar, origin, LoadStatus.API_MISMATCH,
                            "Requires API v" + desc.apiVersion() + " (core supports v" + CORE_API_VERSION + ")");
                    logger.warning("Skipping module '" + id + "' (requires API v" + desc.apiVersion() + ", core is v" + CORE_API_VERSION + ").");
                    continue;
                }
                if (loaded.containsKey(id)) {
                    logger.warning("Duplicate GameCraft module ID '" + id + "' in " + jar.getFileName() + "; skipping.");
                    continue;
                }

                Path moduleDataDir = gamesConfigDir.resolve(id);
                Files.createDirectories(moduleDataDir);
                Path yamlFile = gamesConfigDir.resolve(id + ".yml");
                extractDefaults(loader, yamlFile);
                YamlModuleConfiguration moduleCfg = YamlModuleConfiguration.load(yamlFile);

                module.onLoad(new GameModuleContext(moduleDataDir, moduleCfg, services));
                module.onEnable();
                loaded.put(id, new LoadedModule(module, loader, origin, jar));
                recordDiscovered(desc.id(), desc.displayName(), desc.version(), author, desc.description(),
                        jar, origin, LoadStatus.LOADED, origin == ModuleOrigin.THIRD_PARTY ? "3rd-party module active" : "Official module active");
                kept = true;
                logger.info("Enabled " + (origin == ModuleOrigin.THIRD_PARTY ? "[3rd-party] " : "")
                        + "GameCraft module: " + desc.displayName() + " (" + id + " v" + desc.version() + " by " + author + ")");
            }
        } catch (Throwable error) {
            String key = "jar:" + jar.getFileName();
            discovered.put(key, new DiscoveredModule(key, jar.getFileName().toString(), "?", "Unknown",
                    "Failed to load JAR", jar, fromThirdPartyDir ? ModuleOrigin.THIRD_PARTY : ModuleOrigin.OFFICIAL,
                    LoadStatus.ERROR, error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
            logger.warning("Could not load GameCraft module " + jar.getFileName() + ": " + error.getMessage());
        } finally {
            if (!kept && loader != null) {
                try { loader.close(); } catch (IOException ignored) { }
            }
        }
    }

    private void recordDiscovered(String id, String displayName, String version, String author, String description,
                                  Path jar, ModuleOrigin origin, LoadStatus status, String note) {
        discovered.put(id.toLowerCase(Locale.ROOT), new DiscoveredModule(
                id.toLowerCase(Locale.ROOT), displayName, version, author, description, jar, origin, status, note));
    }

    private static String safeAuthor(GameModule module) {
        try {
            String a = module.author();
            return (a == null || a.isBlank()) ? "Community" : a.trim();
        } catch (Throwable ignored) {
            return "Community";
        }
    }

    private void extractDefaults(URLClassLoader loader, Path target) throws IOException {
        if (Files.isRegularFile(target)) return;
        try (InputStream in = loader.getResourceAsStream("gamecraft-defaults.yml")) {
            if (in != null) {
                Files.copy(in, target);
            }
        }
    }

    public Optional<GameModule> getModule(String id) {
        if (id == null) return Optional.empty();
        LoadedModule entry = loaded.get(id.toLowerCase(Locale.ROOT));
        return entry == null ? Optional.empty() : Optional.of(entry.module());
    }

    public Optional<DiscoveredModule> getDiscovered(String id) {
        if (id == null) return Optional.empty();
        return Optional.ofNullable(discovered.get(id.toLowerCase(Locale.ROOT)));
    }

    public List<GameModule> loadedModules() {
        return loaded.values().stream()
                .map(LoadedModule::module)
                .sorted(Comparator.comparing(m -> m.descriptor().displayName()))
                .toList();
    }

    public List<DiscoveredModule> discoveredModules() {
        return discovered.values().stream()
                .sorted(Comparator.comparing(DiscoveredModule::origin)
                        .thenComparing(DiscoveredModule::displayName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public ModuleOrigin originOf(String id) {
        if (id == null) return ModuleOrigin.THIRD_PARTY;
        LoadedModule m = loaded.get(id.toLowerCase(Locale.ROOT));
        if (m != null) return m.origin();
        return isOfficialId(id) ? ModuleOrigin.OFFICIAL : ModuleOrigin.THIRD_PARTY;
    }

    public Path modulesDir() {
        return modulesDir;
    }

    @Override
    public synchronized void close() {
        for (LoadedModule entry : loaded.values()) {
            try { entry.module().onDisable(); } catch (Throwable ignored) { }
            try { entry.classLoader().close(); } catch (IOException ignored) { }
        }
        loaded.clear();
    }

    private record LoadedModule(GameModule module, URLClassLoader classLoader, ModuleOrigin origin, Path jarPath) { }
}
