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
            JsonObject release = JsonParser.parseString(body).getAsJsonObject();
            if (release.get("draft").getAsBoolean() || release.get("prerelease").getAsBoolean()) return Optional.empty();
            String tag = release.get("tag_name").getAsString();
            if (!tag.startsWith("v")) return Optional.empty();
            String version = tag.substring(1);
            if (!compatible(version, current.target()) || compare(version, current.version()) <= 0) return Optional.empty();
            for (var item : release.getAsJsonArray("assets")) {
                var asset = item.getAsJsonObject();
                if (!asset.get("name").getAsString().equals(current.assetName())) continue;
                String digest = asset.get("digest").getAsString();
                if (!digest.startsWith("sha256:")) return Optional.empty();
                var candidate = new CliRelease(version, current.target(), digest.substring(7));
                return candidate.downloadUri().toString().equals(asset.get("browser_download_url").getAsString())
                        ? Optional.of(candidate) : Optional.empty();
            }
        } catch (IllegalStateException | IllegalArgumentException | NullPointerException | com.google.gson.JsonParseException invalid) {
            return Optional.empty();
        }
        return Optional.empty();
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
