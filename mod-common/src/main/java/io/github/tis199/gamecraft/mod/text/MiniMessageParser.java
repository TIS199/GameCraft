package io.github.tis199.gamecraft.mod.text;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lightweight zero-dependency MiniMessage parser for Fabric &amp; NeoForge servers.
 * Supports named colors, 24-bit hex tags ({@code <#RRGGBB>}), {@code <gradient:#A:#B>},
 * {@code <font:ns:key>}, {@code <bold>}, {@code <italic>}, closing tags, and escaped {@code \<} characters.
 */
public final class MiniMessageParser {
    public record Span(String text, int rgb, boolean bold, boolean italic, String font) {
        public Span(String text, int rgb, boolean bold, boolean italic) {
            this(text, rgb, bold, italic, null);
        }
    }

    private record StyleFrame(String tag, int rgb, boolean bold, boolean italic, int gradStart, int gradEnd, String font) { }

    private static final Map<String, Integer> NAMED_COLORS = Map.ofEntries(
            Map.entry("black", 0x000000),
            Map.entry("dark_blue", 0x0000AA),
            Map.entry("dark_green", 0x00AA00),
            Map.entry("dark_aqua", 0x00AAAA),
            Map.entry("dark_red", 0xAA0000),
            Map.entry("dark_purple", 0xAA00AA),
            Map.entry("gold", 0xFFAA00),
            Map.entry("gray", 0xAAAAAA),
            Map.entry("grey", 0xAAAAAA),
            Map.entry("dark_gray", 0x555555),
            Map.entry("dark_grey", 0x555555),
            Map.entry("blue", 0x5555FF),
            Map.entry("green", 0x55FF55),
            Map.entry("aqua", 0x55FFFF),
            Map.entry("red", 0xFF5555),
            Map.entry("light_purple", 0xFF55FF),
            Map.entry("yellow", 0xFFFF55),
            Map.entry("white", 0xFFFFFF)
    );

    private MiniMessageParser() { }

    public static String escape(String text) {
        if (text == null || text.isEmpty()) return "";
        return text.replace("\\", "\\\\").replace("<", "\\<");
    }

    public static String plainText(String miniMessage) {
        if (miniMessage == null || miniMessage.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(miniMessage.length());
        for (Span span : parse(miniMessage)) {
            sb.append(span.text());
        }
        return sb.toString();
    }

    public static List<Span> parse(String input) {
        return parse(input, false);
    }

    public static List<Span> parse(String input, boolean useCustomIcons) {
        if (input == null || input.isEmpty()) return List.of();
        List<Span> out = new ArrayList<>();
        Deque<StyleFrame> stack = new ArrayDeque<>();
        stack.push(new StyleFrame("root", -1, false, false, -1, -1, null));

        StringBuilder buf = new StringBuilder();
        int i = 0;
        int len = input.length();
        while (i < len) {
            char c = input.charAt(i);
            if (c == '\\' && i + 1 < len && (input.charAt(i + 1) == '<' || input.charAt(i + 1) == '\\')) {
                buf.append(input.charAt(i + 1));
                i += 2;
                continue;
            }
            if (c == '<') {
                int close = input.indexOf('>', i + 1);
                if (close > i + 1) {
                    String rawTag = input.substring(i + 1, close).trim();
                    if (isRecognizedTag(rawTag)) {
                        String lowerTag = rawTag.toLowerCase(Locale.ROOT);
                        if (lowerTag.equals("newline") || lowerTag.equals("br")) {
                            buf.append('\n');
                        } else {
                            flush(out, buf, stack.peek());
                            applyTag(stack, rawTag);
                        }
                        i = close + 1;
                        continue;
                    }
                }
            }
            buf.append(c);
            i++;
        }
        flush(out, buf, stack.peek());
        return useCustomIcons ? GameCraftIcons.expandSpans(out, true) : out;
    }

    /** Parses MiniMessage and normalizes emojis either into {@code gamecraft:icons} glyphs or safe fallbacks. */
    public static List<Span> parseForDisplay(String input, boolean useCustomIcons) {
        return GameCraftIcons.expandSpans(parse(input, false), useCustomIcons);
    }

    private static boolean isRecognizedTag(String rawTag) {
        if (rawTag.isEmpty()) return false;
        if (rawTag.startsWith("/")) {
            String closing = rawTag.substring(1).toLowerCase(Locale.ROOT);
            return closing.equals("bold") || closing.equals("b") || closing.equals("italic") || closing.equals("i")
                    || closing.equals("gradient") || closing.equals("font") || closing.equals("reset")
                    || closing.startsWith("#") || NAMED_COLORS.containsKey(closing);
        }
        String lower = rawTag.toLowerCase(Locale.ROOT);
        if (lower.equals("bold") || lower.equals("b") || lower.equals("bold:false") || lower.equals("!bold")
                || lower.equals("italic") || lower.equals("i") || lower.equals("italic:false") || lower.equals("!italic")
                || lower.equals("reset") || lower.equals("newline") || lower.equals("br")) {
            return true;
        }
        if (lower.startsWith("gradient:") || lower.startsWith("font:")) return true;
        if (lower.startsWith("#") && lower.length() == 7 && parseHex(lower) >= 0) return true;
        return NAMED_COLORS.containsKey(lower);
    }

    private static void applyTag(Deque<StyleFrame> stack, String rawTag) {
        StyleFrame cur = stack.peek();
        String lower = rawTag.toLowerCase(Locale.ROOT);
        if (lower.equals("reset")) {
            stack.clear();
            stack.push(new StyleFrame("root", -1, false, false, -1, -1, null));
            return;
        }
        if (lower.equals("newline") || lower.equals("br")) {
            return;
        }
        if (lower.startsWith("/")) {
            if (stack.size() > 1) stack.pop();
            return;
        }
        if (lower.equals("bold") || lower.equals("b")) {
            stack.push(new StyleFrame("bold", cur.rgb(), true, cur.italic(), cur.gradStart(), cur.gradEnd(), cur.font()));
        } else if (lower.equals("bold:false") || lower.equals("!bold")) {
            stack.push(new StyleFrame("bold", cur.rgb(), false, cur.italic(), cur.gradStart(), cur.gradEnd(), cur.font()));
        } else if (lower.equals("italic") || lower.equals("i")) {
            stack.push(new StyleFrame("italic", cur.rgb(), cur.bold(), true, cur.gradStart(), cur.gradEnd(), cur.font()));
        } else if (lower.equals("italic:false") || lower.equals("!italic")) {
            stack.push(new StyleFrame("italic", cur.rgb(), cur.bold(), false, cur.gradStart(), cur.gradEnd(), cur.font()));
        } else if (lower.startsWith("font:")) {
            String fontKey = rawTag.substring("font:".length()).trim();
            stack.push(new StyleFrame("font", cur.rgb(), cur.bold(), cur.italic(), cur.gradStart(), cur.gradEnd(),
                    fontKey.isEmpty() ? cur.font() : fontKey));
        } else if (lower.startsWith("gradient:")) {
            String[] parts = lower.substring("gradient:".length()).split(":");
            int c1 = parts.length >= 1 ? parseColorToken(parts[0]) : 0xFFB703;
            int c2 = parts.length >= 2 ? parseColorToken(parts[parts.length - 1]) : 0xFB8500;
            stack.push(new StyleFrame("gradient", c1 >= 0 ? c1 : 0xFFB703, cur.bold(), cur.italic(),
                    c1 >= 0 ? c1 : 0xFFB703, c2 >= 0 ? c2 : 0xFB8500, cur.font()));
        } else {
            int color = parseColorToken(lower);
            if (color >= 0) {
                stack.push(new StyleFrame(lower, color, cur.bold(), cur.italic(), -1, -1, cur.font()));
            }
        }
    }

    private static void flush(List<Span> out, StringBuilder buf, StyleFrame style) {
        if (buf.isEmpty()) return;
        String text = buf.toString();
        buf.setLength(0);
        if (style.gradStart() >= 0 && style.gradEnd() >= 0) {
            int[] codePoints = text.codePoints().toArray();
            if (codePoints.length > 1) {
                int r1 = (style.gradStart() >> 16) & 0xFF;
                int g1 = (style.gradStart() >> 8) & 0xFF;
                int b1 = style.gradStart() & 0xFF;
                int r2 = (style.gradEnd() >> 16) & 0xFF;
                int g2 = (style.gradEnd() >> 8) & 0xFF;
                int b2 = style.gradEnd() & 0xFF;
                int n = codePoints.length;
                for (int i = 0; i < n; i++) {
                    float t = (float) i / (n - 1);
                    int r = Math.round(r1 + (r2 - r1) * t);
                    int g = Math.round(g1 + (g2 - g1) * t);
                    int b = Math.round(b1 + (b2 - b1) * t);
                    out.add(new Span(Character.toString(codePoints[i]), (r << 16) | (g << 8) | b, style.bold(), style.italic(), style.font()));
                }
                return;
            }
        }
        out.add(new Span(text, style.rgb(), style.bold(), style.italic(), style.font()));
    }

    private static int parseColorToken(String token) {
        if (token.startsWith("#")) return parseHex(token);
        Integer named = NAMED_COLORS.get(token);
        return named != null ? named : -1;
    }

    private static int parseHex(String hex) {
        if (hex.length() != 7 || hex.charAt(0) != '#') return -1;
        try {
            return Integer.parseInt(hex.substring(1), 16) & 0xFFFFFF;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }
}
