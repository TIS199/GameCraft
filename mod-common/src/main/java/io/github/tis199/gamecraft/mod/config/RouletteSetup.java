package io.github.tis199.gamecraft.mod.config;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Shared launch settings for Paper and the mod server setup dialogs. */
public final class RouletteSetup {
    public static final String GAME = "roulette";
    private static final String DEFAULT = "default";
    private static final String PREFIX = "roulette-";

    public static final List<Field> FIELDS = List.of(
            new Field("rounds", "Rounds", "3", "5", "10", "15", "20"),
            new Field("bankroll", "Starting chips", "250", "500", "1000", "2500", "5000"),
            new Field("min-bet", "Minimum bet", "5", "10", "25", "50"),
            new Field("max-wager", "Maximum wager per seat per round", "50", "100", "250", "500", "1000"),
            new Field("bet-time", "Seconds to bet per seat", "10", "20", "30", "45", "60"),
            new Field("bet-types", "Allowed bets", "all", "outside", "straight"),
            new Field("bot-risk", "Bot risk", "conservative", "balanced", "bold"),
            new Field("bot-fill", "Fill open room seats with bots", "false", "true"));

    private RouletteSetup() {}

    public record Field(String id, String label, List<String> values) {
        private Field(String id, String label, String... values) {
            this(id, label, List.copyOf(Arrays.asList(values)));
        }

        public String inputId() { return "roulette_" + id.replace('-', '_'); }

        public List<String> choices() {
            if (id.equals("bot-fill")) return values;
            return java.util.stream.Stream.concat(java.util.stream.Stream.of(DEFAULT), values.stream()).toList();
        }

        public String selected(Map<String, String> settings) {
            return settings.getOrDefault(PREFIX + id, choices().getFirst());
        }

        public String display(String value) {
            return switch (value) {
                case DEFAULT -> id.equals("bot-fill") ? "Off" : "Server default";
                case "true" -> "On";
                case "false" -> "Off";
                case "all" -> "Straight-up and outside";
                case "straight" -> "Straight-up only";
                case "outside" -> "Outside only";
                default -> Character.toUpperCase(value.charAt(0)) + value.substring(1);
            };
        }
    }

    public static Map<String, String> fromDialog(Function<String, String> valueForInput) {
        Map<String, String> settings = new LinkedHashMap<>();
        for (Field field : FIELDS) {
            String value = valueForInput.apply(field.inputId());
            if (value != null && field.values().contains(value)) settings.put(PREFIX + field.id(), value);
        }
        return Map.copyOf(settings);
    }

    public static String commandToken() {
        return " roulette:" + FIELDS.stream().map(field -> "$(" + field.inputId() + ")").collect(Collectors.joining(":"));
    }

    public static Map<String, String> fromCommandToken(String token) {
        if (token == null || !token.startsWith("roulette:")) return Map.of();
        String[] values = token.substring("roulette:".length()).split(":", -1);
        if (values.length != FIELDS.size()) return Map.of();
        Map<String, String> inputs = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i++) inputs.put(FIELDS.get(i).inputId(), values[i]);
        return fromDialog(inputs::get);
    }

    public static boolean fillsBots(String gameId, Map<String, String> properties) {
        return GAME.equals(gameId) && "true".equals(properties.get("roulette-bot-fill"));
    }

    public static String summarize(Map<String, String> settings) {
        String custom = FIELDS.stream().filter(field -> !field.id().equals("bot-fill"))
                .filter(field -> settings.containsKey(PREFIX + field.id()))
                .map(field -> field.label() + " " + field.display(settings.get(PREFIX + field.id())))
                .collect(Collectors.joining(" · "));
        return (custom.isEmpty() ? "Server defaults" : custom) + " · Bot fill "
                + (fillsBots(GAME, settings) ? "on" : "off");
    }

    public static String humanSeatOrder(List<UUID> seats) {
        return IntStream.range(0, seats.size()).filter(index -> seats.get(index) != null)
                .mapToObj(Integer::toString).collect(Collectors.joining(","));
    }
}
