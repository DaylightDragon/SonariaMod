package org.daylight.sonariaworld.common.core.animation;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

public final class AnimationAssets {
    private static final Gson GSON = new Gson();

    private AnimationAssets() {
    }

    public static JsonObject readJson(String classpathPath) {
        String normalized = classpathPath.startsWith("/") ? classpathPath.substring(1) : classpathPath;
        InputStream stream = AnimationAssets.class.getClassLoader().getResourceAsStream(normalized);
        if (stream == null) {
            throw new IllegalStateException("Resource not found on classpath: " + normalized);
        }
        try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return GSON.fromJson(reader, JsonObject.class);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read resource: " + normalized, e);
        }
    }

    public static GeoModel loadModel(String classpathPath) {
        return GeoModel.parse(classpathPath, readJson(classpathPath));
    }

    public static java.util.Map<String, AnimationClip> loadAnimations(String classpathPath) {
        return AnimationLoader.parse(readJson(classpathPath));
    }
}
