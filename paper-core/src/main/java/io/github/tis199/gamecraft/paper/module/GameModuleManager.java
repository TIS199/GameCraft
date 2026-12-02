package io.github.tis199.gamecraft.paper.module;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.tis199.gamecraft.api.GameModule;
import io.github.tis199.gamecraft.api.GameModuleContext;
import io.github.tis199.gamecraft.api.GameModuleDescriptor;
import io.github.tis199.gamecraft.api.ModuleConfiguration;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import io.github.tis199.gamecraft.paper.platform.PaperGameCraftServices;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Discovers, validates, and loads official and opt-in 3rd-party GameCraft game module JARs
 * from {@code plugins/GameCraft/modules/} and {@code plugins/GameCraft/modules/third-party/}.
 */
public final class GameModuleManager implements AutoCloseable {
    public static final int API_VERSION = 1;
    private static final long MAX_DOWNLOAD_BYTES = 50L * 1024L * 1024L;
    private static final Pattern VALID_ID = Pattern.compile("[a-z][a-z0-9-]{1,31}");
    private static final Pattern SHA_256 = Pattern.compile("[a-fA-F0-9]{64}");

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

    private final GameCraftPlugin plugin;
    private final PaperGameCraftServices services;
    private final Executor executor;
    private final HttpClient httpClient;
    private final Path moduleDirectory;
    private final Map<String, LoadedModule> loaded = new ConcurrentHashMap<>();
    private final Map<String, DiscoveredModule> discovered = new ConcurrentHashMap<>();

    public GameModuleManager(GameCraftPlugin plugin, PaperGameCraftServices services, Executor executor) {
        this.plugin = plugin;
        this.services = services;
        this.executor = executor;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.moduleDirectory = plugin.getDataFolder().toPath().resolve("modules");
    }

    public static boolean isOfficialId(String id) {
        return id != null && OFFICIAL_MODULE_IDS.contains(id.toLowerCase(Locale.ROOT));
    }

    public Path modulesDir() {
        return moduleDirectory;
    }

    public Path thirdPartyDir() {
        String rel = plugin.getConfig().getString("modules.third-party.directory", "third-party").trim();
        if (rel.isEmpty() || rel.contains("..") || rel.contains("/") || rel.contains("\\")) {
            rel = "third-party";
        }
        return moduleDirectory.resolve(rel);
    }

    public boolean isThirdPartyEnabled() {
        return plugin.getConfig().getBoolean("modules.third-party.enabled", false);
    }

    public boolean isScanMainModulesDirEnabled() {
        return plugin.getConfig().getBoolean("modules.third-party.scan-main-modules-dir", true);
    }

    public List<String> thirdPartyAllowedIds() {
        return normalizeIdList(plugin.getConfig().getStringList("modules.third-party.allowed-ids"));
    }

    public List<String> thirdPartyBlockedIds() {
        return normalizeIdList(plugin.getConfig().getStringList("modules.third-party.blocked-ids"));
    }

