package io.github.tis199.gamecraft.mod.flag;

import io.github.tis199.gamecraft.mod.text.MiniMessageParser;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * ISO-3166 country &amp; flag catalog matching BetterChat's 249 Twemoji flag glyphs ({@code gamecraft:flags}, PUA {@code U+E000..U+E6FF}).
 * Used strictly within GameCraft UIs, match chat channels, HUDs, and leaderboards.
 */
public final class CountryCatalog {
    public static final String EARTH = "EARTH";
    public static final String UNKNOWN = "ZZ";
    public static final List<String> POPULAR_CODES = List.of(
            "US", "GB", "BD", "IN", "CA", "DE", "FR", "BR", "JP", "KR",
            "AU", "ID", "PH", "PK", "TR", "PL", "RU", "ES", "MX", "IT",
            "NL", "SE", "SA", "EG", "EARTH"
    );

    private static final Map<String, String> COUNTRIES = buildCatalog();

    private CountryCatalog() { }

    private static Map<String, String> buildCatalog() {
        Map<String, String> map = new TreeMap<>();
        for (String code : Locale.getISOCountries()) {
            Locale loc = new Locale.Builder().setRegion(code).build();
            map.put(code.toUpperCase(Locale.ROOT), loc.getDisplayCountry(Locale.ENGLISH));
        }
        map.put(EARTH, "Earth (Global)");
        map.put(UNKNOWN, "Hidden / Unset");
        return Collections.unmodifiableMap(map);
    }

    public static Map<String, String> all() {
        return COUNTRIES;
    }

    public static String normalize(String input) {
        if (input == null || input.isBlank()) return EARTH;
        String clean = input.trim().toUpperCase(Locale.ROOT);
        if (clean.equals("GLOBAL") || clean.equals("WORLD") || clean.equals("EARTH")) return EARTH;
        if (clean.equals("NONE") || clean.equals("HIDDEN") || clean.equals("OFF") || clean.equals("ZZ")) return UNKNOWN;
        if (COUNTRIES.containsKey(clean)) return clean;
        return EARTH;
    }

    /** Resolves by ISO-2 code OR English country name (case-insensitive, prefix match supported). */
    public static Optional<String> resolve(String query) {
        if (query == null || query.isBlank()) return Optional.empty();
        String q = query.trim();
        String up = q.toUpperCase(Locale.ROOT);
        if (up.equals("GLOBAL") || up.equals("WORLD") || up.equals("EARTH")) return Optional.of(EARTH);
        if (up.equals("NONE") || up.equals("HIDDEN") || up.equals("ZZ")) return Optional.of(UNKNOWN);
        if (COUNTRIES.containsKey(up)) return Optional.of(up);
        String low = q.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> e : COUNTRIES.entrySet()) {
            if (e.getValue().equalsIgnoreCase(q)) return Optional.of(e.getKey());
        }
        for (Map.Entry<String, String> e : COUNTRIES.entrySet()) {
            if (e.getValue().toLowerCase(Locale.ROOT).startsWith(low)) return Optional.of(e.getKey());
        }
        for (Map.Entry<String, String> e : COUNTRIES.entrySet()) {
            if (e.getValue().toLowerCase(Locale.ROOT).contains(low)) return Optional.of(e.getKey());
        }
        return Optional.empty();
    }

    public static List<Map.Entry<String, String>> search(String query) {
        if (query == null || query.isBlank()) {
            return COUNTRIES.entrySet().stream()
                    .filter(e -> !e.getKey().equals(UNKNOWN))
                    .toList();
        }
        String low = query.trim().toLowerCase(Locale.ROOT);
        return COUNTRIES.entrySet().stream()
                .filter(e -> !e.getKey().equals(UNKNOWN))
                .filter(e -> e.getKey().toLowerCase(Locale.ROOT).contains(low)
                        || e.getValue().toLowerCase(Locale.ROOT).contains(low))
                .toList();
    }

    public static String displayName(String code) {
        return COUNTRIES.getOrDefault(normalize(code), "Earth (Global)");
    }

    /** Private-use glyph character matching {@code gamecraft:flags} (and {@code betterchat:flags}) 1:1. */
    public static String glyph(String code) {
        String norm = normalize(code);
        if (norm.equals(EARTH) || norm.equals("IL")) return Character.toString(0xE6FF);
        if (norm.equals(UNKNOWN)) return Character.toString(0xE6FE);
        if (norm.length() == 2 && norm.charAt(0) >= 'A' && norm.charAt(0) <= 'Z'
                && norm.charAt(1) >= 'A' && norm.charAt(1) <= 'Z') {
            return Character.toString(0xE000 + (norm.charAt(0) - 'A') * 26 + (norm.charAt(1) - 'A'));
        }
        return Character.toString(0xE6FF);
    }

    /** Standard Unicode flag emoji fallback (for logs, Bedrock forms, or when glyphs are disabled). */
    public static String emoji(String code) {
        String norm = normalize(code);
        if (norm.equals(EARTH)) return "🌍";
        if (norm.equals(UNKNOWN)) return "🌐";
        if (norm.length() != 2 || !norm.chars().allMatch(c -> c >= 'A' && c <= 'Z')) return "🌐";
        int first = 0x1F1E6 + norm.charAt(0) - 'A';
        int second = 0x1F1E6 + norm.charAt(1) - 'A';
        return new String(Character.toChars(first)) + new String(Character.toChars(second));
    }

    /**
     * MiniMessage badge {@code [<font:gamecraft:flags>GLYPH</font>]} (or {@code [EMOJI]}) + player name.
     * Example rendered output: {@code [🇧🇩] TIS199}.
     */
    public static String flagBadgeMini(String code, boolean useResourcePackGlyph) {
        String norm = normalize(code);
        if (useResourcePackGlyph) {
            return "<dark_gray>[</dark_gray><white><font:gamecraft:flags>" + glyph(norm) + "</font></white><dark_gray>]</dark_gray>";
        }
        return "<dark_gray>[</dark_gray><white>" + emoji(norm) + "</white><dark_gray>]</dark_gray>";
    }

    public static String formatPlayerMini(String code, String playerName, boolean useResourcePackGlyph) {
        return flagBadgeMini(code, useResourcePackGlyph) + " " + MiniMessageParser.escape(playerName == null ? "Player" : playerName);
    }
}
