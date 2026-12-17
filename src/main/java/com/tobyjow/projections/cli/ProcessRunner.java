package com.tobyjow.projections.cli;

import com.intellij.openapi.progress.ProgressIndicator;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class ProcessRunner {
    private ProcessRunner() {}

    public static void run(Path repository, List<String> args, Path log, ProgressIndicator indicator)
            throws IOException, InterruptedException {
        run(repository, args, log, indicator, Map.of());
    }

    public static void run(Path repository, List<String> args, Path log, ProgressIndicator indicator,
                    Map<String, String> env) throws IOException, InterruptedException {
        run(repository, args, log, indicator, env, Duration.ZERO);
    }

    public static void run(Path repository, List<String> args, Path log, ProgressIndicator indicator,
                           Map<String, String> env, Duration timeout) throws IOException, InterruptedException {
        run(repository, args, log, indicator, env, timeout, null);
    }

    public static void runWithInput(Path repository, List<String> args, Path input, Path log,
                                    ProgressIndicator indicator) throws IOException, InterruptedException {
        run(repository, args, log, indicator, Map.of(), Duration.ZERO, input);
    }

    private static void run(Path repository, List<String> args, Path log, ProgressIndicator indicator,
                            Map<String, String> env, Duration timeout, Path input) throws IOException, InterruptedException {
        indicator.checkCanceled();
        var builder = new ProcessBuilder(args).directory(repository.toFile())
                .redirectErrorStream(true).redirectOutput(log.toFile());
        if (input != null) builder.redirectInput(input.toFile());
        var environment = builder.environment();
        environment.keySet().removeIf(key -> env.keySet().stream().anyMatch(key::equalsIgnoreCase));
        environment.putAll(env);
        environment.keySet().removeIf(key -> key.equalsIgnoreCase("PROJECTIONS_TRUST"));
        var process = builder.start();
        try {
            if (input == null) process.getOutputStream().close();
            long started = System.nanoTime();
            while (!process.waitFor(150, TimeUnit.MILLISECONDS)) {
                indicator.checkCanceled();
                if (!timeout.isZero() && System.nanoTime() - started >= timeout.toNanos()) {
                    throw new IOException("The Projections CLI compatibility check timed out.");
                }
            }
            indicator.checkCanceled();
            if (process.exitValue() != 0) {
                throw new IOException(failure(log, process.exitValue()));
            }
        } finally {
            if (process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
        }
    }

    private static String failure(Path log, int exitCode) throws IOException {
        try (var file = new RandomAccessFile(log.toFile(), "r")) {
            int length = (int) Math.min(file.length(), 5000);
            file.seek(file.length() - length);
            byte[] bytes = new byte[length];
            file.readFully(bytes);
            String detail = new String(bytes, StandardCharsets.UTF_8).strip();
            return detail.isBlank() ? "Process exited with code " + exitCode + "." : detail;
        }
    }
}
