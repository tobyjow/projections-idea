package com.tobyjow.projections.compare;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.intellij.openapi.progress.ProgressIndicator;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.util.JavacTask;
import com.tobyjow.projections.git.GitSources;
import java.io.BufferedInputStream;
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
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

final class JavaGraph {
    private static final int MAX_SOURCE_BYTES = 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 64L * 1024 * 1024;
    private static final List<String> JAVA_PATHS = List.of(
            ":(glob)**/*.java", ":(exclude,glob)**/src/test/**", ":(exclude,glob)**/target/**",
            ":(exclude,glob)**/out/**", ":(exclude,glob)**/build/**", ":(exclude,glob)**/.gradle/**",
            ":(exclude,glob)**/module-info.java", ":(exclude,glob)**/package-info.java");

    private JavaGraph() {}

    record Snapshot(JsonObject document, int packages, int edges) {}
    private record Blob(String id, int size) {}
    private record Edge(String from, String to) implements Comparable<Edge> {
        @Override public int compareTo(Edge other) {
            int bySource = from.compareTo(other.from);
            return bySource == 0 ? to.compareTo(other.to) : bySource;
        }
    }

    static Path compare(Path root, RevisionRange selection, Path directory, ProgressIndicator indicator) throws Exception {
        var oldModel = snapshot(root, selection.before(), directory, indicator);
        var newModel = snapshot(root, selection.after(), directory, indicator);
        if (oldModel.packages() == 0 && newModel.packages() == 0) {
            throw new IOException("No Java production packages found in these revisions.");
        }
        return GraphDocuments.render(directory, oldModel.document(), newModel.document(), "java-packages",
                "Java package dependencies", "architecture", indicator);
    }

    static boolean hasSources(Path root, boolean hasHistory, Path output, ProgressIndicator indicator) throws Exception {
        return !trackedSources(root, output, indicator).isEmpty()
                || (hasHistory && GitSources.hasPathHistory(root, JAVA_PATHS, output, indicator));
    }

    private static List<String> trackedSources(Path root, Path output, ProgressIndicator indicator) throws Exception {
        var args = new ArrayList<>(List.of("ls-files", "-z", "--cached", "--others", "--exclude-standard", "--"));
        args.addAll(JAVA_PATHS);
        GitSources.run(root, args, output, indicator);
        return java.util.Arrays.stream(Files.readString(output).split("\\x00")).filter(JavaGraph::included).toList();
    }

    static Snapshot snapshot(Path root, String revision, Path directory, ProgressIndicator indicator) throws Exception {
        Path log = directory.resolve("cli.log");
        var sources = new ArrayList<JavaFileObject>();
        long bytes = 0;
        if (revision.equals(RevisionRange.WORKING_TREE)) {
            Path realRoot = root.toRealPath();
            for (String name : new TreeSet<>(trackedSources(root, log, indicator))) {
                indicator.checkCanceled();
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
            readCommittedSources(root, commit, directory, log, sources, indicator);
        }
        return extract(sources, indicator);
    }

    private static void readCommittedSources(Path root, String commit, Path directory, Path log,
                                             List<JavaFileObject> sources, ProgressIndicator indicator) throws Exception {
        GitSources.run(root, List.of("ls-tree", "-r", "-l", "-z", commit), log, indicator);
        var blobs = new ArrayList<Blob>();
        long total = 0;
        for (String entry : Files.readString(log).split("\\x00")) {
            indicator.checkCanceled();
            int separator = entry.indexOf('\t');
            if (separator < 0 || !included(entry.substring(separator + 1))) continue;
            String[] fields = entry.substring(0, separator).strip().split(" +");
            if (fields.length != 4 || !(fields[0].equals("100644") || fields[0].equals("100755"))) continue;
            long size = Long.parseLong(fields[3]);
            total += size;
            if (size > MAX_SOURCE_BYTES || total > MAX_TOTAL_BYTES) {
                throw new IOException("Java source limit exceeded for the package graph.");
            }
            blobs.add(new Blob(fields[2], (int) size));
        }
        if (blobs.isEmpty()) return;
        Path ids = directory.resolve("java-blob-ids.txt");
        try {
            Files.write(ids, blobs.stream().map(Blob::id).toList(), StandardCharsets.US_ASCII);
            GitSources.readBlobs(root, ids, log, indicator);
            try (var input = new BufferedInputStream(Files.newInputStream(log))) {
                long bytes = 0;
                for (Blob blob : blobs) {
                    indicator.checkCanceled();
                    byte[] header = (blob.id() + " blob " + blob.size() + "\n").getBytes(StandardCharsets.US_ASCII);
                    if (!java.util.Arrays.equals(header, input.readNBytes(header.length))) {
                        throw new IOException("Git returned an unexpected Java source object.");
                    }
                    byte[] source = input.readNBytes(blob.size());
                    if (source.length != blob.size() || input.read() != '\n') {
                        throw new IOException("Git returned an incomplete Java source object.");
                    }
                    bytes = addSource(sources, source, bytes);
                }
                if (input.read() != -1) throw new IOException("Git returned extra data after the Java source objects.");
            }
        } finally {
            Files.deleteIfExists(ids);
            Files.deleteIfExists(log);
        }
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
        return new Snapshot(GraphDocuments.graph(entities, relations), packages.size(), edges.size());
    }
}
