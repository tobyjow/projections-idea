package com.tobyjow.projections.compare;

import com.intellij.openapi.progress.ProgressIndicator;
import com.tobyjow.projections.git.GitSources;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class JavaHistoryProperties {
    public static void main(String[] args) throws Exception {
        Path output = Files.createTempDirectory("projections-java-properties-");
        try {
            run(output, args);
        } finally {
            try (var files = Files.walk(output)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
            }
        }
    }

    private static void run(Path output, String[] args) throws Exception {
        Path repo = Files.createDirectory(output.resolve("repo"));
        Path log = output.resolve("git.log");
        ProgressIndicator indicator = (ProgressIndicator) Proxy.newProxyInstance(
                ProgressIndicator.class.getClassLoader(), new Class<?>[]{ProgressIndicator.class},
                (self, method, values) -> method.getReturnType() == boolean.class ? false : null);
        GitSources.run(repo, List.of("init", "-q", "--template="), log, indicator);
        Path test = repo.resolve("src/test/java/Fixture.java");
        Files.createDirectories(test.getParent());
        Files.writeString(test, "package ignored; class Fixture {}");
        commit(repo, log, indicator, "Test-only tree");
        require(!ProjectionWorkflow.history(repo, output, indicator).javaSources(), "Test-only history advertised Java");
        Path source = repo.resolve("src/main/java/Foo.java");
        Path second = source.resolveSibling("Bar.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "package example.one; class Foo {}");
        Files.writeString(second, "package example.two; class Bar {}");
        commit(repo, log, indicator, "Two Java packages");
        var expected = JavaGraph.snapshot(repo, "HEAD", output, indicator);
        require(expected.packages() == 2, "Expected two packages at baseline");
        if (args.length == 0 || args[0].equals("archive")) {
            Path attributes = repo.resolve(".gitattributes");
            for (String rule : List.of("*.java export-ignore", "*.java export-subst", "src export-ignore")) {
                Files.writeString(attributes, rule + "\n");
                commit(repo, log, indicator, rule);
                require(JavaGraph.snapshot(repo, "HEAD", output, indicator).equals(expected),
                        "Archive attributes changed a committed Java graph: " + rule);
                require(JavaGraph.snapshot(repo, RevisionRange.WORKING_TREE, output, indicator).equals(expected),
                        "Working tree and commit disagree: " + rule);
            }
        }
        if (args.length == 0 || args[0].equals("history")) {
            Files.delete(source);
            Files.delete(second);
            commit(repo, log, indicator, "Remove all production Java");
            require(ProjectionWorkflow.history(repo, output, indicator).javaSources(), "Historical Java view disappeared");
            require(JavaGraph.snapshot(repo, "HEAD", output, indicator).packages() == 0, "Deleted packages are still present");
            require(JavaGraph.snapshot(repo, "HEAD~1", output, indicator).equals(expected), "Before snapshot lost packages");
        }
        System.out.println("PASS: historical Java discoverability and working/committed snapshot parity over archive attributes");
    }

    private static void commit(Path repo, Path log, ProgressIndicator indicator, String subject) throws Exception {
        GitSources.run(repo, List.of("add", "-A"), log, indicator);
        var command = new ArrayList<>(List.of("-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid",
                "-c", "commit.gpgsign=false", "-c", "core.hooksPath=" + repo.resolve(".git/hooks-disabled"),
                "commit", "-qm", subject));
        GitSources.run(repo, command, log, indicator);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
