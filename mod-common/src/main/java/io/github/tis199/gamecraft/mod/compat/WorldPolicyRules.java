package io.github.tis199.gamecraft.mod.compat;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java per-world &amp; per-game access control evaluator shared across Paper (including Multiverse-Core aliases),
 * Fabric, and NeoForge servers.
 */
public final class WorldPolicyRules {
    public record Config(
            boolean whitelistMode,
            List<String> allowedWorlds,
            List<String> blockedWorlds,
            boolean allowNether,
            boolean allowEnd,
            Map<String, List<String>> perGameWorlds
    ) { }

    public record Decision(boolean allowed, String reason) {
        public static final Decision ALLOWED = new Decision(true, "");
        public static Decision denied(String reason) { return new Decision(false, reason); }
    }

    private WorldPolicyRules() { }

    /**
     * Evaluates whether a game may be played in a world.
     *
     * @param cfg          world policy configuration
     * @param worldName    canonical Bukkit world name or dimension key (e.g. {@code world}, {@code minecraft:overworld})
     * @param worldAlias   optional Multiverse alias (may be null/blank)
     * @param environment  environment tag ({@code NORMAL}, {@code NETHER}, {@code THE_END}, or blank)
     * @param gameId       optional game module id (e.g. {@code chess}), or null for general lobby check
     */
    public static Decision evaluate(Config cfg, String worldName, String worldAlias, String environment, String gameId) {
        if (cfg == null || worldName == null || worldName.isBlank()) return Decision.ALLOWED;

        String display = (worldAlias != null && !worldAlias.isBlank()) ? worldAlias : worldName;
        String env = environment == null ? "" : environment.trim().toUpperCase(Locale.ROOT);

        // 1. Per-game world overrides (if configured for this gameId, must match one of its listed worlds)
        if (gameId != null && !gameId.isBlank() && cfg.perGameWorlds() != null) {
            List<String> restricted = cfg.perGameWorlds().get(gameId.toLowerCase(Locale.ROOT));
            if (restricted != null && !restricted.isEmpty()) {
                if (!matchesAny(restricted, worldName, worldAlias)) {
                    return Decision.denied(gameId + " can only be played in: " + String.join(", ", restricted));
                }
                return Decision.ALLOWED;
            }
        }

        // 2. Dimension environment toggles (Nether / End) apply across both whitelist and blacklist modes
        boolean isNether = env.equals("NETHER") || (env.isEmpty() && worldName.toLowerCase(Locale.ROOT).contains("nether"));
        boolean isEnd = env.equals("THE_END") || (env.isEmpty() && (worldName.toLowerCase(Locale.ROOT).contains("the_end")
                || worldName.equalsIgnoreCase("world_the_end")));
        if (!cfg.allowNether() && isNether) {
            return Decision.denied("GameCraft matches are disabled in Nether worlds");
        }
        if (!cfg.allowEnd() && isEnd) {
            return Decision.denied("GameCraft matches are disabled in End worlds");
        }

        // 3. Global whitelist vs blacklist
        if (cfg.whitelistMode()) {
            if (matchesAny(cfg.allowedWorlds(), worldName, worldAlias)) {
                return Decision.ALLOWED;
            }
            return Decision.denied("GameCraft matches are not enabled in world '" + display + "'");
        }

        if (matchesAny(cfg.blockedWorlds(), worldName, worldAlias)) {
            return Decision.denied("GameCraft matches are disabled in world '" + display + "'");
        }
        return Decision.ALLOWED;
    }

    private static boolean matchesAny(Collection<String> patterns, String worldName, String worldAlias) {
        if (patterns == null || patterns.isEmpty()) return false;
        String lowerName = worldName.toLowerCase(Locale.ROOT);
        String shortName = lowerName.contains(":") ? lowerName.substring(lowerName.indexOf(':') + 1) : lowerName;
        String lowerAlias = worldAlias == null ? "" : worldAlias.trim().toLowerCase(Locale.ROOT);
        for (String raw : patterns) {
            if (raw == null || raw.isBlank()) continue;
            String p = raw.trim().toLowerCase(Locale.ROOT);
            if (p.equals("*") || p.equals(lowerName) || p.equals(shortName)
                    || (!lowerAlias.isEmpty() && p.equals(lowerAlias))) {
                return true;
            }
            if (p.endsWith("*") && p.length() > 1) {
                String prefix = p.substring(0, p.length() - 1);
                if (lowerName.startsWith(prefix) || shortName.startsWith(prefix)
                        || (!lowerAlias.isEmpty() && lowerAlias.startsWith(prefix))) {
                    return true;
                }
            }
        }
        return false;
    }
}
