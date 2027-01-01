package org.daylight.sonariaworld.common.creature.instance;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import org.daylight.sonariaworld.common.player.PlayerId;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** JSON payload codec for {@link CreatureInstance} records. */
public final class CreatureRecordCodec {
    public static final int SCHEMA_VERSION = 1;
    public static final String RECORD_TYPE = "creature_core";
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private CreatureRecordCodec() {
    }

    public static byte[] encode(CreatureInstance instance) {
        JsonObject root = new JsonObject();
        root.addProperty("schema", SCHEMA_VERSION);
        root.addProperty("id", instance.id().toString());
        root.addProperty("species", instance.species());
        root.addProperty("owner", instance.owner().value());
        root.addProperty("createdAt", instance.createdAt());
        root.addProperty("updatedAt", instance.updatedAt());
        root.addProperty("skin", instance.skin());
        root.addProperty("palette", instance.palette());
        root.addProperty("health", instance.health());
        root.addProperty("maxHealth", instance.maxHealth());
        root.addProperty("stamina", instance.stamina());
        root.addProperty("maxStamina", instance.maxStamina());
        JsonObject locations = new JsonObject();
        for (Map.Entry<String, CreatureLocation> entry : instance.locations().entrySet()) {
            CreatureLocation loc = entry.getValue();
            JsonObject locObject = new JsonObject();
            locObject.addProperty("worldKey", loc.worldKey());
            locObject.addProperty("x", loc.x());
            locObject.addProperty("y", loc.y());
            locObject.addProperty("z", loc.z());
            locObject.addProperty("yaw", loc.yaw());
            locObject.addProperty("pitch", loc.pitch());
            locations.add(entry.getKey(), locObject);
        }
        root.add("locations", locations);
        return GSON.toJson(root).getBytes(StandardCharsets.UTF_8);
    }

    public static CreatureInstance decode(byte[] payload) throws IOException {
        try {
            JsonElement parsed = JsonParser.parseString(new String(payload, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                throw new IOException("Creature payload is not a JSON object");
            }
            JsonObject root = parsed.getAsJsonObject();
            int schema = requiredInt(root, "schema");
            if (schema != SCHEMA_VERSION) {
                throw new IOException("Unsupported creature schema: " + schema);
            }
            UUID id = UUID.fromString(requiredString(root, "id"));
            String species = requiredString(root, "species");
            PlayerId owner = PlayerId.fromValue(requiredString(root, "owner"));
            long createdAt = requiredLong(root, "createdAt");
            long updatedAt = requiredLong(root, "updatedAt");
            String skin = root.has("skin") ? root.get("skin").getAsString() : "default";
            int palette = root.has("palette") ? root.get("palette").getAsInt() : 0;
            int health = requiredInt(root, "health");
            int maxHealth = requiredInt(root, "maxHealth");
            int stamina = requiredInt(root, "stamina");
            int maxStamina = requiredInt(root, "maxStamina");
            JsonObject locationObject = root.has("locations") && root.get("locations").isJsonObject()
                ? root.getAsJsonObject("locations") : new JsonObject();
            Map<String, CreatureLocation> locations = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> entry : locationObject.entrySet()) {
                if (!entry.getValue().isJsonObject()) {
                    throw new IOException("Location entry is not an object: " + entry.getKey());
                }
                JsonObject loc = entry.getValue().getAsJsonObject();
                locations.put(entry.getKey(), new CreatureLocation(
                    requiredString(loc, "worldKey"),
                    requiredDouble(loc, "x"),
                    requiredDouble(loc, "y"),
                    requiredDouble(loc, "z"),
                    (float) requiredDouble(loc, "yaw"),
                    (float) requiredDouble(loc, "pitch")
                ));
            }
            return new CreatureInstance(
                id, species, owner, createdAt, updatedAt, skin, palette,
                health, maxHealth, stamina, maxStamina, locations
            );
        } catch (JsonParseException | IllegalArgumentException | IllegalStateException e) {
            throw new IOException("Invalid creature payload: " + e.getMessage(), e);
        }
    }

    private static String requiredString(JsonObject object, String field) throws IOException {
        JsonElement element = object.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IOException("Missing string field '" + field + "'");
        }
        return element.getAsString();
    }

    private static int requiredInt(JsonObject object, String field) throws IOException {
        JsonElement element = object.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IOException("Missing numeric field '" + field + "'");
        }
        return element.getAsInt();
    }

    private static long requiredLong(JsonObject object, String field) throws IOException {
        JsonElement element = object.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IOException("Missing numeric field '" + field + "'");
        }
        return element.getAsLong();
    }

    private static double requiredDouble(JsonObject object, String field) throws IOException {
        JsonElement element = object.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw new IOException("Missing numeric field '" + field + "'");
        }
        return element.getAsDouble();
    }
}
