package com.tobyjow.projections.compare;

import com.google.gson.JsonObject;
import com.intellij.openapi.progress.ProgressIndicator;
import java.lang.reflect.Proxy;
import com.tobyjow.projections.git.GitSources;
import com.tobyjow.projections.git.Revision;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.xml.sax.SAXParseException;

public final class MavenHistoryProperties {
    private static final long SEED = 0x4D4156454EL;

    public static void main(String[] args) throws Exception {
        Path workspace = Files.createTempDirectory("projections-maven-properties-");
        try {
            var fixture = new Fixture(workspace);
            generatedEdits(fixture, new Random(SEED));
            reachableButNotMergedPom(fixture);
            metadataWithoutCli(fixture);
            System.out.println("PASS: seeded Maven/Git properties (seed=" + SEED + ", 24 history transitions)");
        } finally {
            try (var files = Files.walk(workspace)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void generatedEdits(Fixture fixture, Random random) throws Exception {
        Path repo = fixture.init("linear");
        Path pom = repo.resolve("pom.xml");
        String before = fixture.commit(repo, "no POM");
        String original = before;
        var commits = new ArrayList<>(List.of(before));
        int previousCount = -1;
        for (int i = 0; i < 24; i++) {
            int count = i % 3 == 2 ? -1 : random.nextInt(8);
            String title = "变更 " + i + "\tMaven • " + random.nextInt(1000);
            String context = "seed=" + SEED + ", iteration=" + i + ", " + previousCount + " -> " + count;
            try {
                if (count < 0) {
                    Files.delete(pom);
                } else {
                    var order = new ArrayList<>(java.util.stream.IntStream.range(0, count).boxed().toList());
                    String input = pom(order, (i & 1) == 0);
                    Collections.shuffle(order, random);
                    require(MavenGraph.extract(input).equals(MavenGraph.extract(pom(order, (i & 1) != 0))),
                            "Dependency order and a default namespace changed the graph");
                    Files.writeString(pom, input);
                }
                var working = fixture.models(repo, before, RevisionRange.WORKING_TREE);
                expectGraph(working.before(), previousCount);
                expectGraph(working.after(), count);
                String after = fixture.commit(repo, title);
                var committed = fixture.models(repo, before, after);
                require(committed.equals(working), "Working-tree and committed revisions gave different graphs");
                commits.addFirst(after);
                var history = GitSources.history(repo, fixture.log, fixture.indicator);
                require(history.stream().map(Revision::id).toList().equals(commits), "History lost or reordered commits");
                require(history.getFirst().title().endsWith(title), "History changed the UTF-8 subject: " + history.getFirst());
                before = after;
                previousCount = count;
            } catch (AssertionError | Exception failure) {
                throw new AssertionError(context, failure);
            }
        }
        require(GitSources.hasPathHistory(repo, "pom.xml", fixture.log, fixture.indicator),
                "A deleted POM vanished from reachable history");
        String latest = before;
        try {
            fixture.models(repo, original, latest);
            throw new AssertionError("Accepted a range with no POM on either side");
        } catch (IOException expected) {
            require(expected.getMessage().contains("pom.xml"), "Wrong no-POM diagnostic: " + expected.getMessage());
        }
        Files.writeString(pom, "<project><artifactId>broken</project>");
        try {
            fixture.models(repo, latest, RevisionRange.WORKING_TREE);
            throw new AssertionError("A malformed POM was treated as missing");
        } catch (SAXParseException expected) {
            // A present but invalid document must fail as a parse error.
        }
    }

    private static void reachableButNotMergedPom(Fixture fixture) throws Exception {
        Path repo = fixture.init("merge");
        String base = fixture.commit(repo, "base");
        require(!GitSources.hasPathHistory(repo, "pom.xml", fixture.log, fixture.indicator),
                "An unrelated commit was mistaken for a POM");
        fixture.git(repo, "checkout", "-qb", "side");
        Files.writeString(repo.resolve("pom.xml"), pom(List.of(0, 1), true));
        String added = fixture.commit(repo, "add POM on side");
        fixture.git(repo, "checkout", "-q", "main");
        fixture.git(repo, "merge", "-q", "--no-ff", "-s", "ours", "-m", "Keep the main tree", "side");
        require(Files.notExists(repo.resolve("pom.xml")), "Fixture unexpectedly kept the side tree");
        require(GitSources.history(repo, fixture.log, fixture.indicator).stream().anyMatch(r -> r.id().equals(added)),
                "Side commit missing from the revision picker");
        require(GitSources.hasPathHistory(repo, "pom.xml", fixture.log, fixture.indicator),
                "Path history hid a selectable commit after a tree-same merge");
        var models = fixture.models(repo, base, added);
        expectGraph(models.before(), -1);
        expectGraph(models.after(), 2);
    }

    private static void metadataWithoutCli(Fixture fixture) throws Exception {
        Path repo = fixture.init("git-metadata-no-cli");
        String base = fixture.commit(repo, "base");
        Files.writeString(repo.resolve("A.java"), "package example; class A {}");
        String head = fixture.commit(repo, "java only");

        // Run the exact tool-window metadata entry point in a plain JVM,
        // with no running IDEA application or CLI cache initialization.
        Path output = Files.createDirectory(fixture.workspace.resolve("metadata"));
        var history = ProjectionWorkflow.history(repo, output, fixture.indicator);
        require(history.items().stream().map(Revision::id).toList().equals(List.of(head, base)),
                "Git-only startup did not publish both revisions");
        require(history.javaSources() && !history.mavenSources(),
                "Git-only startup reported the wrong locally supported views");
    }

    private static String pom(List<Integer> order, boolean namespaced) {
        var xml = new StringBuilder(namespaced ? "<project xmlns='http://maven.apache.org/POM/4.0.0'>" : "<project>");
        xml.append("<artifactId>示例</artifactId><dependencies>");
        for (int i : order) {
            xml.append("<dependency><groupId>example</groupId><artifactId>item-").append(i)
                    .append("</artifactId><version>").append(i + 1).append("</version></dependency>");
        }
        return xml.append("</dependencies></project>").toString();
    }

    private static void expectGraph(JsonObject graph, int count) {
        var entities = graph.getAsJsonArray("entities");
        var relationships = graph.getAsJsonArray("relationships");
        require(entities.size() == count + 1, "Wrong number of modules/packages: " + entities);
        require(relationships.size() == Math.max(0, count), "Wrong number of dependency edges: " + relationships);
        for (int i = 0; i < count; i++) {
            var edge = relationships.get(i).getAsJsonObject();
            require(edge.get("from").getAsString().equals("maven:root"), "Missing module endpoint: " + edge);
            require(edge.get("to").getAsString().equals("maven:dependency:example:item-" + i + ":jar:"),
                    "Wrong artifact endpoint: " + edge);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class Fixture {
        final Path workspace;
        final Path log;
        final Map<String, String> environment;
        final ProgressIndicator indicator = (ProgressIndicator) Proxy.newProxyInstance(
                ProgressIndicator.class.getClassLoader(), new Class<?>[] { ProgressIndicator.class },
                (proxy, method, args) -> {
                    if (method.getName().equals("checkCanceled")) return null;
                    throw new UnsupportedOperationException(method.getName());
                });

        Fixture(Path workspace) throws IOException {
            this.workspace = workspace;
            log = workspace.resolve("git.log");
            environment = Map.of("GIT_CONFIG_GLOBAL", Files.createFile(workspace.resolve("empty.gitconfig")).toString(),
                    "GIT_CONFIG_NOSYSTEM", "1");
        }

        Path init(String name) throws Exception {
            Path repo = Files.createDirectory(workspace.resolve(name));
            git(repo, "init", "-q", "-b", "main", "--template=");
            return repo;
        }

        String commit(Path repo, String title) throws Exception {
            git(repo, "add", "-A");
            git(repo, "commit", "--allow-empty", "-qm", title);
            return GitSources.revision(repo, "HEAD", log, indicator);
        }

        void git(Path repo, String... args) throws Exception {
            var command = new ArrayList<>(List.of("-c", "user.name=Projections test",
                    "-c", "user.email=test@example.invalid", "-c", "commit.gpgsign=false"));
            command.addAll(List.of(args));
            GitSources.run(repo, command, log, indicator, environment);
        }

        MavenGraph.Models models(Path repo, String before, String after) throws Exception {
            return MavenGraph.readModels(repo, new RevisionRange(before, after), log, indicator);
        }
    }
}
