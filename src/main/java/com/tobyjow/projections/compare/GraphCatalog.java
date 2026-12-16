package com.tobyjow.projections.compare;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.intellij.openapi.progress.ProgressIndicator;
import com.tobyjow.projections.cli.ProcessRunner;
import com.tobyjow.projections.i18n.ProjectionMessages;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;

public final class GraphCatalog {
    public record Entry(String id, String title, String renderer, boolean requiresTrust) {}

    private GraphCatalog() {}

    static List<Entry> discover(Path cli, Path root, Path log, ProgressIndicator indicator) throws Exception {
        ProcessRunner.run(root, List.of(cli.toString(), "list", "--json"), log, indicator);
        JsonObject catalog = JsonParser.parseString(Files.readString(log)).getAsJsonObject();
        var entries = new LinkedHashMap<String, Entry>();
        for (String bucket : List.of("projections", "builtIns")) {
            var list = catalog.getAsJsonArray(bucket);
            if (list == null) continue;
            for (JsonElement item : list) {
                if (!item.isJsonObject()) continue;
                var row = item.getAsJsonObject();
                String id = text(row, "id", "");
                String renderer = text(row, "renderer", "");
                if (!id.matches("[A-Za-z0-9_.][A-Za-z0-9_.-]*") || id.equals("repository-map")
                        || renderer.equals("file-packing") || renderer.equals("treemap")) continue;
                var entry = new Entry(id, title(id, text(row, "title", id)), renderer,
                        bool(row, "requiresTrust") || bool(row, "rendererRequiresTrust"));
                entries.putIfAbsent(id, entry);
            }
        }
        return List.copyOf(entries.values());
    }

    private static String title(String id, String fallback) {
        return switch (id) {
            case "terraform-modules" -> ProjectionMessages.text("view.terraform.declarations");
            case "terraform-infrastructure" -> ProjectionMessages.text("view.terraform.plan");
            case "jpa-schema" -> ProjectionMessages.text("view.jpa");
            case "prisma-schema" -> ProjectionMessages.text("view.prisma");
            case "openapi-spec" -> ProjectionMessages.text("view.openapi");
            case "spring-di", "spring-beans" -> ProjectionMessages.text("view.spring");
            default -> fallback;
        };
    }

    private static String text(JsonObject object, String key, String fallback) {
        var value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString() : fallback;
    }

    private static boolean bool(JsonObject object, String key) {
        var value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()
                && value.getAsBoolean();
    }
}
