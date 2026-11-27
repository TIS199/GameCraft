package io.github.tis199.gamecraft.mod.manifest;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Immutable data model parsed from GameCraft's central {@code manifest.xml}. */
public record ManifestData(
        int schema,
        int apiVersion,
        String updatedAt,
        List<Announcement> announcements,
        ResourcePackSpec javaResourcePack,
        ResourcePackSpec bedrockResourcePack,
        String latestCoreVersion,
        String recommendedCoreVersion,
        List<CoreRelease> coreReleases,
        List<ClientModEntry> clientMods,
        List<ModuleCatalogEntry> modules
) {
    public record Announcement(
            String id,
            String level,
            String target,
            boolean active,
            String minVersion,
            String maxVersion,
            String title,
            String url,
            String message
    ) { }

    public record ResourcePackSpec(
            String version,
            String url,
            String sha1,
            String sha256,
            boolean required,
            String prompt
    ) {
        public boolean hasValidUrl() {
            return url != null && (url.startsWith("https://") || url.startsWith("http://"));
        }
    }

    public record PlatformArtifact(
            String platform,
            String mcVersion,
            String url,
            String sha256,
            String sha1
    ) { }

    public record CoreRelease(
            String version,
            String releaseDate,
            String changelog,
            List<PlatformArtifact> artifacts
    ) {
        public Optional<PlatformArtifact> findArtifact(String platform, String mcVersion) {
            String plat = platform == null ? "" : platform.toLowerCase(Locale.ROOT);
            String mc = mcVersion == null ? "" : mcVersion.toLowerCase(Locale.ROOT);
            Optional<PlatformArtifact> matched = artifacts.stream()
                    .filter(a -> a.platform().equalsIgnoreCase(plat))
                    .filter(a -> mc.isEmpty() || a.mcVersion().isEmpty()
                            || a.mcVersion().equalsIgnoreCase(mc)
                            || a.mcVersion().toLowerCase(Locale.ROOT).contains(mc))
                    .findFirst();
            if (matched.isPresent() || !mc.isEmpty()) return matched;
            return artifacts.stream().filter(a -> a.platform().equalsIgnoreCase(plat)).findFirst();
        }
    }

    public record ClientModEntry(
            String loader,
            String mcVersion,
            String version,
            String url,
            String sha256,
            String sha1
    ) { }

    public record ModuleVersionEntry(
            String version,
            int apiVersion,
            String url,
            String sha256,
            String sha1
    ) { }

    public record ModuleCatalogEntry(
            String id,
            String name,
            String latest,
            String description,
            List<ModuleVersionEntry> versions
    ) {
        public Optional<ModuleVersionEntry> findVersion(String requestedVersion) {
            boolean wantLatest = requestedVersion == null || requestedVersion.isBlank() || "latest".equalsIgnoreCase(requestedVersion);
            String target = wantLatest ? latest : requestedVersion;
            Optional<ModuleVersionEntry> exact = versions.stream().filter(v -> v.version().equalsIgnoreCase(target)).findFirst();
            if (exact.isPresent() || !wantLatest) return exact;
            return versions.isEmpty() ? Optional.empty() : Optional.of(versions.get(0));
        }
    }

    public Optional<CoreRelease> findCoreRelease(String requestedVersion) {
        boolean wantLatest = requestedVersion == null || requestedVersion.isBlank() || "latest".equalsIgnoreCase(requestedVersion);
        String target = wantLatest ? latestCoreVersion : requestedVersion;
        Optional<CoreRelease> exact = coreReleases.stream().filter(r -> r.version().equalsIgnoreCase(target)).findFirst();
        if (exact.isPresent() || !wantLatest) return exact;
        return coreReleases.isEmpty() ? Optional.empty() : Optional.of(coreReleases.get(0));
    }

    public Optional<ModuleCatalogEntry> findModule(String moduleId) {
        if (moduleId == null) return Optional.empty();
        return modules.stream().filter(m -> m.id().equalsIgnoreCase(moduleId)).findFirst();
    }
}
