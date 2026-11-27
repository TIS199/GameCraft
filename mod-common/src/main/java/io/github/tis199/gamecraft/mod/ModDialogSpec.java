package io.github.tis199.gamecraft.mod;

import java.util.List;

/**
 * Loader-neutral description of a native Minecraft 1.21.11+ / 26.x Dialog screen.
 * Translated into {@code net.minecraft.server.dialog.*} (26.x / NeoForge) or
 * {@code net.minecraft.dialog.*} (Fabric 1.21.11 Yarn) by each loader adapter.
 */
public sealed interface ModDialogSpec permits ModDialogSpec.MultiAction, ModDialogSpec.Confirmation, ModDialogSpec.Notice {
    String titleMini();
    List<String> bodyMini();
    List<InputSpec> inputs();

    record ButtonSpec(String labelMini, String tooltipMini, int width, String command, boolean isTemplate, boolean isUrl) {
        public ButtonSpec(String labelMini, String tooltipMini, int width, String command, boolean isTemplate) {
            this(labelMini, tooltipMini, width, command, isTemplate, false);
        }

        public static ButtonSpec runCommand(String labelMini, String tooltipMini, int width, String command) {
            return new ButtonSpec(labelMini, tooltipMini, width, command, false, false);
        }

        public static ButtonSpec commandTemplate(String labelMini, String tooltipMini, int width, String template) {
            return new ButtonSpec(labelMini, tooltipMini, width, template, true, false);
        }

        public static ButtonSpec openUrl(String labelMini, String tooltipMini, int width, String url) {
            return new ButtonSpec(labelMini, tooltipMini, width, url, false, true);
        }

        public static ButtonSpec close(String labelMini, int width) {
            return new ButtonSpec(labelMini, "", width, "", false, false);
        }
    }

    sealed interface InputSpec permits SingleOption, NumberRange, BoolToggle, TextInput {
        String key();
        String labelMini();
    }

    record OptionEntry(String id, String displayMini, boolean initial) { }

    record SingleOption(String key, String labelMini, int width, List<OptionEntry> entries) implements InputSpec { }

    record NumberRange(String key, String labelMini, int width, float min, float max, float step, float initial) implements InputSpec { }

    record BoolToggle(String key, String labelMini, boolean initial, String onTrue, String onFalse) implements InputSpec { }

    record TextInput(String key, String labelMini, int width, String initial) implements InputSpec { }

    record MultiAction(String titleMini, List<String> bodyMini, List<InputSpec> inputs,
                       List<ButtonSpec> actions, ButtonSpec exitAction, int columns) implements ModDialogSpec { }

    record Confirmation(String titleMini, List<String> bodyMini, List<InputSpec> inputs,
                        ButtonSpec yesButton, ButtonSpec noButton) implements ModDialogSpec { }

    record Notice(String titleMini, List<String> bodyMini, List<InputSpec> inputs,
                  ButtonSpec actionButton) implements ModDialogSpec { }
}