    public synchronized void loadCachedModules() {
        discovered.clear();
        Path tpDir = thirdPartyDir();
        try {
            Files.createDirectories(moduleDirectory);
            Files.createDirectories(tpDir);
            cleanupStaleDownloads(moduleDirectory);
            cleanupStaleDownloads(tpDir);
            promotePendingModules(moduleDirectory);
            promotePendingModules(tpDir);
        } catch (IOException exception) {
            plugin.getLogger().severe("Cannot access GameCraft module cache: " + exception.getMessage());
            return;
        }

        List<String> enabledList = enabledIds();
        Set<String> enabledSet = Set.copyOf(enabledList);
        boolean filterOfficialByList = !enabledSet.isEmpty();
        boolean tpEnabled = isThirdPartyEnabled();
        boolean scanMainForThirdParty = isScanMainModulesDirEnabled();
        Set<String> tpAllowed = Set.copyOf(thirdPartyAllowedIds());
        Set<String> tpBlocked = Set.copyOf(thirdPartyBlockedIds());

        for (Path jar : listJars(moduleDirectory)) {
            loadJar(jar, false, filterOfficialByList, enabledSet, tpEnabled, scanMainForThirdParty, tpAllowed, tpBlocked);
        }
        for (Path jar : listJars(tpDir)) {
            loadJar(jar, true, filterOfficialByList, enabledSet, tpEnabled, true, tpAllowed, tpBlocked);
        }

        for (String id : enabledList) {
            if (!VALID_ID.matcher(id).matches()) {
                plugin.getLogger().warning("Ignoring invalid module id in config.yml: " + id);
            } else if (!loaded.containsKey(id) && !discovered.containsKey(id)) {
                plugin.getLogger().info("Game module '" + id + "' is listed in modules.enabled-games but its JAR is not installed yet.");
            }
        }

        long tpLoaded = loaded.values().stream().filter(m -> m.origin() == ModuleOrigin.THIRD_PARTY).count();
        long tpSkipped = discovered.values().stream()
                .filter(d -> d.origin() == ModuleOrigin.THIRD_PARTY && d.status() != LoadStatus.LOADED).count();
        plugin.getLogger().info("Loaded " + loaded.size() + " GameCraft game module(s) ("
                + (loaded.size() - tpLoaded) + " official, " + tpLoaded + " 3rd-party"
                + (tpSkipped > 0 ? ", " + tpSkipped + " 3rd-party skipped/blocked" : "") + ").");
    }

    /** Safely reloads modules when no active matches are running. */
    public synchronized String reloadModules() {
        if (services != null && services.sessions() != null && !services.sessions().getActiveSessions().isEmpty()) {
            return "Cannot hot-reload game modules while matches are active ("
                    + services.sessions().getActiveSessions().size() + " running). Finish active matches first.";
        }
        unloadLoadedModules();
        loadCachedModules();
        long tpLoaded = loaded.values().stream().filter(m -> m.origin() == ModuleOrigin.THIRD_PARTY).count();
        return "Reloaded " + loaded.size() + " GameCraft module(s) (" + (loaded.size() - tpLoaded)
                + " official, " + tpLoaded + " 3rd-party).";
    }

    public void checkRegistryAsync() {
        if (!plugin.getConfig().getBoolean("modules.check-for-updates", true)) {
            return;
        }
        List<String> officialTargets = enabledIds().stream().filter(GameModuleManager::isOfficialId).toList();
        if (officialTargets.isEmpty()) {
            officialTargets = loaded.values().stream()
                    .filter(m -> m.origin() == ModuleOrigin.OFFICIAL)
                    .map(m -> m.module().descriptor().id())
                    .toList();
        }
        if (officialTargets.isEmpty()) {
            return;
        }
        String registry = plugin.getConfig().getString("modules.manifest-url", "").trim();
        if (registry.isEmpty()) {
            return;
        }
        boolean autoDownload = plugin.getConfig().getBoolean("updates.auto-download-modules", false);
        final List<String> targets = List.copyOf(officialTargets);
        executor.execute(() -> {
            try {
                JsonObject manifest = fetchManifest(registry);
                int schemaVersion = manifest.get("schemaVersion").getAsInt();
                int apiVersion = manifest.get("apiVersion").getAsInt();
                if (schemaVersion != 1 || apiVersion > API_VERSION) {
                    throw new IOException("Unsupported module registry/API version " + schemaVersion + "/" + apiVersion);
                }
                JsonArray entries = manifest.getAsJsonArray("modules");
                for (String id : targets) {
                    ManifestEntry entry = findEntry(entries, id);
                    if (entry == null) continue;
                    Path current = moduleDirectory.resolve(entry.id + ".jar");
                    boolean upToDate = Files.isRegularFile(current) && sha256(current).equals(entry.sha256);
                    if (upToDate) continue;
                    if (!autoDownload) {
                        plugin.getLogger().info("Update available for official module '" + entry.id
                                + "' (" + entry.version + "). Run /gc update module " + entry.id + " to install.");
                    } else {
                        verifyAndStage(entry);
                    }
                }
            } catch (Exception exception) {
                plugin.getLogger().fine("Could not check GameCraft legacy JSON registry: " + exception.getMessage());
            }
        });
    }

