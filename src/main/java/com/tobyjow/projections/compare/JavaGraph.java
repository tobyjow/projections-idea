package com.tobyjow.projections.compare;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.intellij.openapi.progress.ProgressIndicator;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.util.JavacTask;
import com.tobyjow.projections.git.GitSources;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipInputStream;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

final class JavaGraph {
    private static final int MAX_SOURCE_BYTES = 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 64L * 1024 * 1024;

    private JavaGraph() {}

    record Snapshot(JsonObject document, int packages, int edges) {}
    record Run(Path html, Snapshot before, Snapshot after) {}
    private record Edge(String from, String to) implements Comparable<Edge> {
        @Override public int compareTo(Edge other) {
            int bySource = from.compareTo(other.from);
            return bySource == 0 ? to.compareTo(other.to) : bySource;
        }
    }

    static Run compare(Path root, RevisionRange selection, Path directory, ProgressIndicator indicator) throws Exception {
        var oldModel = snapshot(root, selection.before(), directory, indicator);
        var newModel = snapshot(root, selection.after(), directory, indicator);
        if (oldModel.packages() == 0 && newModel.packages() == 0) {
            throw new IOException("No Java production packages found in these revisions.");
        }
        Path html = GraphDocuments.render(directory, oldModel.document(), newModel.document(), "java-packages",
                "Java package dependencies", "architecture", indicator);
        return new Run(html, oldModel, newModel);
    }

    static boolean hasTrackedSources(Path root, Path output, ProgressIndicator indicator) throws Exception {
        return trackedSources(root, output, indicator).stream().anyMatch(JavaGraph::included);
    }

    private static List<String> trackedSources(Path root, Path output, ProgressIndicator indicator) throws Exception {
        GitSources.run(root, List.of("ls-files", "-z", "--cached", "--others",
                "--exclude-standard", "--", "*.java"), output, indicator);
        return java.util.Arrays.stream(Files.readString(output).split("\\x00")).filter(v -> !v.isEmpty()).toList();
    }

    static Snapshot snapshot(Path root, String revision, Path directory, ProgressIndicator indicator) throws Exception {
        Path log = directory.resolve("cli.log");
        var sources = new ArrayList<JavaFileObject>();
        long bytes = 0;
        if (revision.equals(RevisionRange.WORKING_TREE)) {
            Path realRoot = root.toRealPath();
            for (String name : new TreeSet<>(trackedSources(root, log, indicator))) {
                indicator.checkCanceled();
                if (!included(name)) continue;
                Path candidate = root.resolve(name).normalize();
                if (!candidate.startsWith(root) || !Files.isRegularFile(candidate, java.nio.file.LinkOption.NOFOLLOW_LINKS)) continue;
                Path real = candidate.toRealPath();
                if (!real.startsWith(realRoot)) continue;
                try (var stream = Files.newInputStream(real)) {
                    byte[] contents = stream.readNBytes(MAX_SOURCE_BYTES + 1);
                    bytes = addSource(sources, contents, bytes);
                }
            }
        } else {
            String commit = GitSources.revision(root, revision, log, indicator);
            GitSources.run(root, List.of("ls-tree", "-r", "-z", "--name-only", commit), log, indicator);
            if (java.util.Arrays.stream(Files.readString(log).split("\\x00")).anyMatch(JavaGraph::included)) {
                Path archive = directory.resolve("java-sources.zip");
                GitSources.run(root, List.of("archive", "--format=zip",
                        "--output=" + archive, commit, "--", "*.java"), log, indicator);
                try (var stream = new ZipInputStream(Files.newInputStream(archive))) {
                    for (var entry = stream.getNextEntry(); entry != null; entry = stream.getNextEntry()) {
                        indicator.checkCanceled();
                        if (!entry.isDirectory() && included(entry.getName())) {
                            bytes = addSource(sources, stream.readNBytes(MAX_SOURCE_BYTES + 1), bytes);
                        }
                    }
                } finally {
                    Files.deleteIfExists(archive);
                }
            }
        }
        return extract(sources, indicator);
    }

