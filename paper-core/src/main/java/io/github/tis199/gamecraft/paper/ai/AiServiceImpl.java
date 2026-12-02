package io.github.tis199.gamecraft.paper.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.tis199.gamecraft.api.AiRequest;
import io.github.tis199.gamecraft.api.AiResponse;
import io.github.tis199.gamecraft.api.AiService;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;

/** Generic asynchronous text-generation adapters for configured AI providers. */
public final class AiServiceImpl implements AiService, AutoCloseable {
    private static final Map<String, String> OPENAI_COMPATIBLE_ENDPOINTS = Map.of(
            "openai", "https://api.openai.com/v1/chat/completions",
            "groq", "https://api.groq.com/openai/v1/chat/completions",
            "xai", "https://api.x.ai/v1/chat/completions",
            "openrouter", "https://openrouter.ai/api/v1/chat/completions");

    private final JavaPlugin plugin;
    private final Executor executor;
    private final HttpClient httpClient;

    public AiServiceImpl(JavaPlugin plugin, Executor executor) {
        this.plugin = plugin;
        this.executor = executor;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public boolean isEnabled() {
        return plugin.getConfig().getBoolean("ai.enabled", false) && apiKey() != null;
    }

    @Override
    public CompletionStage<AiResponse> generate(AiRequest request) {
        return CompletableFuture.supplyAsync(() -> {
            if (!plugin.getConfig().getBoolean("ai.enabled", false)) {
                throw new IllegalStateException("AI is disabled in GameCraft config.yml");
            }
            String provider = plugin.getConfig().getString("ai.provider", "gemini").toLowerCase(Locale.ROOT);
            String key = apiKey(provider);
            if (key == null) {
                throw new IllegalStateException("No API key configured for AI provider " + provider);
            }
            String model = plugin.getConfig().getString("ai.providers." + provider + ".model", "");
            if (model.isBlank()) {
                throw new IllegalStateException("No model configured for AI provider " + provider);
            }
            int timeoutSeconds = Math.max(5, plugin.getConfig().getInt("ai.timeout-seconds", 45));
            try {
                HttpRequest httpRequest = switch (provider) {
                    case "gemini" -> geminiRequest(key, model, request, timeoutSeconds);
                    case "anthropic" -> anthropicRequest(key, model, request, timeoutSeconds);
                    case "openai", "groq", "xai", "openrouter" -> openAiRequest(
                            provider, key, model, request, timeoutSeconds);
                    default -> throw new IllegalArgumentException("Unsupported AI provider: " + provider);
                };
                HttpResponse<String> response = httpClient.send(httpRequest,
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    throw new IllegalStateException("AI provider " + provider + " returned HTTP "
                            + response.statusCode() + ": " + trim(response.body(), 500));
                }
                return new AiResponse(provider, model, parseText(provider, response.body()));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("AI request was interrupted", exception);
            } catch (IOException exception) {
                throw new IllegalStateException("AI request failed: " + exception.getMessage(), exception);
            }
        }, executor);
    }

    private HttpRequest geminiRequest(String key, String model, AiRequest request, int timeout) {
        JsonObject body = new JsonObject();
        JsonObject systemInstruction = new JsonObject();
        JsonArray systemParts = new JsonArray();
        JsonObject systemPart = new JsonObject();
        systemPart.addProperty("text", request.systemPrompt());
        systemParts.add(systemPart);
        systemInstruction.add("parts", systemParts);
        body.add("systemInstruction", systemInstruction);

        JsonArray contents = new JsonArray();
        JsonObject content = new JsonObject();
        content.addProperty("role", "user");
        JsonArray parts = new JsonArray();
        JsonObject part = new JsonObject();
        part.addProperty("text", request.prompt());
        parts.add(part);
        content.add("parts", parts);
        contents.add(content);
        body.add("contents", contents);

        JsonObject generation = new JsonObject();
        generation.addProperty("temperature", request.temperature());
        generation.addProperty("maxOutputTokens", request.maxOutputTokens());
        body.add("generationConfig", generation);

        String safeModel = URLEncoder.encode(model.trim(), StandardCharsets.UTF_8);
        URI uri = URI.create("https://generativelanguage.googleapis.com/v1beta/models/"
                + safeModel + ":generateContent");
        return jsonRequest(uri, body, timeout)
                .header("x-goog-api-key", key)
                .build();
    }

    private HttpRequest anthropicRequest(String key, String model, AiRequest request, int timeout) {
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("max_tokens", request.maxOutputTokens());
        // Anthropic API rejects temperature > 1.0
        body.addProperty("temperature", Math.max(0.0, Math.min(1.0, request.temperature())));
        body.addProperty("system", request.systemPrompt());
        JsonArray messages = new JsonArray();
        JsonObject message = new JsonObject();
        message.addProperty("role", "user");
        message.addProperty("content", request.prompt());
        messages.add(message);
        body.add("messages", messages);
        return jsonRequest(URI.create("https://api.anthropic.com/v1/messages"), body, timeout)
                .header("x-api-key", key)
                .header("anthropic-version", "2023-06-01")
                .build();
    }

    private HttpRequest openAiRequest(String provider, String key, String model,
                                     AiRequest request, int timeout) {
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("temperature", request.temperature());
        body.addProperty("max_tokens", request.maxOutputTokens());
        JsonArray messages = new JsonArray();
        messages.add(chatMessage("system", request.systemPrompt()));
        messages.add(chatMessage("user", request.prompt()));
        body.add("messages", messages);
        return jsonRequest(URI.create(OPENAI_COMPATIBLE_ENDPOINTS.get(provider)), body, timeout)
                .header("Authorization", "Bearer " + key)
                .build();
    }

    private HttpRequest.Builder jsonRequest(URI uri, JsonObject body, int timeout) {
        return HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(timeout))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8));
    }

    private static JsonObject chatMessage(String role, String text) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", text);
        return message;
    }

    private String apiKey() {
        String provider = plugin.getConfig().getString("ai.provider", "gemini").toLowerCase(Locale.ROOT);
        return apiKey(provider);
    }

    private String apiKey(String provider) {
        String path = "ai.providers." + provider;
        String configured = plugin.getConfig().getString(path + ".api-key", "").trim();
        if (!configured.isEmpty()) return configured;
        String envName = plugin.getConfig().getString(path + ".api-key-env", "").trim();
        if (envName.isEmpty()) return null;
        String fromEnvironment = System.getenv(envName);
        return fromEnvironment == null || fromEnvironment.isBlank() ? null : fromEnvironment;
    }

    private static String parseText(String provider, String json) {
        JsonElement parsed = JsonParser.parseString(json);
        if (!parsed.isJsonObject()) {
            throw new IllegalStateException("AI provider " + provider + " returned a non-object JSON payload");
        }
        JsonObject root = parsed.getAsJsonObject();
        String text = switch (provider) {
            case "gemini" -> extractGeminiText(root);
            case "anthropic" -> extractAnthropicText(root);
            default -> extractOpenAiText(root);
        };
        if (text == null || text.isBlank()) {
            throw new IllegalStateException("AI provider " + provider + " returned an empty or filtered response");
        }
        return text;
    }

    private static String extractGeminiText(JsonObject root) {
        JsonArray candidates = root.has("candidates") && root.get("candidates").isJsonArray()
                ? root.getAsJsonArray("candidates") : null;
        if (candidates == null || candidates.isEmpty()) return null;
        JsonObject first = candidates.get(0).isJsonObject() ? candidates.get(0).getAsJsonObject() : null;
        JsonObject content = first != null && first.has("content") && first.get("content").isJsonObject()
                ? first.getAsJsonObject("content") : null;
        JsonArray parts = content != null && content.has("parts") && content.get("parts").isJsonArray()
                ? content.getAsJsonArray("parts") : null;
        if (parts == null) return null;
        StringBuilder sb = new StringBuilder();
        for (JsonElement elem : parts) {
            if (elem.isJsonObject()) {
                JsonElement t = elem.getAsJsonObject().get("text");
                if (t != null && t.isJsonPrimitive()) sb.append(t.getAsString());
            }
        }
        return sb.toString();
    }

    private static String extractAnthropicText(JsonObject root) {
        JsonArray content = root.has("content") && root.get("content").isJsonArray()
                ? root.getAsJsonArray("content") : null;
        if (content == null) return null;
        StringBuilder combined = new StringBuilder();
        String fallback = null;
        for (JsonElement elem : content) {
            if (!elem.isJsonObject()) continue;
            JsonObject block = elem.getAsJsonObject();
            JsonElement textElem = block.get("text");
            if (textElem == null || !textElem.isJsonPrimitive()) continue;
            JsonElement typeElem = block.get("type");
            if (typeElem != null && typeElem.isJsonPrimitive() && "text".equals(typeElem.getAsString())) {
                combined.append(textElem.getAsString());
            } else if (fallback == null) {
                fallback = textElem.getAsString();
            }
        }
        return !combined.isEmpty() ? combined.toString() : fallback;
    }

    private static String extractOpenAiText(JsonObject root) {
        JsonArray choices = root.has("choices") && root.get("choices").isJsonArray()
                ? root.getAsJsonArray("choices") : null;
        if (choices == null || choices.isEmpty()) return null;
        JsonObject first = choices.get(0).isJsonObject() ? choices.get(0).getAsJsonObject() : null;
        JsonObject message = first != null && first.has("message") && first.get("message").isJsonObject()
                ? first.getAsJsonObject("message") : null;
        JsonElement content = message != null ? message.get("content") : null;
        return content != null && content.isJsonPrimitive() ? content.getAsString() : null;
    }

    private static String trim(String text, int maxLength) {
        if (text == null || text.length() <= maxLength) return text;
        return text.substring(0, maxLength) + "…";
    }

    @Override
    public void close() {
        try {
            httpClient.close();
        } catch (RuntimeException ignored) { }
    }
}