    public List<GameModule> loadedModules() {
        return loaded.values().stream()
                .map(LoadedModule::module)
                .sorted(Comparator.comparing(m -> m.descriptor().displayName(), String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public List<DiscoveredModule> discoveredModules() {
        return discovered.values().stream()
                .sorted(Comparator.comparing(DiscoveredModule::origin)
                        .thenComparing(DiscoveredModule::displayName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public Optional<DiscoveredModule> getDiscovered(String id) {
        if (id == null) return Optional.empty();
        return Optional.ofNullable(discovered.get(id.toLowerCase(Locale.ROOT)));
    }

    public ModuleOrigin originOf(String id) {
        if (id == null) return ModuleOrigin.THIRD_PARTY;
        LoadedModule m = loaded.get(id.toLowerCase(Locale.ROOT));
        if (m != null) return m.origin();
        return isOfficialId(id) ? ModuleOrigin.OFFICIAL : ModuleOrigin.THIRD_PARTY;
    }

    public List<String> enabledIds() {
        return normalizeIdList(plugin.getConfig().getStringList("modules.enabled-games"));
    }

    public Optional<GameModule> getModule(String id) {
        if (id == null) return Optional.empty();
        LoadedModule entry = loaded.get(id.toLowerCase(Locale.ROOT));
        return entry == null ? Optional.empty() : Optional.of(entry.module());
    }

    private static List<String> normalizeIdList(List<String> raw) {
        if (raw == null || raw.isEmpty()) return List.of();
        return raw.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(id -> id.trim().toLowerCase(Locale.ROOT))
                .distinct()
                .toList();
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
            plugin.getLogger().warning("Failed to list module folder " + dir + ": " + exception.getMessage());
        }
        return jars;
    }

    private void loadJar(Path jar, boolean fromThirdPartyDir, boolean filterOfficialByList, Set<String> enabledOfficial,
                         boolean tpEnabled, boolean scanMainForThirdParty,
                         Set<String> tpAllowed, Set<String> tpBlocked) {
        URLClassLoader classLoader = null;
        boolean kept = false;
        try {
            classLoader = new URLClassLoader(new URL[]{jar.toUri().toURL()}, GameModule.class.getClassLoader());
            ServiceLoader<GameModule> serviceLoader = ServiceLoader.load(GameModule.class, classLoader);
            List<GameModule> providers = new ArrayList<>();
            serviceLoader.forEach(providers::add);
            if (providers.isEmpty()) {
                throw new IllegalStateException("JAR contains no GameModule ServiceLoader provider");
            }
            for (GameModule module : providers) {
                GameModuleDescriptor descriptor = module.descriptor();
                String id = descriptor.id().toLowerCase(Locale.ROOT);
                if (!VALID_ID.matcher(id).matches()) {
                    throw new IllegalStateException("Invalid module id '" + descriptor.id() + "'");
                }
                String author = safeAuthor(module);
                ModuleOrigin origin = (!fromThirdPartyDir && isOfficialId(id)) ? ModuleOrigin.OFFICIAL : ModuleOrigin.THIRD_PARTY;

                if (origin == ModuleOrigin.THIRD_PARTY && !fromThirdPartyDir && !scanMainForThirdParty) {
                    recordDiscovered(id, descriptor.displayName(), descriptor.version(), author, descriptor.description(),
                            jar, origin, LoadStatus.BLOCKED_THIRD_PARTY_OFF,
                            "Move JAR to modules/third-party/ or enable scan-main-modules-dir");
                    continue;
                }
                if (origin == ModuleOrigin.THIRD_PARTY && !tpEnabled) {
                    recordDiscovered(id, descriptor.displayName(), descriptor.version(), author, descriptor.description(),
                            jar, origin, LoadStatus.BLOCKED_THIRD_PARTY_OFF,
                            "3rd-party modules disabled (run /gc thirdparty enable or set modules.third-party.enabled: true)");
                    plugin.getLogger().info("Skipped 3rd-party module '" + id + "' (" + jar.getFileName()
                            + ") because modules.third-party.enabled is false.");
                    continue;
                }
                if (origin == ModuleOrigin.THIRD_PARTY && tpBlocked.contains(id)) {
                    recordDiscovered(id, descriptor.displayName(), descriptor.version(), author, descriptor.description(),
                            jar, origin, LoadStatus.BLOCKED_BY_LIST, "Blocked by modules.third-party.blocked-ids");
                    continue;
                }
                if (origin == ModuleOrigin.THIRD_PARTY && !tpAllowed.isEmpty() && !tpAllowed.contains(id)) {
                    recordDiscovered(id, descriptor.displayName(), descriptor.version(), author, descriptor.description(),
                            jar, origin, LoadStatus.BLOCKED_NOT_ALLOWLISTED,
                            "Not listed in modules.third-party.allowed-ids (run /gc thirdparty allow " + id + ")");
                    continue;
                }
                if (origin == ModuleOrigin.OFFICIAL && filterOfficialByList && !enabledOfficial.contains(id)) {
                    recordDiscovered(id, descriptor.displayName(), descriptor.version(), author, descriptor.description(),
                            jar, origin, LoadStatus.DISABLED, "Not listed in modules.enabled-games");
                    continue;
                }
                if (descriptor.apiVersion() > API_VERSION) {
                    recordDiscovered(id, descriptor.displayName(), descriptor.version(), author, descriptor.description(),
                            jar, origin, LoadStatus.API_MISMATCH,
                            "Requires GameCraft API v" + descriptor.apiVersion() + " (core supports v" + API_VERSION + ")");
                    plugin.getLogger().warning("Module '" + id + "' requires GameCraft API " + descriptor.apiVersion());
                    continue;
                }
                if (loaded.containsKey(id)) {
                    plugin.getLogger().warning("Duplicate GameCraft module id '" + id + "' in " + jar.getFileName() + "; skipping.");
                    continue;
                }

                boolean initialized = false;
                try {
                    Path data = plugin.getDataFolder().toPath().resolve("games").resolve(id);
                    Files.createDirectories(data);
                    Path configFile = plugin.getDataFolder().toPath().resolve("games").resolve(id + ".yml");
                    ensureModuleConfig(module, configFile);
                    YamlConfiguration yaml = YamlConfiguration.loadConfiguration(configFile.toFile());
                    module.onLoad(new GameModuleContext(data, new YamlModuleConfiguration(yaml), services));
                    initialized = true;
                    module.onEnable();
                    loaded.put(id, new LoadedModule(module, classLoader, origin, jar));
                    recordDiscovered(id, descriptor.displayName(), descriptor.version(), author, descriptor.description(),
                            jar, origin, LoadStatus.LOADED,
                            origin == ModuleOrigin.THIRD_PARTY ? "3rd-party module active" : "Official module active");
                    kept = true;
                    plugin.getLogger().info("Loaded " + (origin == ModuleOrigin.THIRD_PARTY ? "[3rd-party] " : "")
                            + "game module " + descriptor.displayName() + " " + descriptor.version()
                            + " (by " + author + ")");
                } catch (RuntimeException | Error | IOException moduleEx) {
                    if (initialized) {
                        try { module.onDisable(); } catch (Throwable suppressed) { moduleEx.addSuppressed(suppressed); }
                    }
                    recordDiscovered(id, descriptor.displayName(), descriptor.version(), author, descriptor.description(),
                            jar, origin, LoadStatus.ERROR,
                            moduleEx.getMessage() == null ? moduleEx.getClass().getSimpleName() : moduleEx.getMessage());
                    plugin.getLogger().warning("Failed to enable game module '" + id + "': " + moduleEx.getMessage());
                } catch (Exception moduleEx) {
                    if (initialized) {
                        try { module.onDisable(); } catch (Throwable suppressed) { moduleEx.addSuppressed(suppressed); }
                    }
                    recordDiscovered(id, descriptor.displayName(), descriptor.version(), author, descriptor.description(),
                            jar, origin, LoadStatus.ERROR,
                            moduleEx.getMessage() == null ? moduleEx.getClass().getSimpleName() : moduleEx.getMessage());
                    plugin.getLogger().warning("Failed to enable game module '" + id + "': " + moduleEx.getMessage());
                }
            }
        } catch (ServiceConfigurationError | LinkageError | Exception exception) {
            String key = "jar:" + jar.getFileName();
            discovered.put(key, new DiscoveredModule(key, jar.getFileName().toString(), "?", "Unknown",
                    "Failed to load JAR", jar, fromThirdPartyDir ? ModuleOrigin.THIRD_PARTY : ModuleOrigin.OFFICIAL,
                    LoadStatus.ERROR, exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage()));
            plugin.getLogger().warning("Failed to load game module JAR '" + jar.getFileName() + "': " + exception.getMessage());
        } finally {
            if (!kept && classLoader != null) {
                try { classLoader.close(); } catch (IOException ignored) { }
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

    private JsonObject fetchManifest(String registry) throws IOException, InterruptedException {
        HttpResponse<String> response = sendTrusted(trustedUri(registry), Duration.ofSeconds(20), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("registry returned HTTP " + response.statusCode());
        }
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    private ManifestEntry findEntry(JsonArray entries, String id) throws IOException {
        if (entries == null) return null;
        for (int i = 0; i < entries.size(); i++) {
            JsonObject value = entries.get(i).getAsJsonObject();
            if (!id.equals(value.get("id").getAsString())) {
                continue;
            }
            String version = value.get("version").getAsString();
            String url = value.get("url").getAsString();
            String sha256 = value.get("sha256").getAsString();
            if (version.isBlank() || !SHA_256.matcher(sha256).matches()) {
                throw new IOException("invalid version or SHA-256 for module " + id);
            }
            return new ManifestEntry(id, version, trustedUri(url), sha256.toLowerCase(Locale.ROOT));
        }
        return null;
    }

    private void verifyAndStage(ManifestEntry entry) throws IOException, InterruptedException, NoSuchAlgorithmException {
        Path current = moduleDirectory.resolve(entry.id + ".jar");
        Path pending = moduleDirectory.resolve(entry.id + ".pending.jar");
        if (Files.isRegularFile(current) && sha256(current).equals(entry.sha256)) {
            return;
        }

        Path temporary = moduleDirectory.resolve(entry.id + ".download.part");
        boolean moved = false;
        try {
            HttpResponse<InputStream> response = sendTrusted(entry.url, Duration.ofMinutes(3), HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                try (InputStream ignored = response.body()) { }
                throw new IOException("download for " + entry.id + " returned HTTP " + response.statusCode());
            }
            try (InputStream in = response.body(); var out = Files.newOutputStream(temporary)) {
                byte[] buf = new byte[8192];
                long total = 0;
                int read;
                while ((read = in.read(buf)) != -1) {
                    total += read;
                    if (total > MAX_DOWNLOAD_BYTES) {
                        throw new IOException("Module download exceeded 50MB safety limit");
                    }
                    out.write(buf, 0, read);
                }
            }
            if (!sha256(temporary).equals(entry.sha256)) {
                throw new IOException("SHA-256 mismatch for downloaded module " + entry.id);
            }

            Path destination = Files.isRegularFile(current) ? pending : current;
            moveAtomically(temporary, destination);
            moved = true;
            plugin.getLogger().info("Downloaded verified module '" + entry.id + "' version " + entry.version
                    + (destination.equals(pending) ? "; restart or run /gc modules reload to activate." : "; restart or run /gc modules reload to load."));
        } finally {
            if (!moved) {
                try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
            }
        }
    }

    private <T> HttpResponse<T> sendTrusted(URI initialUri, Duration timeout, HttpResponse.BodyHandler<T> handler)
            throws IOException, InterruptedException {
        URI current = initialUri;
        for (int hops = 0; hops < 5; hops++) {
            HttpRequest request = HttpRequest.newBuilder(current).timeout(timeout).GET().build();
            HttpResponse<T> response = httpClient.send(request, handler);
            int code = response.statusCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = response.headers().firstValue("Location").orElse("");
                if (response.body() instanceof InputStream in) {
                    try { in.close(); } catch (IOException ignored) { }
                }
                if (loc.isBlank()) return response;
                current = trustedUri(current.resolve(loc).toString());
                continue;
            }
            return response;
        }
        throw new IOException("Too many redirects fetching " + initialUri);
    }

    private void ensureModuleConfig(GameModule module, Path destination) throws IOException {
        if (Files.exists(destination)) {
            return;
        }
        Files.createDirectories(destination.getParent());
        try (InputStream defaults = module.getClass().getClassLoader().getResourceAsStream("gamecraft-defaults.yml")) {
            if (defaults == null) {
                Files.writeString(destination, "# Settings for GameCraft game module '" + module.descriptor().id() + "'.\n");
            } else {
                Files.copy(defaults, destination);
            }
        }
    }

    private void cleanupStaleDownloads(Path dir) {
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> paths = Files.list(dir)) {
            for (Path part : paths.filter(p -> p.getFileName().toString().endsWith(".download.part")).toList()) {
                try { Files.deleteIfExists(part); } catch (IOException ignored) { }
            }
        } catch (IOException ignored) { }
    }

    private void promotePendingModules(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> paths = Files.list(dir)) {
            for (Path pending : paths.filter(path -> path.getFileName().toString().endsWith(".pending.jar")).toList()) {
                String name = pending.getFileName().toString();
                Path current = dir.resolve(name.substring(0, name.length() - ".pending.jar".length()) + ".jar");
                moveAtomically(pending, current);
            }
        }
    }

    private static URI trustedUri(String value) throws IOException {
        try {
            URI uri = URI.create(value);
            String host = uri.getHost();
            boolean githubHost = host != null && (host.equalsIgnoreCase("github.com")
                    || host.equalsIgnoreCase("raw.githubusercontent.com")
                    || host.endsWith(".githubusercontent.com"));
            if (!"https".equalsIgnoreCase(uri.getScheme()) || !githubHost || uri.getUserInfo() != null) {
                throw new IOException("only HTTPS GitHub release/registry URLs are accepted");
            }
            return uri;
        } catch (IllegalArgumentException exception) {
            throw new IOException("invalid module URL", exception);
        }
    }

    private static String sha256(Path file) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = Files.newInputStream(file)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void moveAtomically(Path source, Path destination) throws IOException {
        try {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void unloadLoadedModules() {
        List<LoadedModule> list = new ArrayList<>(loaded.values());
        for (int i = list.size() - 1; i >= 0; i--) {
            LoadedModule module = list.get(i);
            try {
                module.module().onDisable();
            } catch (RuntimeException exception) {
                plugin.getLogger().warning("Error disabling module " + module.module().descriptor().id()
                        + ": " + exception.getMessage());
            }
            try {
                module.classLoader().close();
            } catch (IOException ignored) { }
        }
        loaded.clear();
    }

    @Override
    public synchronized void close() {
        unloadLoadedModules();
        discovered.clear();
        try {
            httpClient.close();
        } catch (RuntimeException ignored) { }
    }

    private record ManifestEntry(String id, String version, URI url, String sha256) { }

    private record LoadedModule(GameModule module, URLClassLoader classLoader, ModuleOrigin origin, Path jarPath) { }

    private record YamlModuleConfiguration(YamlConfiguration yaml) implements ModuleConfiguration {
        @Override
        public Optional<String> getString(String path) {
            return yaml.isString(path) ? Optional.ofNullable(yaml.getString(path)) : Optional.empty();
        }

        @Override
        public boolean getBoolean(String path, boolean defaultValue) {
            return yaml.getBoolean(path, defaultValue);
        }

        @Override
        public int getInt(String path, int defaultValue) {
            return yaml.getInt(path, defaultValue);
        }

        @Override
        public List<String> getStringList(String path) {
            return List.copyOf(yaml.getStringList(path));
        }
    }
}
