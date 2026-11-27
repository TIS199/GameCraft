package io.github.tis199.gamecraft.mod.config;

import io.github.tis199.gamecraft.api.ModuleConfiguration;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** YAML-backed {@link ModuleConfiguration} for Fabric and NeoForge servers. */
public final class YamlModuleConfiguration implements ModuleConfiguration {
    private final Map<String, Object> root;

    public YamlModuleConfiguration(Map<String, Object> root) {
        this.root = root == null ? Map.of() : root;
    }

    @SuppressWarnings("unchecked")
    public static YamlModuleConfiguration load(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return new YamlModuleConfiguration(Map.of());
        }
        try (InputStream in = Files.newInputStream(file)) {
            Object loaded = new Yaml().load(in);
            if (loaded instanceof Map<?, ?> map) {
                return new YamlModuleConfiguration((Map<String, Object>) map);
            }
        } catch (IOException | RuntimeException ignored) { }
        return new YamlModuleConfiguration(Map.of());
    }

    public static void writeIfAbsent(Path target, String content) throws IOException {
        if (Files.isRegularFile(target)) return;
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
    }

    public static Map<String, Object> mutableMap(YamlModuleConfiguration cfg) {
        return new LinkedHashMap<>(cfg.root);
    }

    @Override
    public Optional<String> getString(String path) {
        Object val = resolve(path);
        return val == null ? Optional.empty() : Optional.of(String.valueOf(val));
    }

    @Override
    public boolean getBoolean(String path, boolean fallback) {
        Object val = resolve(path);
        if (val instanceof Boolean b) return b;
        if (val instanceof String s) return Boolean.parseBoolean(s.trim());
        return fallback;
    }

    @Override
    public int getInt(String path, int fallback) {
        Object val = resolve(path);
        if (val instanceof Number n) return n.intValue();
        if (val instanceof String s) {
            try { return Integer.parseInt(s.trim()); } catch (NumberFormatException ignored) { }
        }
        return fallback;
    }

    @Override
    public List<String> getStringList(String path) {
        Object val = resolve(path);
        if (!(val instanceof List<?> list)) return List.of();
        List<String> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item != null) result.add(String.valueOf(item));
        }
        return List.copyOf(result);
    }

    private Object resolve(String path) {
        if (path == null || path.isBlank()) return null;
        String[] parts = path.split("\\.");
        Object current = root;
        for (String part : parts) {
            if (!(current instanceof Map<?, ?> map)) return null;
            current = map.get(part);
            if (current == null) return null;
        }
        return current;
    }
}
