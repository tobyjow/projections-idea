package com.tobyjow.projections.compare;

import com.intellij.openapi.progress.ProgressIndicator;
import com.tobyjow.projections.cli.ProcessRunner;
import com.tobyjow.projections.cli.ProjectionCli;
import com.tobyjow.projections.git.GitSources;
import com.tobyjow.projections.git.Revision;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class ProjectionWorkflow {
    public record History(List<Revision> items, boolean javaSources, boolean mavenSources, List<GraphCatalog.Entry> catalog) {}

    private ProjectionWorkflow() {}

    public static History history(Path root, Path directory, ProgressIndicator indicator) throws Exception {
        Path cli = ProjectionCli.bundledBinary();
        Path log = directory.resolve("cli.log");
        List<Revision> items = GitSources.history(root, log, indicator);
        boolean javaSources = JavaGraph.hasTrackedSources(root, log, indicator);
        boolean mavenSources = Files.isRegularFile(root.resolve("pom.xml")) ||
                (!items.isEmpty() && GitSources.hasPathHistory(root, "pom.xml", log, indicator));
        List<GraphCatalog.Entry> catalog;
        try {
            catalog = GraphCatalog.discover(cli, root, log, indicator);
        } catch (IOException invalidDefinitions) {
            catalog = List.of();
        }
        return new History(items, javaSources, mavenSources, catalog);
    }

    public static Path compare(Path root, Comparison request, Path directory, String sdkHome,
                        ProgressIndicator indicator) throws Exception {
        return switch (request.target().engine()) {
            case JAVA -> JavaGraph.compare(root, request.range(), directory, indicator).html();
            case MAVEN -> MavenGraph.compare(root, request.range(), directory, indicator);
            case CLI -> compareWithCli(root, request, directory, sdkHome, indicator);
        };
    }

    private static Path compareWithCli(Path root, Comparison request, Path directory, String sdkHome,
                                      ProgressIndicator indicator) throws IOException, InterruptedException {
        Path html = directory.resolve("comparison.html");
        ProcessRunner.run(root, command(ProjectionCli.bundledBinary(), request, html),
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
        ProcessRunner.run(root, List.of(ProjectionCli.bundledBinary().toString(), "init", "spring-beans",
                "--extractor", "spring-di", "--no-skill"), directory.resolve("cli.log"), indicator);
    }
}
