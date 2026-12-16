package com.tobyjow.projections.cli;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Pattern;

record CliRelease(String version, String target, String sha256) {
    static final URI LATEST = URI.create("https://api.github.com/repos/githubnext/projections/releases/latest");
    private static final String DOWNLOAD = "https://github.com/githubnext/projections/releases/download/";
    private static final Properties PINS = loadPins();
    private static final Pattern VERSION = Pattern.compile("(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})");

    CliRelease {
        if (!VERSION.matcher(version).matches() || PINS.getProperty(target + ".sha256") == null
                || !sha256.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Invalid Projections CLI release.");
        }
    }

    static CliRelease bundledPin(String target) {
        return new CliRelease(PINS.getProperty("version"), target, PINS.getProperty(target + ".sha256"));
    }

    static Optional<CliRelease> compatibleUpdate(String body, CliRelease current) {
        try {
            var document = JsonParser.parseString(body);
            if (!document.isJsonObject()) return Optional.empty();
            var release = document.getAsJsonObject();
            if (!isFalse(release, "draft") || !isFalse(release, "prerelease")) return Optional.empty();
            String tag = string(release, "tag_name");
            if (tag == null || !tag.startsWith("v")) return Optional.empty();
            String version = tag.substring(1);
            if (!compatible(version, current.target()) || compare(version, current.version()) <= 0) return Optional.empty();
            var assets = release.get("assets");
            if (assets == null || !assets.isJsonArray()) return Optional.empty();
            for (var item : assets.getAsJsonArray()) {
                if (!item.isJsonObject()) continue;
                var asset = item.getAsJsonObject();
                if (!current.assetName().equals(string(asset, "name"))) continue;
                String digest = string(asset, "digest");
                if (digest == null || !digest.startsWith("sha256:")) return Optional.empty();
                var candidate = new CliRelease(version, current.target(), digest.substring(7));
                return candidate.downloadUri().toString().equals(string(asset, "browser_download_url"))
                        ? Optional.of(candidate) : Optional.empty();
            }
        } catch (IllegalArgumentException | com.google.gson.JsonParseException invalid) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    private static boolean isFalse(JsonObject object, String field) {
        var scalar = object.get(field);
        return scalar != null && scalar.isJsonPrimitive() && scalar.getAsJsonPrimitive().isBoolean()
                && !scalar.getAsBoolean();
    }

    private static String string(JsonObject object, String field) {
        var scalar = object.get(field);
        return scalar != null && scalar.isJsonPrimitive() && scalar.getAsJsonPrimitive().isString()
                ? scalar.getAsString() : null;
    }

    static boolean compatible(String version, String target) {
        if (!VERSION.matcher(version).matches()) return false;
        String minimum = bundledPin(target).version();
        return version.substring(0, version.lastIndexOf('.')).equals(minimum.substring(0, minimum.lastIndexOf('.')))
                && compare(version, minimum) >= 0;
    }

    private static int compare(String a, String b) {
        String[] left = a.split("\\."), right = b.split("\\.");
        for (int i = 0; i < left.length; i++) {
            int order = Integer.compare(Integer.parseInt(left[i]), Integer.parseInt(right[i]));
            if (order != 0) return order;
        }
        return 0;
    }

    String assetName() { return "gh-projections-" + target + suffix(); }
    String executable() { return "projections" + suffix(); }
    URI downloadUri() { return URI.create(DOWNLOAD + "v" + version + "/" + assetName()); }
    private String suffix() { return target.startsWith("windows-") ? ".exe" : ""; }

    private static Properties loadPins() {
        var pins = new Properties();
        try (var resource = CliRelease.class.getResourceAsStream("/projection-cli.properties")) {
            if (resource == null) throw new IOException("Missing CLI release manifest.");
            pins.load(resource);
            return pins;
        } catch (IOException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }
}