    private static boolean included(String name) {
        if (!name.endsWith(".java")) return false;
        String path = "/" + name;
        return !path.contains("/src/test/") && !path.contains("/target/") && !path.contains("/out/")
                && !path.contains("/build/") && !path.contains("/.gradle/") &&
                !path.endsWith("/module-info.java") && !path.endsWith("/package-info.java");
    }

    private static long addSource(List<JavaFileObject> out, byte[] contents, long total) throws IOException {
        if (contents.length > MAX_SOURCE_BYTES || total + contents.length > MAX_TOTAL_BYTES) {
            throw new IOException("Java source limit exceeded for the package graph.");
        }
        String text = new String(contents, StandardCharsets.UTF_8);
        out.add(new SimpleJavaFileObject(URI.create("mem:///" + out.size() + ".java"), JavaFileObject.Kind.SOURCE) {
            @Override public CharSequence getCharContent(boolean ignoreEncodingErrors) { return text; }
        });
        return total + contents.length;
    }

    private static Snapshot extract(List<JavaFileObject> sources, ProgressIndicator indicator) throws Exception {
        var packages = new TreeMap<String, Integer>();
        var types = new HashMap<String, String>();
        var files = new ArrayList<CompilationUnitTree>();
        if (!sources.isEmpty()) {
            var compiler = ToolProvider.getSystemJavaCompiler();
            if (compiler == null) throw new IOException("Java package graphs need the IntelliJ bundled Java runtime.");
            var diagnostics = new DiagnosticCollector<JavaFileObject>();
            try (var manager = compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
                var task = (JavacTask) compiler.getTask(null, manager, diagnostics, List.of("-proc:none"), null, sources);
                for (CompilationUnitTree unit : task.parse()) {
                    indicator.checkCanceled();
                    if (unit.getPackageName() == null) continue;
                    String pkg = unit.getPackageName().toString();
                    int count = 0;
                    for (var declaration : unit.getTypeDecls()) {
                        if (declaration instanceof ClassTree type && type.getSimpleName().length() > 0) {
                            types.put(pkg + "." + type.getSimpleName(), pkg);
                            count++;
                        }
                    }
                    if (count == 0) continue;
                    packages.merge(pkg, count, Integer::sum);
                    files.add(unit);
                }
            }
        }
        var edges = new TreeMap<Edge, Integer>();
        for (var unit : files) {
            indicator.checkCanceled();
            String from = unit.getPackageName().toString();
            Set<String> uses = new TreeSet<>();
            for (var imported : unit.getImports()) {
                String target = imported.getQualifiedIdentifier().toString();
                String to = null;
                if (!imported.isStatic() && target.endsWith(".*")) {
                    String prefix = target.substring(0, target.length() - 2);
                    if (packages.containsKey(prefix)) to = prefix;
                }
                while (to == null && target.contains(".")) {
                    to = types.get(target);
                    target = target.substring(0, target.lastIndexOf('.'));
                }
                if (to != null && !to.equals(from)) uses.add(to);
            }
            uses.forEach(to -> edges.merge(new Edge(from, to), 1, Integer::sum));
        }

        var entities = new JsonArray();
        packages.forEach((name, count) -> {
            var node = new JsonObject();
            node.addProperty("id", "java:" + name);
            node.addProperty("kind", "package");
            node.addProperty("label", name);
            var data = new JsonObject();
            data.addProperty("declaredTypes", count);
            node.add("data", data);
            entities.add(node);
        });
        var relations = new JsonArray();
        edges.forEach((key, count) -> {
            var edge = new JsonObject();
            edge.addProperty("id", "imports:" + key.from() + "->" + key.to());
            edge.addProperty("kind", "imports");
            edge.addProperty("from", "java:" + key.from());
            edge.addProperty("to", "java:" + key.to());
            var data = new JsonObject();
            data.addProperty("importingSources", count);
            edge.add("data", data);
            relations.add(edge);
        });
        var doc = new JsonObject();
        doc.addProperty("protocolVersion", 0);
        doc.addProperty("schema", "graph/v0");
        doc.add("entities", entities);
        doc.add("relationships", relations);
        return new Snapshot(doc, packages.size(), edges.size());
    }
}
