package io.github.tis199.gamecraft.neoforge.client.model;

import com.google.gson.JsonObject;

import java.util.UUID;

public record FurnitureState(UUID id, String type, String game, String world,
                             double x, double y, double z, int width, int depth, float yaw, String model) {
    public static FurnitureState parse(JsonObject item) {
        float parsedYaw = item.has("yaw") && !item.get("yaw").isJsonNull() ? item.get("yaw").getAsFloat() : 180.0f;
        String parsedModel = item.has("model") && !item.get("model").isJsonNull() ? item.get("model").getAsString() : "";
        return new FurnitureState(UUID.fromString(item.get("id").getAsString()),
                item.get("type").getAsString(), item.get("game").getAsString(),
                item.get("world").getAsString(), item.get("x").getAsDouble(),
                item.get("y").getAsDouble(), item.get("z").getAsDouble(),
                item.get("width").getAsInt(), item.get("depth").getAsInt(), parsedYaw, parsedModel);
    }
}
