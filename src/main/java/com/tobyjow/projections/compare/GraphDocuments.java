package com.tobyjow.projections.compare;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.intellij.openapi.progress.ProgressIndicator;
import com.tobyjow.projections.cli.ProcessRunner;
import com.tobyjow.projections.cli.ProjectionCli;
import com.tobyjow.projections.git.GitSources;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

final class GraphDocuments {
    private GraphDocuments() {}

    static JsonObject graph(JsonArray entities, JsonArray relationships) {
        var result = new JsonObject();
        result.addProperty("protocolVersion", 0);
        result.addProperty("schema", "graph/v0");
        result.add("entities", entities);
        result.add("relationships", relationships);
        return result;
    }

    static Path render(Path directory, JsonObject oldModel, JsonObject newModel, String id,
                       String title, String rendererId, ProgressIndicator indicator) throws Exception {
        return render(ProjectionCli.binary(indicator), directory, oldModel, newModel, id, title, rendererId, indicator, Duration.ZERO);
    }

    static Path render(Path cli, Path directory, JsonObject oldModel, JsonObject newModel, String id,
                       String title, String rendererId, ProgressIndicator indicator, Duration timeout) throws Exception {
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
        var git = List.of("--git-dir=" + gitDir, "--work-tree=" + renderer);
        Path emptyConfig = Files.createFile(directory.resolve("empty.gitconfig"));
        Path emptyHooks = Files.createDirectory(directory.resolve("empty-hooks"));
        Map<String, String> isolatedGit = Map.of(
                "GIT_CONFIG_NOSYSTEM", "1", "GIT_CONFIG_GLOBAL", emptyConfig.toString(),
                "GIT_INDEX_FILE", gitDir.resolve("index").toString(),
                "GIT_OBJECT_DIRECTORY", gitDir.resolve("objects").toString());
        var init = new java.util.ArrayList<>(git);
        init.addAll(List.of("init", "-q", "--template="));
        GitSources.run(renderer, init, log, indicator, isolatedGit, timeout);
        var commit = new java.util.ArrayList<>(git);
        commit.addAll(List.of("-c", "user.name=Projections", "-c", "user.email=local@example.invalid",
                "-c", "commit.gpgsign=false", "-c", "core.hooksPath=" + emptyHooks,
                "commit", "--allow-empty", "-qm", "Renderer workspace"));
        GitSources.run(renderer, commit, log, indicator, isolatedGit, timeout);
        Path html = directory.resolve("comparison.html");
        ProcessRunner.run(renderer, List.of(cli.toString(), "compare",
                "-p", id, "--before-extraction", beforeJson.toString(), "--after-extraction",
                afterJson.toString(), "--html", html.toString()), log, indicator, isolatedGit, timeout);
        if (!Files.isRegularFile(html)) throw new IOException("The dependency graph was not rendered.");
        return html;
    }

}
