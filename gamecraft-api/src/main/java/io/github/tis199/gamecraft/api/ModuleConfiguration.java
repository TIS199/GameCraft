package io.github.tis199.gamecraft.api;

import java.util.List;
import java.util.Optional;

/** Read-only view of a module's generated and owner-editable YAML settings. */
public interface ModuleConfiguration {
    Optional<String> getString(String path);

    boolean getBoolean(String path, boolean defaultValue);

    int getInt(String path, int defaultValue);

    default long getLong(String path, long defaultValue) {
        return getString(path).map(v -> {
            try {
                return Long.parseLong(v.trim());
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }).orElse(defaultValue);
    }

    default double getDouble(String path, double defaultValue) {
        return getString(path).map(v -> {
            try {
                double parsed = Double.parseDouble(v.trim());
                return Double.isFinite(parsed) ? parsed : defaultValue;
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }).orElse(defaultValue);
    }

    List<String> getStringList(String path);
}
