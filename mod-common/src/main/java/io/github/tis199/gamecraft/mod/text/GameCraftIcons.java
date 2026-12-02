package io.github.tis199.gamecraft.mod.text;

import io.github.tis199.gamecraft.mod.board2d.Board2DGlyphs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Maps every Unicode emoji and game symbol used in GameCraft chat, dialogs, bossbars, actionbars,
 * and toasts to GameCraft's custom pixel-art bitmap font ({@code gamecraft:icons}, PUA {@code U+E700..U+E73F}).
 *
 * <p>Matches {@code resource-packs/scripts/generate_icons_font.py} 1:1. Full-color icons
 * ({@code U+E700..U+E73B}) are emitted with explicit white color ({@code #FFFFFF}) so surrounding
 * MiniMessage text colors never tint them; tintable icons ({@code U+E73C..U+E73F}) inherit the
 * surrounding text color. When custom icons are unavailable (Bedrock, &lt;1.16 ViaVersion, declined
 * resource pack, console, or {@code ui.custom-emoji-textures: false}), non-BMP emojis gracefully
 * fall back to crisp Minecraft-native symbols or short ASCII labels with zero tofu boxes.
 */
public final class GameCraftIcons {
    public static final String FONT_KEY = Board2DGlyphs.ICONS_FONT_KEY;
    public static final int BASE_CODEPOINT = 0xE700;
    public static final int ICON_COUNT = 64;

    public record IconDef(String name, char glyph, boolean tintable, String fallback) { }

    private static final Map<Integer, IconDef> BY_CODEPOINT;
    private static final Map<String, IconDef> BY_NAME;

    static {
        Map<Integer, IconDef> cp = new HashMap<>(128);
        Map<String, IconDef> names = new LinkedHashMap<>(ICON_COUNT * 2);

        register(cp, names, 0,  "trophy",         false, "[WIN]",   0x1F3C6);
        register(cp, names, 1,  "fire",           false, "[HOT]",   0x1F525);
        register(cp, names, 2,  "dice",           false, "[DICE]",  0x1F3B2);
        register(cp, names, 3,  "joker",          false, "[CARD]",  0x1F0CF, 0x1F3B4);
        register(cp, names, 4,  "top_hat",        false, "[HAT]",   0x1F3A9);
        register(cp, names, 5,  "stopwatch",      false, "[TIME]",  0x23F1, 0x23F0);
        register(cp, names, 6,  "hourglass",      false, "[WAIT]",  0x23F3, 0x231B);
        register(cp, names, 7,  "warning",        false, "[!]",     0x26A0);
        register(cp, names, 8,  "lightning",      false, "[!]",     0x26A1);
        register(cp, names, 9,  "boom",           false, "[BOOM]",  0x1F4A5);
        register(cp, names, 10, "map",            false, "[MAP]",   0x1F5FA);
        register(cp, names, 11, "coffee",         false, "[COZY]",  0x2615);
        register(cp, names, 12, "numbers",        false, "[#]",     0x1F522);
        register(cp, names, 13, "gear",           false, "[CFG]",   0x2699);
        register(cp, names, 14, "robot",          false, "[AI]",    0x1F916);
        register(cp, names, 15, "globe",          false, "[NET]",   0x1F30D, 0x1F310, 0x1F30E, 0x1F30F);
        register(cp, names, 16, "police",         false, "[JAIL]",  0x1F694, 0x1F693);
        register(cp, names, 17, "house",          false, "[HOME]",  0x1F3E0, 0x1F3E1, 0x1F3D8);
        register(cp, names, 18, "lock",           false, "[LOCK]",  0x1F512);
        register(cp, names, 19, "unlock",         false, "[OPEN]",  0x1F513);
        register(cp, names, 20, "money_bag",      false, "[$]",     0x1F4B0);
        register(cp, names, 21, "gamepad",        false, "[PLAY]",  0x1F3AE);
        register(cp, names, 22, "chat",           false, "[CHAT]",  0x1F4AC);
        register(cp, names, 23, "medal_gold",     false, "[1st]",   0x1F947);
        register(cp, names, 24, "medal_silver",   false, "[2nd]",   0x1F948);
        register(cp, names, 25, "medal_bronze",   false, "[3rd]",   0x1F949);
        register(cp, names, 26, "bank",           false, "[BANK]",  0x1F3E6);
        register(cp, names, 27, "search",         false, "[FIND]",  0x1F50E, 0x1F50D);
        register(cp, names, 28, "flying_money",   false, "[-$]",    0x1F4B8);
        register(cp, names, 29, "cash",           false, "[$]",     0x1F4B5);
        register(cp, names, 30, "handshake",      false, "[DRAW]",  0x1F91D);
        register(cp, names, 31, "bell",           false, "[!]",     0x1F514);
        register(cp, names, 32, "flag_white",     false, "[QUIT]",  0x1F3F3, 0x1F6A9);
        register(cp, names, 33, "envelope",       false, "[INV]",   0x1F4E9, 0x2709);
        register(cp, names, 34, "check",          false, "✓",       0x2714, 0x2713, 0x2705);
        register(cp, names, 35, "cross",          false, "✕",       0x2716, 0x2715, 0x274C);
        register(cp, names, 36, "play",           false, ">",       0x25B6);
        register(cp, names, 37, "skip",           false, ">>",      0x23ED);
        register(cp, names, 38, "download",       false, "[DL]",    0x2B07);
        register(cp, names, 39, "undo",           false, "[BACK]",  0x21A9, 0x21BA);
        register(cp, names, 40, "refresh",        false, "[SYNC]",  0x27F3, 0x1F504, 0x1F501, 0x267B);
        register(cp, names, 41, "infinity",       false, "∞",       0x221E);
        register(cp, names, 42, "sparkle",        false, "*",       0x2726, 0x2728, 0x1F389);
        register(cp, names, 43, "chip",           false, "[BJ]",    0x1F3B0, 0x1FA99);
        register(cp, names, 44, "suit_heart",     false, "♥",       0x2665);
        register(cp, names, 45, "suit_diamond",   false, "♦",       0x2666);
        register(cp, names, 46, "suit_club",      false, "♣",       0x2663);
        register(cp, names, 47, "suit_spade",     false, "♠",       0x2660);
        register(cp, names, 48, "chess_w_king",   false, "♔",       0x2654);
        register(cp, names, 49, "chess_w_queen",  false, "♕",       0x2655);
        register(cp, names, 50, "chess_w_rook",   false, "♖",       0x2656);
        register(cp, names, 51, "chess_w_bishop", false, "♗",       0x2657);
        register(cp, names, 52, "chess_w_knight", false, "♘",       0x2658);
        register(cp, names, 53, "chess_b_king",   false, "♚",       0x265A);
        register(cp, names, 54, "chess_b_queen",  false, "♛",       0x265B);
        register(cp, names, 55, "chess_b_rook",   false, "♜",       0x265C);
        register(cp, names, 56, "chess_b_bishop", false, "♝",       0x265D);
        register(cp, names, 57, "chess_b_knight", false, "♞",       0x265E);
        register(cp, names, 58, "chess_pawn",     false, "♙",       0x2659, 0x265F);
        register(cp, names, 59, "checker_disc",   false, "O",       0x26C0, 0x26C1, 0x26C2, 0x26C3);
        register(cp, names, 60, "star",           true,  "★",       0x2605, 0x2B50);
        register(cp, names, 61, "diamond_bullet", true,  "◆",       0x25C6);
        register(cp, names, 62, "arrow_left",     true,  "←",       0x2190, 0x25C0);
        register(cp, names, 63, "arrow_right",    true,  "→",       0x2192);

        BY_CODEPOINT = Collections.unmodifiableMap(cp);
        BY_NAME = Collections.unmodifiableMap(names);
    }

    private GameCraftIcons() { }

    private static void register(Map<Integer, IconDef> cp, Map<String, IconDef> names,
                                 int index, String name, boolean tintable, String fallback, int... codePoints) {
        IconDef def = new IconDef(name, (char) (BASE_CODEPOINT + index), tintable, fallback);
        names.put(name, def);
        for (int codePoint : codePoints) {
            cp.put(codePoint, def);
        }
    }

    public static Map<String, IconDef> allIcons() {
        return BY_NAME;
    }

    public static IconDef byName(String name) {
        return name == null ? null : BY_NAME.get(name.toLowerCase(Locale.ROOT));
    }

    public static IconDef byCodePoint(int codePoint) {
        return BY_CODEPOINT.get(codePoint);
    }

    /**
     * Rewrites recognized emoji &amp; symbol codepoints inside a MiniMessage string into either
     * custom {@code gamecraft:icons} bitmap tags (when {@code useCustomIcons == true}) or safe
     * non-tofu fallback symbols (when {@code useCustomIcons == false}).
     *
     * <p>Preserves all MiniMessage tags ({@code <...>}) and skips {@code <font:gamecraft:board2d>}
     * and {@code <font:gamecraft:flags>} spans untouched.
     */
    public static String toMiniMessage(String input, boolean useCustomIcons) {
        if (input == null || input.isEmpty()) return "";
        StringBuilder out = new StringBuilder(input.length() + 32);
        int len = input.length();
        int i = 0;
        int skipFontDepth = 0;

        while (i < len) {
            char ch = input.charAt(i);
            if (ch == '\\' && i + 1 < len && (input.charAt(i + 1) == '<' || input.charAt(i + 1) == '\\')) {
                out.append(ch).append(input.charAt(i + 1));
                i += 2;
                continue;
            }
            if (ch == '<') {
                int close = findTagClose(input, i + 1);
                if (close > i) {
                    String tag = input.substring(i, close + 1);
                    String lower = tag.substring(1, tag.length() - 1).trim().toLowerCase(Locale.ROOT);
                    if (lower.startsWith("font:gamecraft:board2d") || lower.startsWith("font:gamecraft:flags")
                            || lower.startsWith("font:gamecraft:icons")) {
                        skipFontDepth++;
                    } else if (lower.equals("/font") && skipFontDepth > 0) {
                        skipFontDepth--;
                    } else if (lower.equals("reset")) {
                        skipFontDepth = 0;
                    }
                    out.append(tag);
                    i = close + 1;
                    continue;
                }
            }
            int codePoint = input.codePointAt(i);
            int charCount = Character.charCount(codePoint);
            if (skipFontDepth == 0) {
                IconDef icon = BY_CODEPOINT.get(codePoint);
                if (icon != null) {
                    int next = i + charCount;
                    // Consume optional Unicode emoji presentation selector (U+FE0F)
                    if (next < len && input.charAt(next) == '\uFE0F') {
                        next++;
                    }
                    if (useCustomIcons) {
                        if (icon.tintable()) {
                            out.append("<italic:false><font:").append(FONT_KEY).append('>')
                                    .append(icon.glyph()).append("</font></italic>");
                        } else {
                            out.append("<italic:false><white><font:").append(FONT_KEY).append('>')
                                    .append(icon.glyph()).append("</font></white></italic>");
                        }
                    } else {
                        out.append(icon.fallback());
                    }
                    i = next;
                    continue;
                }
            }
            out.appendCodePoint(codePoint);
            i += charCount;
        }
        return out.toString();
    }

    /**
     * Converts plain text containing Unicode emojis into safe fallback text for console logs,
     * Bedrock forms, or legacy clients without custom fonts.
     */
    public static String toFallbackText(String plainText) {
        if (plainText == null || plainText.isEmpty()) return "";
        StringBuilder out = new StringBuilder(plainText.length());
        int len = plainText.length();
        int i = 0;
        while (i < len) {
            int codePoint = plainText.codePointAt(i);
            int charCount = Character.charCount(codePoint);
            IconDef icon = BY_CODEPOINT.get(codePoint);
            if (icon != null) {
                int next = i + charCount;
                if (next < len && plainText.charAt(next) == '\uFE0F') {
                    next++;
                }
                out.append(icon.fallback());
                i = next;
            } else {
                out.appendCodePoint(codePoint);
                i += charCount;
            }
        }
        return out.toString();
    }

    /**
     * Expands parsed {@link MiniMessageParser.Span} lists so any emoji/symbol inside default-font
     * text becomes either a crisp {@code gamecraft:icons} span or a safe fallback text segment.
     */
    public static List<MiniMessageParser.Span> expandSpans(List<MiniMessageParser.Span> spans, boolean useCustomIcons) {
        if (spans == null || spans.isEmpty()) return List.of();
        List<MiniMessageParser.Span> out = new ArrayList<>(spans.size() + 4);
        StringBuilder buf = new StringBuilder();
        for (MiniMessageParser.Span span : spans) {
            if (span.font() != null && !span.font().isBlank()) {
                out.add(span);
                continue;
            }
            String text = span.text();
            int len = text.length();
            int i = 0;
            buf.setLength(0);
            while (i < len) {
                int codePoint = text.codePointAt(i);
                int charCount = Character.charCount(codePoint);
                IconDef icon = BY_CODEPOINT.get(codePoint);
                if (icon != null) {
                    int next = i + charCount;
                    if (next < len && text.charAt(next) == '\uFE0F') {
                        next++;
                    }
                    if (useCustomIcons) {
                        if (!buf.isEmpty()) {
                            out.add(new MiniMessageParser.Span(buf.toString(), span.rgb(), span.bold(), span.italic(), null));
                            buf.setLength(0);
                        }
                        int rgb = icon.tintable() ? span.rgb() : 0xFFFFFF;
                        out.add(new MiniMessageParser.Span(String.valueOf(icon.glyph()), rgb, false, false, FONT_KEY));
                    } else {
                        buf.append(icon.fallback());
                    }
                    i = next;
                } else {
                    buf.appendCodePoint(codePoint);
                    i += charCount;
                }
            }
            if (!buf.isEmpty()) {
                out.add(new MiniMessageParser.Span(buf.toString(), span.rgb(), span.bold(), span.italic(), null));
            }
        }
        return out;
    }

    private static int findTagClose(String input, int start) {
        char quote = 0;
        for (int i = start; i < input.length(); i++) {
            char c = input.charAt(i);
            if (quote != 0) {
                if (c == '\\' && i + 1 < input.length()) {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '>') {
                return i;
            } else if (c == '<') {
                return -1;
            }
        }
        return -1;
    }
}
