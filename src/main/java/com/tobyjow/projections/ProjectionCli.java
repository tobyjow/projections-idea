package com.tobyjow.projections;

import com.intellij.openapi.extensions.PluginId;
import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.openapi.progress.ProgressIndicator;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

final class ProjectionCli {
    private ProjectionCli() {}

    static Path bundledBinary() throws IOException {
        String arch = System.getProperty("os.arch");
        if (!System.getProperty("os.name").startsWith("Mac") || !(arch.equals("aarch64") || arch.equals("arm64"))) {
            throw new IOException("This preview bundles the CLI for Apple Silicon only.");
        }
        var plugin = PluginManagerCore.getPlugin(PluginId.getId("com.tobyjow.idea.plugin.projections"));
        if (plugin == null) throw new IOException("Cannot locate the Projections plugin.");
        Path binary = plugin.getPluginPath().resolve("bin/projections");
        if (!Files.isRegularFile(binary)) throw new IOException("The plugin ZIP is missing its bundled CLI.");
        if (!Files.isExecutable(binary)) {
            var permissions = Files.getPosixFilePermissions(binary);
            permissions.add(PosixFilePermission.OWNER_EXECUTE);
            Files.setPosixFilePermissions(binary, permissions);
        }
        return binary;
    }

    static void run(Path repository, List<String> args, Path log, ProgressIndicator indicator)
            throws IOException, InterruptedException {
        run(repository, args, log, indicator, Map.of());
    }

    static Map<String, String> springToolchain(String sdkHome) {
        var env = new java.util.HashMap<String, String>();
        String path = System.getenv().getOrDefault("PATH", "/usr/bin:/bin");
        boolean hasMaven = java.util.Arrays.stream(path.split(java.io.File.pathSeparator))
                .filter(dir -> !dir.isEmpty()).anyMatch(dir -> Files.isExecutable(Path.of(dir, "mvn")));
        if (!hasMaven) {
            var maven = PluginManagerCore.getPlugin(PluginId.getId("org.jetbrains.idea.maven"));
            if (maven != null) {
                var bin = maven.getPluginPath().resolve("lib/maven3/bin");
                if (Files.isExecutable(bin.resolve("mvn"))) env.put("PATH", bin + java.io.File.pathSeparator + path);
            }
        }
        if (sdkHome != null && Files.isExecutable(Path.of(sdkHome, "bin/java"))) env.put("JAVA_HOME", sdkHome);
        return Map.copyOf(env);
    }

    static void run(Path repository, List<String> args, Path log, ProgressIndicator indicator,
                    Map<String, String> env) throws IOException, InterruptedException {
        indicator.checkCanceled();
        var builder = new ProcessBuilder(args).directory(repository.toFile())
                .redirectErrorStream(true).redirectOutput(log.toFile());
        builder.environment().putAll(env);
        builder.environment().remove("PROJECTIONS_TRUST");
        var process = builder.start();
        try {
            process.getOutputStream().close();
            while (!process.waitFor(150, TimeUnit.MILLISECONDS)) indicator.checkCanceled();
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
            return detail.isBlank() ? "Projections exited with code " + exitCode + "." : detail;
        }
    }
}
