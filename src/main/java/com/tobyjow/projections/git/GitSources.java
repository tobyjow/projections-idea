package com.tobyjow.projections.git;

import com.intellij.openapi.progress.ProgressIndicator;
import com.tobyjow.projections.cli.DesktopPlatform;
import com.tobyjow.projections.cli.ProcessRunner;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

public final class GitSources {
    private GitSources() {}

    public static void run(Path root, List<String> args, Path output, ProgressIndicator indicator)
            throws IOException, InterruptedException {
        run(root, args, output, indicator, java.util.Map.of());
    }

    public static void run(Path root, List<String> args, Path output, ProgressIndicator indicator,
                           java.util.Map<String, String> environment) throws IOException, InterruptedException {
        run(root, args, output, indicator, environment, Duration.ZERO);
    }

    public static void run(Path root, List<String> args, Path output, ProgressIndicator indicator,
                           java.util.Map<String, String> environment, Duration timeout) throws IOException, InterruptedException {
        ProcessRunner.run(root, command(args), output, indicator, environment, timeout);
    }

    public static void readBlobs(Path root, Path ids, Path output, ProgressIndicator indicator)
            throws IOException, InterruptedException {
        ProcessRunner.runWithInput(root, command(List.of("cat-file", "--batch")), ids, output, indicator);
    }

    private static List<String> command(List<String> args) throws IOException {
        var command = new java.util.ArrayList<String>(args.size() + 1);
        command.add(DesktopPlatform.current().git().toString());
        command.addAll(args);
        return command;
    }

    public static List<Revision> history(Path root, Path log, ProgressIndicator indicator)
            throws IOException, InterruptedException {
        run(root, List.of("log", "-n", "2000",
                "--format=%H%x00%h%x00%s", "-z", "--"), log, indicator);
        return parseHistory(Files.readString(log));
    }

    static List<Revision> parseHistory(String log) {
        var items = new java.util.ArrayList<Revision>();
        String[] fields = log.split("\\x00", -1);
        for (int i = 0; i + 2 < fields.length && !fields[i].isEmpty(); i += 3) {
            if (!fields[i].matches("[0-9a-f]{40}|[0-9a-f]{64}")) break;
            items.add(new Revision(fields[i], fields[i + 1] + "  •  " + fields[i + 2].strip()));
        }
        return List.copyOf(items);
    }

    public static boolean hasPathHistory(Path root, String file, Path log, ProgressIndicator indicator)
            throws IOException, InterruptedException {
        return hasPathHistory(root, List.of(file), log, indicator);
    }

    public static boolean hasPathHistory(Path root, List<String> paths, Path log, ProgressIndicator indicator)
            throws IOException, InterruptedException {
        var args = new java.util.ArrayList<>(List.of("log", "--full-history", "-1", "--format=%H", "--"));
        args.addAll(paths);
        run(root, args, log, indicator);
        return Files.size(log) > 0;
    }

    public static Optional<String> blob(Path root, String revision, String file, Path output,
                                           ProgressIndicator indicator) throws IOException, InterruptedException {
        run(root, List.of("ls-tree", "-z", revision, "--", file), output, indicator);
        if (Files.size(output) == 0) return Optional.empty();
        run(root, List.of("cat-file", "blob", revision + ":" + file), output, indicator);
        return Optional.of(readText(output));
    }

    public static Optional<String> workingBlob(Path root, String relative) throws IOException {
        if (Files.notExists(root.resolve(relative), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        return Optional.of(workingFile(root, relative));
    }

    static String workingFile(Path root, String relative) throws IOException {
        Path file = root.resolve(relative).normalize();
        if (!file.startsWith(root)) throw new IOException("The file is outside this repository.");
        if (Files.isSymbolicLink(file)) return Files.readSymbolicLink(file).toString();
        Path realPath = file.toRealPath();
        if (!realPath.startsWith(root.toRealPath()) || !Files.isRegularFile(realPath)) {
            throw new IOException("The file is not a regular file in this repository.");
        }
        return readText(realPath);
    }

    private static String readText(Path file) throws IOException {
        int limit = 1024 * 1024;
        try (var stream = Files.newInputStream(file)) {
            byte[] bytes = stream.readNBytes(limit + 1);
            if (bytes.length > limit) throw new IOException("Diff preview is limited to text files under 1 MiB.");
            for (byte value : bytes) {
                if (value == 0) throw new IOException("Binary file. No text diff is available.");
            }
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    public static String revision(Path root, String name, Path output, ProgressIndicator indicator)
            throws IOException, InterruptedException {
        run(root, List.of("rev-parse", "--verify", "--end-of-options",
                name + "^{commit}"), output, indicator);
        String hash = Files.readString(output).strip();
        if (!hash.matches("[0-9a-f]{40}|[0-9a-f]{64}")) throw new IOException("Git did not return a commit ID.");
        return hash;
    }
}
