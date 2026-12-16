package com.tobyjow.projections;

import com.google.gson.JsonObject;
import com.intellij.openapi.progress.ProgressIndicator;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

final class GraphDocuments {
    private GraphDocuments() {}

    static Path render(Path directory, JsonObject oldModel, JsonObject newModel, String id,
                       String title, String rendererId, ProgressIndicator indicator) throws Exception {
        Path log = directory.resolve("cli.log");
        Path renderer = Files.createDirectory(directory.resolve("renderer"));
        Path definition = Files.createDirectories(renderer.resolve(".projections").resolve(id));
        var config = new JsonObject();
        config.addProperty("id", id);
        config.addProperty("title", title);
        config.addProperty("extractor", "openrewrite-data-tables");
        config.addProperty("renderer", rendererId);
        Files.writeString(definition.resolve("projection.json"), config.toString());
        Path beforeJson = renderer.resolve("before.json");
        Path afterJson = renderer.resolve("after.json");
        Files.writeString(beforeJson, oldModel.toString());
        Files.writeString(afterJson, newModel.toString());
        Path gitDir = renderer.resolve(".git");
        var git = List.of("/usr/bin/git", "--git-dir=" + gitDir, "--work-tree=" + renderer);
        Map<String, String> isolatedGit = Map.of(
                "GIT_CONFIG_NOSYSTEM", "1", "GIT_CONFIG_GLOBAL", "/dev/null",
                "GIT_INDEX_FILE", gitDir.resolve("index").toString(),
                "GIT_OBJECT_DIRECTORY", gitDir.resolve("objects").toString());
        var init = new java.util.ArrayList<>(git);
        init.addAll(List.of("init", "-q", "--template="));
        ProjectionCli.run(renderer, init, log, indicator, isolatedGit);
        var commit = new java.util.ArrayList<>(git);
        commit.addAll(List.of("-c", "user.name=Projections", "-c", "user.email=local@example.invalid",
                "-c", "commit.gpgsign=false", "-c", "core.hooksPath=/dev/null",
                "commit", "--allow-empty", "-qm", "Renderer workspace"));
        ProjectionCli.run(renderer, commit, log, indicator, isolatedGit);
        Path html = directory.resolve("comparison.html");
        ProjectionCli.run(renderer, List.of(ProjectionCli.bundledBinary().toString(), "compare",
                "-p", id, "--before-extraction", beforeJson.toString(), "--after-extraction",
                afterJson.toString(), "--html", html.toString()), log, indicator, isolatedGit);
        if (!Files.isRegularFile(html)) throw new IOException("The dependency graph was not rendered.");
        return html;
    }

}
