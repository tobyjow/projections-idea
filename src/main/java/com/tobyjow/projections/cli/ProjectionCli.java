package com.tobyjow.projections.cli;

import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.util.io.HttpRequests;
import com.tobyjow.projections.i18n.ProjectionMessages;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

public final class ProjectionCli {
    private static final Logger LOG = Logger.getInstance(ProjectionCli.class);
    private static final int MAX_RELEASE_BYTES = 512 * 1024;
    private static final java.util.concurrent.atomic.AtomicBoolean CHECKING = new java.util.concurrent.atomic.AtomicBoolean();

    private ProjectionCli() {}

    @FunctionalInterface
    public interface CompatibilityProbe {
        void verify(Path executable, String version) throws Exception;
    }

    public static synchronized Path binary(ProgressIndicator indicator) throws IOException {
        var platform = DesktopPlatform.current();
        Path cache = cacheDirectory();
        var pin = CliRelease.bundledPin(platform.id());
        var approved = approvedRelease(cache, platform.id());
        if (approved.isPresent()) {
            var release = approved.get();
            Path executable = CliCache.path(cache, release);
            try {
                if (CliCache.verified(executable, release, indicator::checkCanceled)) return executable;
            } catch (IOException invalidCache) {
                LOG.info("Could not read the previously approved Projections CLI", invalidCache);
            }
        }
        return install(cache, pin, indicator);
    }

    public static boolean checkForUpdate(ProgressIndicator indicator, CompatibilityProbe probe) {
        if (!CHECKING.compareAndSet(false, true)) return false;
        try {
            indicator.checkCanceled();
            var platform = DesktopPlatform.current();
            Path cache = cacheDirectory();
            var approved = approvedRelease(cache, platform.id());
            var current = approved.orElseGet(() -> CliRelease.bundledPin(platform.id()));
            if (approved.isPresent() && !CliCache.verified(CliCache.path(cache, current), current, indicator::checkCanceled)) {
                current = CliRelease.bundledPin(platform.id());
            }
            var body = HttpRequests.request(CliRelease.LATEST.toString()).forceHttps(true)
                    .connectTimeout(3500).readTimeout(4500).redirectLimit(1)
                    .connect(request -> {
                        try (var stream = request.getInputStream()) {
                            byte[] bytes = stream.readNBytes(MAX_RELEASE_BYTES + 1);
                            if (bytes.length > MAX_RELEASE_BYTES) throw new IOException("Projections release metadata is too large.");
                            return new String(bytes, StandardCharsets.UTF_8);
                        }
                    });
            var candidate = CliRelease.compatibleUpdate(body, current);
            if (candidate.isEmpty()) return false;
            var release = candidate.get();
            Path executable = install(cache, release, indicator);
            CliCache.approve(approvedPath(cache, release.target()), release, () -> {
                probe.verify(executable, release.version());
                indicator.checkCanceled();
            });
            return true;
        } catch (ProcessCanceledException cancelled) {
            throw cancelled;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ProcessCanceledException();
        } catch (Exception failure) {
            LOG.info("Projections CLI update skipped; keeping the verified version", failure);
            return false;
        } finally {
            CHECKING.set(false);
        }
    }

    private static Path cacheDirectory() {
        return PathManager.getSystemDir().resolve("projections-cli");
    }

    private static Path install(Path cache, CliRelease release, ProgressIndicator indicator) throws IOException {
        indicator.checkCanceled();
        try {
            return CliCache.install(cache, release, indicator::checkCanceled, (file, digest) -> {
                indicator.setText(ProjectionMessages.text("job.cli.download", release.version()));
                HttpRequests.request(release.downloadUri().toString()).forceHttps(true)
                        .connectTimeout(8000).readTimeout(15000).redirectLimit(5)
                        .connect(request -> {
                            try (var source = request.getInputStream()) {
                                CliCache.transfer(source, file, digest, indicator::checkCanceled);
                            }
                            return null;
                        });
            });
        } catch (IOException failure) {
            throw new IOException(ProjectionMessages.text("status.cli.download", release.version()), failure);
        }
    }

    private static Optional<CliRelease> approvedRelease(Path cache, String target) {
        Path file = approvedPath(cache, target);
        try {
            if (!Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS) || Files.size(file) > 256) {
                return Optional.empty();
            }
            var lines = Files.readAllLines(file, StandardCharsets.US_ASCII);
            if (lines.size() != 2 || !CliRelease.compatible(lines.getFirst(), target)
                    || !lines.getLast().matches("[0-9a-f]{64}")) return Optional.empty();
            var pinned = CliRelease.bundledPin(target);
            if (lines.getFirst().equals(pinned.version()) && !lines.getLast().equals(pinned.sha256())) return Optional.empty();
            return Optional.of(new CliRelease(lines.getFirst(), target, lines.getLast()));
        } catch (IOException invalidMarker) {
            LOG.info("Could not read the approved Projections CLI release", invalidMarker);
            return Optional.empty();
        }
    }

    private static Path approvedPath(Path cache, String target) {
        var plugin = PluginManagerCore.getPlugin(PluginId.getId("com.tobyjow.idea.plugin.projections"));
        String version = plugin == null ? "dev" : plugin.getVersion().replaceAll("[^A-Za-z0-9._-]", "_");
        return cache.resolve("approved").resolve("viewer-" + version).resolve(target + ".txt");
    }

    public static Map<String, String> springToolchain(String sdkHome) throws IOException {
        var platform = DesktopPlatform.current();
        var env = new HashMap<String, String>();
        String path = DesktopPlatform.environment(System.getenv(), "PATH");
        if (!platform.windows() && platform.findInPath(path, "mvn") == null) {
            var maven = PluginManagerCore.getPlugin(PluginId.getId("org.jetbrains.idea.maven"));
            if (maven != null) {
                var bin = maven.getPluginPath().resolve("lib/maven3/bin");
                if (platform.executableFile(bin.resolve("mvn"))) {
                    env.put("PATH", path.isEmpty() ? bin.toString() : bin + File.pathSeparator + path);
                }
            }
        }
        if (sdkHome != null && platform.executableFile(Path.of(sdkHome, "bin", platform.executable("java")))) {
            env.put("JAVA_HOME", sdkHome);
        }
        return Map.copyOf(env);
    }
}
