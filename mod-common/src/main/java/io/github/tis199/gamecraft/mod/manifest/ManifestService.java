package io.github.tis199.gamecraft.mod.manifest;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.net.URI;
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
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared {@code manifest.xml} client for Paper, Fabric, and NeoForge servers.
 * Handles announcements, update reminders, core/module version downloads (latest or selected version),
 * client mod links, and default Java/Bedrock resource pack resolution.
 */
public final class ManifestService {
    public static final String DEFAULT_MANIFEST_URL = "https://github.com/TIS199/GameCraft/manifest.xml";
    private static final Pattern GITHUB_ROOT_XML = Pattern.compile("^https://github\\.com/([^/]+)/([^/]+)/([^/]+\\.xml)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern GITHUB_BLOB = Pattern.compile("^https://github\\.com/([^/]+)/([^/]+)/blob/([^/]+)/(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHA_256 = Pattern.compile("^[a-fA-F0-9]{64}$");
    private static final Pattern SHA_1 = Pattern.compile("^[a-fA-F0-9]{40}$");

    private final Executor executor;
    private final Logger logger;
    private final HttpClient httpClient;
    private volatile String manifestUrl;
    private volatile boolean allowCustomHosts;
    private volatile ManifestData cached;
    private volatile long lastFetchedMs;
    private final Set<String> seenAnnouncements = ConcurrentHashMap.newKeySet();

    public ManifestService(String manifestUrl, boolean allowCustomHosts, Executor executor, Logger logger) {
        this.manifestUrl = (manifestUrl == null || manifestUrl.isBlank()) ? DEFAULT_MANIFEST_URL : manifestUrl.trim();
        this.allowCustomHosts = allowCustomHosts;
        this.executor = executor;
        this.logger = logger;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public void clearPlayer(UUID playerId) {
        if (playerId == null) return;
        String prefix = playerId + ":";
        seenAnnouncements.removeIf(k -> k.startsWith(prefix));
    }

    public void reconfigure(String manifestUrl, boolean allowCustomHosts) {
        this.manifestUrl = (manifestUrl == null || manifestUrl.isBlank()) ? DEFAULT_MANIFEST_URL : manifestUrl.trim();
        this.allowCustomHosts = allowCustomHosts;
    }

    public String manifestUrl() {
        return manifestUrl;
    }

    public Optional<ManifestData> cached() {
        return Optional.ofNullable(cached);
    }

    public long lastFetchedMs() {
        return lastFetchedMs;
    }

    /** Rewrites user-friendly GitHub file URLs like {@code https://github.com/TIS199/GameCraft/manifest.xml} to raw HTTPS URLs. */
    public static String normalizeUrl(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        Matcher blob = GITHUB_BLOB.matcher(trimmed);
        if (blob.matches()) {
            return "https://raw.githubusercontent.com/" + blob.group(1) + "/" + blob.group(2)
                    + "/" + blob.group(3) + "/" + blob.group(4);
        }
        Matcher rootXml = GITHUB_ROOT_XML.matcher(trimmed);
        if (rootXml.matches()) {
            return "https://raw.githubusercontent.com/" + rootXml.group(1) + "/" + rootXml.group(2)
                    + "/main/" + rootXml.group(3);
        }
        return trimmed;
    }

    public CompletableFuture<Optional<ManifestData>> refreshAsync() {
        return CompletableFuture.supplyAsync(() -> {
            try {
                ManifestData data = fetchNow();
                this.cached = data;
                this.lastFetchedMs = System.currentTimeMillis();
                return Optional.of(data);
            } catch (Exception ex) {
                logger.warning("Could not fetch GameCraft manifest.xml from " + manifestUrl + ": " + ex.getMessage());
                return Optional.ofNullable(cached);
            }
        }, executor);
    }

    public ManifestData fetchNow() throws IOException, InterruptedException {
        URI uri = validatedUri(normalizeUrl(manifestUrl));
        HttpRequest req = HttpRequest.newBuilder(uri)
                .header("User-Agent", "GameCraft-ManifestClient/1.0")
                .timeout(Duration.ofSeconds(15))
                .GET().build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IOException("HTTP " + resp.statusCode());
        }
        return parseXml(resp.body());
    }

    /** Parses a manifest XML string safely with XXE protections enabled. */
    public static ManifestData parseXml(String xml) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            Document doc = builder.parse(new InputSource(new StringReader(xml)));
            Element root = doc.getDocumentElement();
            if (root == null || !"manifest".equals(root.getTagName())) {
                throw new IOException("Root XML element must be <manifest>");
            }
            int schema = parseInt(root.getAttribute("schema"), 1);
            int apiVersion = parseInt(root.getAttribute("apiVersion"), 1);
            String updatedAt = root.getAttribute("updatedAt");

            List<ManifestData.Announcement> announcements = new ArrayList<>();
            NodeList annNodes = root.getElementsByTagName("announcement");
            for (int i = 0; i < annNodes.getLength(); i++) {
                Element el = (Element) annNodes.item(i);
                announcements.add(new ManifestData.Announcement(
                        el.getAttribute("id"),
                        defaultStr(el.getAttribute("level"), "info"),
                        defaultStr(el.getAttribute("target"), "all"),
                        !"false".equalsIgnoreCase(el.getAttribute("active")),
                        el.getAttribute("minVersion"),
                        el.getAttribute("maxVersion"),
                        el.getAttribute("title"),
                        el.getAttribute("url"),
                        el.getTextContent() == null ? "" : el.getTextContent().trim().replaceAll("\\s+", " ")
                ));
            }

            ManifestData.ResourcePackSpec javaPack = null;
            ManifestData.ResourcePackSpec bedrockPack = null;
            NodeList rpNodes = root.getElementsByTagName("resourcePack");
            if (rpNodes.getLength() > 0) {
                Element rp = (Element) rpNodes.item(0);
                NodeList jn = rp.getElementsByTagName("java");
                if (jn.getLength() > 0) javaPack = parsePack((Element) jn.item(0));
                NodeList bn = rp.getElementsByTagName("bedrock");
                if (bn.getLength() > 0) bedrockPack = parsePack((Element) bn.item(0));
            }

            String latestCore = "";
            String recommendedCore = "";
            List<ManifestData.CoreRelease> releases = new ArrayList<>();
            NodeList coreNodes = root.getElementsByTagName("core");
            if (coreNodes.getLength() > 0) {
                Element coreEl = (Element) coreNodes.item(0);
                latestCore = coreEl.getAttribute("latest");
                recommendedCore = defaultStr(coreEl.getAttribute("recommended"), latestCore);
                NodeList relNodes = coreEl.getElementsByTagName("release");
                for (int i = 0; i < relNodes.getLength(); i++) {
                    Element relEl = (Element) relNodes.item(i);
                    List<ManifestData.PlatformArtifact> artifacts = new ArrayList<>();
                    NodeList artNodes = relEl.getElementsByTagName("artifact");
                    for (int j = 0; j < artNodes.getLength(); j++) {
                        Element aEl = (Element) artNodes.item(j);
                        artifacts.add(new ManifestData.PlatformArtifact(
                                aEl.getAttribute("platform"),
                                aEl.getAttribute("mcVersion"),
                                aEl.getAttribute("url"),
                                aEl.getAttribute("sha256"),
                                aEl.getAttribute("sha1")
                        ));
                    }
                    releases.add(new ManifestData.CoreRelease(
                            relEl.getAttribute("version"),
                            relEl.getAttribute("releaseDate"),
                            relEl.getAttribute("changelog"),
                            List.copyOf(artifacts)
                    ));
                }
            }

            List<ManifestData.ClientModEntry> clientMods = new ArrayList<>();
            NodeList cmNodes = root.getElementsByTagName("clientMod");
            for (int i = 0; i < cmNodes.getLength(); i++) {
                Element cm = (Element) cmNodes.item(i);
                clientMods.add(new ManifestData.ClientModEntry(
                        cm.getAttribute("loader"),
                        cm.getAttribute("mcVersion"),
                        cm.getAttribute("version"),
                        cm.getAttribute("url"),
                        cm.getAttribute("sha256"),
                        cm.getAttribute("sha1")
                ));
            }

            List<ManifestData.ModuleCatalogEntry> modules = new ArrayList<>();
            NodeList modNodes = root.getElementsByTagName("module");
            for (int i = 0; i < modNodes.getLength(); i++) {
                Element mEl = (Element) modNodes.item(i);
                List<ManifestData.ModuleVersionEntry> vers = new ArrayList<>();
                NodeList vNodes = mEl.getElementsByTagName("version");
                for (int j = 0; j < vNodes.getLength(); j++) {
                    Element vEl = (Element) vNodes.item(j);
                    vers.add(new ManifestData.ModuleVersionEntry(
                            vEl.getAttribute("id"),
                            parseInt(vEl.getAttribute("apiVersion"), 1),
                            vEl.getAttribute("url"),
                            vEl.getAttribute("sha256"),
                            vEl.getAttribute("sha1")
                    ));
                }
                modules.add(new ManifestData.ModuleCatalogEntry(
                        mEl.getAttribute("id").toLowerCase(Locale.ROOT),
                        defaultStr(mEl.getAttribute("name"), mEl.getAttribute("id")),
                        mEl.getAttribute("latest"),
                        mEl.getAttribute("description"),
                        List.copyOf(vers)
                ));
            }

            return new ManifestData(schema, apiVersion, updatedAt, List.copyOf(announcements),
                    javaPack, bedrockPack, latestCore, recommendedCore,
                    List.copyOf(releases), List.copyOf(clientMods), List.copyOf(modules));
        } catch (IOException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IOException("Invalid manifest.xml: " + ex.getMessage(), ex);
        }
    }

    private static ManifestData.ResourcePackSpec parsePack(Element el) {
        return new ManifestData.ResourcePackSpec(
                el.getAttribute("version"),
                el.getAttribute("url"),
                el.getAttribute("sha1"),
                el.getAttribute("sha256"),
                "true".equalsIgnoreCase(el.getAttribute("required")),
                el.getAttribute("prompt")
        );
    }

    public boolean isUpdateAvailable(String currentVersion) {
        ManifestData data = cached;
        if (data == null || data.latestCoreVersion() == null || data.latestCoreVersion().isBlank()) return false;
        return compareVersions(currentVersion, data.latestCoreVersion()) < 0;
    }

    public List<ManifestData.Announcement> activeAnnouncementsFor(String currentVersion, boolean isAdmin, UUID playerId, boolean onlyUnseen) {
        ManifestData data = cached;
        if (data == null) return List.of();
        List<ManifestData.Announcement> matched = new ArrayList<>();
        for (ManifestData.Announcement a : data.announcements()) {
            if (!a.active() || a.message().isBlank()) continue;
            if ("admin".equalsIgnoreCase(a.target()) && !isAdmin) continue;
            if (!a.minVersion().isBlank() && compareVersions(currentVersion, a.minVersion()) < 0) continue;
            if (!a.maxVersion().isBlank() && compareVersions(currentVersion, a.maxVersion()) > 0) continue;
            if (onlyUnseen && playerId != null) {
                if (!seenAnnouncements.add(playerId + ":" + a.id())) continue;
            }
            matched.add(a);
        }
        return matched;
    }

    /** Downloads a verified core plugin/mod JAR (latest or selected version) into {@code stagingDir}. */
    public CompletableFuture<DownloadResult> downloadCoreAsync(String platform, String mcVersion, String requestedVersion,
                                                               Path stagingDir, boolean requireChecksum) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                ManifestData data = cached != null ? cached : fetchNow();
                cached = data;
                ManifestData.CoreRelease release = data.findCoreRelease(requestedVersion)
                        .orElseThrow(() -> new IOException("Release version not found in manifest.xml: " + requestedVersion));
                ManifestData.PlatformArtifact artifact = release.findArtifact(platform, mcVersion)
                        .orElseThrow(() -> new IOException("No artifact for platform '" + platform + "' in version " + release.version()));
                if (artifact.url() == null || artifact.url().isBlank()) {
                    throw new IOException("Artifact URL is blank in manifest.xml");
                }
                Files.createDirectories(stagingDir);
                String fileName = fileNameFromUrl(artifact.url(), "GameCraft-" + release.version() + ".jar");
                Path destination = stagingDir.resolve(fileName);
                downloadAndVerify(artifact.url(), artifact.sha256(), artifact.sha1(), destination, requireChecksum);
                return new DownloadResult(true, release.version(), destination,
                        "Downloaded GameCraft " + release.version() + " (" + fileName + ") — restart server to apply.");
            } catch (Exception ex) {
                return new DownloadResult(false, "", null, "Core download failed: " + ex.getMessage());
            }
        }, executor);
    }

    /** Downloads a verified game module JAR (latest or selected version) into {@code modulesDir}. */
    public CompletableFuture<DownloadResult> downloadModuleAsync(String moduleId, String requestedVersion,
                                                                 Path modulesDir, boolean requireChecksum) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                ManifestData data = cached != null ? cached : fetchNow();
                cached = data;
                ManifestData.ModuleCatalogEntry entry = data.findModule(moduleId)
                        .orElseThrow(() -> new IOException("Module '" + moduleId + "' is not listed in manifest.xml"));
                ManifestData.ModuleVersionEntry ver = entry.findVersion(requestedVersion)
                        .orElseThrow(() -> new IOException("Version '" + requestedVersion + "' not found for module '" + moduleId + "'"));
                if (ver.url() == null || ver.url().isBlank()) {
                    throw new IOException("Module download URL is blank in manifest.xml");
                }
                Files.createDirectories(modulesDir);
                Path current = modulesDir.resolve(entry.id() + ".jar");
                Path destination = Files.isRegularFile(current)
                        ? modulesDir.resolve(entry.id() + ".pending.jar")
                        : current;
                downloadAndVerify(ver.url(), ver.sha256(), ver.sha1(), destination, requireChecksum);
                return new DownloadResult(true, ver.version(), destination,
                        "Downloaded module '" + entry.id() + "' v" + ver.version()
                                + (destination.getFileName().toString().endsWith(".pending.jar")
                                ? " (staged as pending; restart server to activate)."
                                : " — enable it in config.yml and restart to load."));
            } catch (Exception ex) {
                return new DownloadResult(false, "", null, "Module download failed: " + ex.getMessage());
            }
        }, executor);
    }

    private void downloadAndVerify(String url, String expectedSha256, String expectedSha1,
                                   Path destination, boolean requireChecksum) throws IOException, InterruptedException, NoSuchAlgorithmException {
        URI uri = validatedUri(normalizeUrl(url));
        String sha256 = expectedSha256 == null ? "" : expectedSha256.trim().toLowerCase(Locale.ROOT);
        String sha1 = expectedSha1 == null ? "" : expectedSha1.trim().toLowerCase(Locale.ROOT);
        if (requireChecksum && !SHA_256.matcher(sha256).matches() && !SHA_1.matcher(sha1).matches()) {
            throw new IOException("Checksum is required by config, but manifest.xml entry has no valid SHA-256 or SHA-1");
        }
        Path temp = destination.resolveSibling(destination.getFileName() + ".part");
        HttpRequest req = HttpRequest.newBuilder(uri)
                .header("User-Agent", "GameCraft-ManifestClient/1.0")
                .timeout(Duration.ofMinutes(3))
                .GET().build();
        try {
            HttpResponse<Path> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofFile(temp));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                throw new IOException("HTTP " + resp.statusCode());
            }
            if (SHA_256.matcher(sha256).matches()) {
                String actual = hashFile(temp, "SHA-256");
                if (!actual.equals(sha256)) {
                    throw new IOException("SHA-256 mismatch (expected " + sha256 + ", got " + actual + ")");
                }
            } else if (SHA_1.matcher(sha1).matches()) {
                String actual = hashFile(temp, "SHA-1");
                if (!actual.equals(sha1)) {
                    throw new IOException("SHA-1 mismatch (expected " + sha1 + ", got " + actual + ")");
                }
            }
            try {
                Files.move(temp, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | InterruptedException | NoSuchAlgorithmException | RuntimeException ex) {
            try { Files.deleteIfExists(temp); } catch (IOException ignored) { }
            throw ex;
        }
    }

    private URI validatedUri(String value) throws IOException {
        try {
            URI uri = URI.create(value);
            String host = uri.getHost();
            if (host == null || uri.getUserInfo() != null || !"https".equalsIgnoreCase(uri.getScheme())) {
                throw new IOException("Only HTTPS URLs without credentials are accepted");
            }
            if (!allowCustomHosts) {
                boolean github = host.equalsIgnoreCase("github.com")
                        || host.equalsIgnoreCase("raw.githubusercontent.com")
                        || host.endsWith(".githubusercontent.com");
                if (!github) {
                    throw new IOException("Untrusted host '" + host + "' (enable manifest.allow-custom-hosts to allow non-GitHub mirrors)");
                }
            }
            return uri;
        } catch (IllegalArgumentException ex) {
            throw new IOException("Malformed URL: " + value, ex);
        }
    }

    public static String hashFile(Path file, String algorithm) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance(algorithm);
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) digest.update(buf, 0, n);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /**
     * Compares SemVer versions (e.g. {@code 3.3.3}, {@code 3.3.3-feat-roulette.g7995bc5}, {@code 0.1.0-SNAPSHOT}),
     * ignoring build metadata ({@code +26.3}) and NeoForge's trailing MC version suffix ({@code -26.3}, {@code -1.21.11}).
     * Any pre-release qualifier sorts strictly lower than the corresponding stable release.
     */
    public static int compareVersions(String a, String b) {
        int[] pa = parseVersionParts(a);
        int[] pb = parseVersionParts(b);
        int len = Math.max(pa.length, pb.length);
        for (int i = 0; i < len; i++) {
            int va = i < pa.length ? pa[i] : 0;
            int vb = i < pb.length ? pb[i] : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        String preA = extractPreRelease(a);
        String preB = extractPreRelease(b);
        if (preA.isEmpty() && preB.isEmpty()) return 0;
        if (preA.isEmpty()) return 1;
        if (preB.isEmpty()) return -1;
        return comparePreRelease(preA, preB);
    }

    private static String extractPreRelease(String v) {
        if (v == null || v.isBlank()) return "";
        String noBuild = v.trim().replaceFirst("^[vV]", "").split("\\+", 2)[0];
        // NeoForge encodes "+<mc>" as "-<mc>" in neoforge.mods.toml (e.g. "3.3.3-26.3" or "3.3.3-feat.g1234567-1.21.11")
        String cleaned = noBuild.replaceFirst("-(?:1\\.21\\.\\d+|26\\.\\d+(?:\\.\\d+)?)$", "");
        int dash = cleaned.indexOf('-');
        return dash < 0 ? "" : cleaned.substring(dash + 1);
    }

    private static int comparePreRelease(String a, String b) {
        String[] ta = a.split("\\.");
        String[] tb = b.split("\\.");
        int len = Math.min(ta.length, tb.length);
        for (int i = 0; i < len; i++) {
            String sa = ta[i];
            String sb = tb[i];
            if (sa.equals(sb)) continue;
            boolean numA = sa.matches("\\d+");
            boolean numB = sb.matches("\\d+");
            if (numA && numB) {
                int cmp = Long.compare(Long.parseLong(sa), Long.parseLong(sb));
                if (cmp != 0) return cmp;
            } else if (numA != numB) {
                return numA ? -1 : 1;
            } else {
                int cmp = sa.compareToIgnoreCase(sb);
                if (cmp != 0) return cmp;
            }
        }
        return Integer.compare(ta.length, tb.length);
    }

    private static int[] parseVersionParts(String v) {
        if (v == null || v.isBlank()) return new int[]{0};
        String core = v.trim().replaceFirst("^[vV]", "").split("[-+]", 2)[0];
        String[] tokens = core.split("\\.");
        int[] out = new int[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            try { out[i] = Integer.parseInt(tokens[i].replaceAll("[^0-9]", "")); }
            catch (NumberFormatException ignored) { out[i] = 0; }
        }
        return out;
    }

    private static String fileNameFromUrl(String url, String fallback) {
        try {
            String path = URI.create(url).getPath();
            if (path != null && path.contains("/")) {
                String tail = path.substring(path.lastIndexOf('/') + 1).replace("%2B", "+").replace("%2b", "+");
                if (!tail.isBlank() && tail.endsWith(".jar")) return tail.replaceAll("[^a-zA-Z0-9._+-]", "_");
            }
        } catch (RuntimeException ignored) { }
        return fallback;
    }

    private static int parseInt(String value, int fallback) {
        if (value == null || value.isBlank()) return fallback;
        try { return Integer.parseInt(value.trim()); } catch (NumberFormatException ignored) { return fallback; }
    }

    private static String defaultStr(String value, String fallback) {
        return (value == null || value.isBlank()) ? fallback : value;
    }

    public record DownloadResult(boolean success, String version, Path file, String message) { }
}
