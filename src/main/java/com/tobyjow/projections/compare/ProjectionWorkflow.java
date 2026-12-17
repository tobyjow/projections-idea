package com.tobyjow.projections.compare;

import com.intellij.openapi.progress.ProgressIndicator;
import com.tobyjow.projections.cli.ProcessRunner;
import com.tobyjow.projections.cli.ProjectionCli;
import com.tobyjow.projections.git.GitSources;
import com.tobyjow.projections.git.Revision;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class ProjectionWorkflow {
    public record History(List<Revision> items, boolean javaSources, boolean mavenSources) {}

    private ProjectionWorkflow() {}

    public static boolean checkCliUpdate(Path directory, java.util.function.Predicate<String> viewerCompatible,
                                         ProgressIndicator indicator) {
        return ProjectionCli.checkForUpdate(indicator, (candidate, version) -> {
            Path log = directory.resolve("version.log");
            ProcessRunner.run(directory, List.of(candidate.toString(), "--version"), log, indicator, Map.of(), Duration.ofSeconds(10));
            if (!Files.readString(log).strip().equals("projections " + version)) {
                throw new IOException("The downloaded Projections CLI reported an unexpected version.");
            }
            Path fixture = Files.createDirectory(directory.resolve("cli-compatibility"));
            var before = com.google.gson.JsonParser.parseString(
                    "{\"protocolVersion\":0,\"schema\":\"graph/v0\",\"entities\":[],\"relationships\":[]}").getAsJsonObject();
            var after = com.google.gson.JsonParser.parseString(
                    "{\"protocolVersion\":0,\"schema\":\"graph/v0\",\"entities\":[{\"id\":\"fixture\",\"kind\":\"package\",\"label\":\"Fixture\"}],\"relationships\":[]}").getAsJsonObject();
            Path html = GraphDocuments.render(candidate, fixture, before, after, "cli-compatibility",
                    "CLI compatibility", "architecture", indicator, Duration.ofSeconds(20));
            if (!viewerCompatible.test(Files.readString(html))) {
                throw new IOException("The downloaded CLI's viewer export is incompatible.");
            }
        });
    }

    public static History history(Path root, Path directory, ProgressIndicator indicator) throws Exception {
        Path log = directory.resolve("git.log");
        List<Revision> items = GitSources.history(root, log, indicator);
        boolean javaSources = JavaGraph.hasSources(root, !items.isEmpty(), log, indicator);
        boolean mavenSources = Files.isRegularFile(root.resolve("pom.xml")) ||
                (!items.isEmpty() && GitSources.hasPathHistory(root, "pom.xml", log, indicator));
        return new History(items, javaSources, mavenSources);
    }

    public static List<GraphCatalog.Entry> catalog(Path root, Path directory, ProgressIndicator indicator) throws Exception {
        Path cli = ProjectionCli.binary(indicator);
        try {
            return GraphCatalog.discover(cli, root, directory.resolve("cli.log"), indicator);
        } catch (IOException invalidDefinitions) {
            return List.of();
        }
    }

    public static Path compare(Path root, Comparison request, Path directory, String sdkHome,
                        ProgressIndicator indicator) throws Exception {
        return switch (request.target().engine()) {
            case JAVA -> JavaGraph.compare(root, request.range(), directory, indicator);
            case MAVEN -> MavenGraph.compare(root, request.range(), directory, indicator);
            case CLI -> compareWithCli(root, request, directory, sdkHome, indicator);
        };
    }

    private static Path compareWithCli(Path root, Comparison request, Path directory, String sdkHome,
                                      ProgressIndicator indicator) throws IOException, InterruptedException {
        Path html = directory.resolve("comparison.html");
        ProcessRunner.run(root, command(ProjectionCli.binary(indicator), request, html),
                directory.resolve("cli.log"), indicator,
                request.trusted() ? ProjectionCli.springToolchain(sdkHome) : Map.of());
        if (!Files.isRegularFile(html)) throw new IOException("No comparison was produced.");
        return html;
    }

    static List<String> command(Path cli, Comparison request, Path html) {
        var args = new ArrayList<>(List.of(cli.toString(), "compare", "-p", request.target().id(),
                "--definition-revision", "working-tree", "--html", html.toString()));
        if (request.trusted()) args.add("--trust");
        args.add("--");
        var range = request.range();
        args.add(range.includesWorkingTree() ? range.before() : range.before() + ".." + range.after());
        return List.copyOf(args);
    }

    public static void addSpringView(Path root, Path directory, ProgressIndicator indicator) throws Exception {
        ProcessRunner.run(root, List.of(ProjectionCli.binary(indicator).toString(), "init", "spring-beans",
                "--extractor", "spring-di", "--no-skill"), directory.resolve("cli.log"), indicator);
    }
}
