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
 * Discovers and loads standalone GameCraft game module JARs from {@code config/gamecraft/modules/}
 * (the exact same {@code chess.jar}, {@code checkers.jar}, {@code ludo.jar}, etc. used on Paper!).
 */
public final class ModModuleManager implements AutoCloseable {
    private static final int CORE_API_VERSION = 1;

    private final Path configDir;
    private final Path modulesDir;
    private final Path gamesConfigDir;
    private final ModConfig config;
    private final GameCraftServices services;
    private final Logger logger;
    private final Map<String, LoadedModule> loaded = new ConcurrentHashMap<>();

    public ModModuleManager(Path configDir, ModConfig config, GameCraftServices services, Logger logger) {
        this.configDir = configDir;
        this.modulesDir = configDir.resolve("modules");
        this.gamesConfigDir = configDir.resolve("games");
        this.config = config;
        this.services = services;
        this.logger = logger;
    }

    public void loadAllModules() {
        try {
            Files.createDirectories(modulesDir);
            Files.createDirectories(gamesConfigDir);
        } catch (IOException exception) {
            logger.warning("Could not create GameCraft module directories: " + exception.getMessage());
            return;
        }
        promotePendingModules();
        Set<String> disabled = Set.copyOf(config.disabledGames().stream().map(s -> s.toLowerCase(Locale.ROOT)).toList());
        Set<String> enabled = Set.copyOf(config.enabledGames().stream().map(s -> s.toLowerCase(Locale.ROOT)).toList());
        boolean autoLoad = config.autoLoadAllModules();

        List<Path> jars = new ArrayList<>();
        try (Stream<Path> stream = Files.list(modulesDir)) {
            stream.filter(p -> {
                        if (!Files.isRegularFile(p)) return false;
                        String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
                        return name.endsWith(".jar") && !name.endsWith(".pending.jar");
                    })
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .forEach(jars::add);
        } catch (IOException exception) {
            logger.warning("Failed to scan GameCraft modules folder: " + exception.getMessage());
            return;
        }

        for (Path jar : jars) {
            loadJar(jar, autoLoad, enabled, disabled);
        }
        logger.info("Loaded " + loaded.size() + " GameCraft game module(s) from " + modulesDir.toAbsolutePath());
    }

    private void promotePendingModules() {
        try (Stream<Path> stream = Files.list(modulesDir)) {
            List<Path> pending = stream.filter(p -> Files.isRegularFile(p)
                            && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pending.jar"))
                    .toList();
            for (Path staged : pending) {
                String name = staged.getFileName().toString();
                String targetName = name.substring(0, name.length() - ".pending.jar".length()) + ".jar";
                Path target = modulesDir.resolve(targetName);
                try {
                    Files.move(staged, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    logger.info("Promoted staged GameCraft module update: " + targetName);
                } catch (IOException ex) {
                    logger.warning("Could not promote pending module " + name + ": " + ex.getMessage());
                }
            }
        } catch (IOException ex) {
            logger.warning("Failed checking pending GameCraft modules: " + ex.getMessage());
        }
    }

    private void loadJar(Path jar, boolean autoLoad, Set<String> enabled, Set<String> disabled) {
        URLClassLoader loader = null;
        boolean kept = false;
        try {
            loader = new URLClassLoader(new URL[]{jar.toUri().toURL()}, GameModule.class.getClassLoader());
            ServiceLoader<GameModule> discovered = ServiceLoader.load(GameModule.class, loader);
            for (GameModule module : discovered) {
                var desc = module.descriptor();
                String id = desc.id().toLowerCase(Locale.ROOT);
                if (disabled.contains(id) || (!autoLoad && !enabled.contains(id))) {
                    logger.info("Skipping disabled GameCraft module '" + id + "' (" + jar.getFileName() + ").");
                    continue;
                }
                if (desc.apiVersion() > CORE_API_VERSION) {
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
                loaded.put(id, new LoadedModule(module, loader));
                kept = true;
                logger.info("Enabled GameCraft module: " + desc.displayName() + " (" + id + " v" + desc.version() + ")");
            }
        } catch (Throwable error) {
            logger.warning("Could not load GameCraft module " + jar.getFileName() + ": " + error.getMessage());
        } finally {
            if (!kept && loader != null) {
                try { loader.close(); } catch (IOException ignored) { }
            }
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

    public List<GameModule> loadedModules() {
        return loaded.values().stream()
                .map(LoadedModule::module)
                .sorted(Comparator.comparing(m -> m.descriptor().displayName()))
                .toList();
    }

    public Path modulesDir() {
        return modulesDir;
    }

    @Override
    public void close() {
        for (LoadedModule entry : loaded.values()) {
            try { entry.module().onDisable(); } catch (Throwable ignored) { }
            try { entry.classLoader().close(); } catch (IOException ignored) { }
        }
        loaded.clear();
    }

    private record LoadedModule(GameModule module, URLClassLoader classLoader) { }
}
