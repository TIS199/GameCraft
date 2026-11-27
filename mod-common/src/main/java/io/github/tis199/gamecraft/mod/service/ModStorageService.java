package io.github.tis199.gamecraft.mod.service;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import io.github.tis199.gamecraft.api.StorageService;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;

/** Lightweight JSON file-backed async {@link StorageService} for Fabric & NeoForge servers. */
public final class ModStorageService implements StorageService {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type MAP_TYPE = new TypeToken<Map<String, String>>() { }.getType();

    private final Path storageDir;
    private final ExecutorService io;
    private final Map<String, Map<String, String>> cache = new ConcurrentHashMap<>();

    public ModStorageService(Path configDir, ExecutorService io) {
        this.storageDir = configDir.resolve("storage");
        this.io = io;
    }

    @Override
    public CompletionStage<Optional<byte[]>> get(String namespace, String key) {
        return CompletableFuture.supplyAsync(() -> {
            Map<String, String> bucket = loadBucket(safe(namespace));
            String encoded = bucket.get(key);
            if (encoded == null) return Optional.empty();
            try {
                return Optional.of(Base64.getDecoder().decode(encoded));
            } catch (IllegalArgumentException ignored) {
                return Optional.of(encoded.getBytes(StandardCharsets.UTF_8));
            }
        }, io);
    }

    @Override
    public CompletionStage<Void> put(String namespace, String key, byte[] value) {
        return CompletableFuture.runAsync(() -> {
            String ns = safe(namespace);
            Map<String, String> bucket = loadBucket(ns);
            if (value == null) bucket.remove(key);
            else bucket.put(key, Base64.getEncoder().encodeToString(value));
            saveBucket(ns, bucket);
        }, io);
    }

    @Override
    public CompletionStage<Void> remove(String namespace, String key) {
        return put(namespace, key, null);
    }

    private Map<String, String> loadBucket(String ns) {
        return cache.computeIfAbsent(ns, name -> {
            Map<String, String> map = new ConcurrentHashMap<>();
            Path file = storageDir.resolve(name + ".json");
            if (Files.isRegularFile(file)) {
                try {
                    Map<String, String> parsed = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), MAP_TYPE);
                    if (parsed != null) map.putAll(parsed);
                } catch (IOException | RuntimeException ignored) { }
            }
            return map;
        });
    }

    private void saveBucket(String ns, Map<String, String> bucket) {
        try {
            Files.createDirectories(storageDir);
            Files.writeString(storageDir.resolve(ns + ".json"), GSON.toJson(bucket), StandardCharsets.UTF_8);
        } catch (IOException ignored) { }
    }

    private static String safe(String ns) {
        if (ns == null || ns.isBlank()) return "default";
        return ns.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
