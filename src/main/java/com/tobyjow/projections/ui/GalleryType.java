package com.tobyjow.projections.ui;

import com.tobyjow.projections.compare.GraphCatalog;
import com.tobyjow.projections.i18n.ProjectionMessages;
import java.util.Locale;

enum GalleryType {
    ARCHITECTURE, DATA, INFRA, POLICIES, AGENTS, PACKAGES, API, STORAGE, SERVICES, DELIVERY, CLI, REQUEST, REPOSITORY, STATISTICS;

    private String key(String field) {
        return "type." + name().toLowerCase(Locale.ROOT) + "." + field;
    }

    String title() { return ProjectionMessages.text(key("title")); }
    String stack() { return ProjectionMessages.text(key("stack")); }
    String summary() { return ProjectionMessages.text(key("summary")); }
    String generation() { return ProjectionMessages.text(key("generation")); }
    String use() { return ProjectionMessages.text(key("use")); }

    static GalleryType from(GraphCatalog.Entry entry) {
        String id = entry.id().toLowerCase(Locale.ROOT);
        String label = entry.title().toLowerCase(Locale.ROOT);
        if (id.contains("workspace")) return ARCHITECTURE;
        if (id.contains("request") && (id.contains("flow") || id.contains("path"))) return REQUEST;
        return switch (entry.renderer()) {
            case "database", "schema" -> DATA;
            case "infrastructure" -> INFRA;
            case "runtime-policy", "runtime-policies" -> POLICIES;
            case "agentic-workflows" -> AGENTS;
            case "dependencies" -> PACKAGES;
            case "api", "api-surface" -> id.contains("storage") || label.contains("storage") ? STORAGE : API;
            case "dependency-injection" -> SERVICES;
            case "github-actions" -> DELIVERY;
            case "text-diff" -> CLI;
            case "code-statistics", "metrics" -> STATISTICS;
            default -> ARCHITECTURE;
        };
    }
}
