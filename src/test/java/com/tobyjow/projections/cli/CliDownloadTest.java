package com.tobyjow.projections.cli;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

public final class CliDownloadTest {
    private static final Runnable CHECK = () -> {};

    public static void main(String[] args) throws Exception {
        var pin = CliRelease.bundledPin(DesktopPlatform.current().id());
        checkReleaseSelection(pin);
        checkCache(pin.target());
        CliUpdateProperties.check(pin.target());
        if (args.length == 1) checkOnline(Path.of(args[0]), pin);
        System.out.println("PASS: release filtering, SHA-256 verification, cache reuse, and recovery.");
    }

    private static void checkReleaseSelection(CliRelease pinned) {
        String accepted = metadata("v0.7.1", false, pinned);
        require(CliRelease.compatibleUpdate(accepted, pinned).orElseThrow().version().equals("0.7.1"),
                "Compatible verified patch was rejected");
        require(CliRelease.compatibleUpdate(metadata("v0.8.0", false, pinned), pinned).isEmpty(),
                "Incompatible minor series was accepted");
        require(CliRelease.compatibleUpdate(metadata("v0.7.1", true, pinned), pinned).isEmpty(),
                "A prerelease was accepted");
        require(CliRelease.compatibleUpdate(metadata("v0.7.0", false, pinned), pinned).isEmpty(),
                "An existing version was accepted");
        require(CliRelease.compatibleUpdate(accepted.replace("https://github.com", "https://example.invalid"), pinned).isEmpty(),
                "A different download origin was accepted");
        require(CliRelease.compatibleUpdate(accepted.replace("sha256:", "invalid:"), pinned).isEmpty(),
                "A candidate without a SHA-256 digest was accepted");
    }

    private static String metadata(String tag, boolean prerelease, CliRelease pinned) {
        return """
                {"tag_name":"%s","draft":false,"prerelease":%s,"assets":[{
                 "name":"%s","digest":"sha256:%s",
                 "browser_download_url":"https://github.com/githubnext/projections/releases/download/%s/%s"
                }]}
                """.formatted(tag, prerelease, pinned.assetName(), pinned.sha256(), tag, pinned.assetName());
    }

    private static void checkCache(String target) throws Exception {
        byte[] valid = "fixture binary".getBytes(StandardCharsets.UTF_8);
        byte[] wrong = "damaged".getBytes(StandardCharsets.UTF_8);
        String digest = HexFormat.of().formatHex(CliCache.sha256().digest(valid));
        var original = new CliRelease("0.7.0", target, digest);
        var candidate = new CliRelease("0.7.1", target, digest);
        Path cache = Files.createTempDirectory("cli cache 投影 ");
        try {
            var binary = CliCache.install(cache, original, CHECK,
                    (path, sha) -> CliCache.transfer(new ByteArrayInputStream(valid), path, sha, CHECK));
            require(binary.getFileName().toString().equals(original.executable()), "Wrong cached filename");
            CliCache.install(cache, original, CHECK, (path, sha) -> { throw new AssertionError("Cache re-downloaded"); });
            try {
                CliCache.install(cache, candidate, CHECK,
                        (path, sha) -> CliCache.transfer(new ByteArrayInputStream(wrong), path, sha, CHECK));
                throw new AssertionError("Invalid download became executable");
            } catch (IOException mismatch) {
                require(mismatch.getMessage().contains("SHA-256 mismatch"), mismatch.toString());
            }
            require(Files.notExists(CliCache.path(cache, candidate)), "Failed candidate was written");
            require(CliCache.verified(binary, original, CHECK), "Previous CLI was lost");
            Path marker = cache.resolve("approved").resolve(target + ".txt");
            CliCache.approve(marker, original, CHECK::run);
            String oldApproval = Files.readString(marker);
            try {
                CliCache.approve(marker, candidate, () -> { throw new IOException("Incompatible HTML"); });
                throw new AssertionError("Unusable CLI was approved");
            } catch (IOException rejected) {
                require(rejected.getMessage().equals("Incompatible HTML"), rejected.toString());
            }
            require(Files.readString(marker).equals(oldApproval), "Failed probe changed the active version");
            CliCache.approve(marker, candidate, CHECK::run);
            require(Files.readString(marker).startsWith(candidate.version()), "Verified candidate was not activated");
            Files.write(binary, wrong);
            CliCache.install(cache, original, CHECK,
                    (path, sha) -> CliCache.transfer(new ByteArrayInputStream(valid), path, sha, CHECK));
            require(CliCache.verified(binary, original, CHECK), "Corrupted cache entry was not repaired");
            try (var files = Files.walk(cache)) {
                require(files.noneMatch(path -> path.toString().endsWith(".part")), "Partial download was not removed");
            }
        } finally {
            try (var files = Files.walk(cache)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private static void checkOnline(Path cache, CliRelease pin) throws Exception {
        var binary = CliCache.install(cache, pin, CHECK, (path, sha) -> {
            var request = pin.downloadUri().toURL().openConnection();
            request.setConnectTimeout(12000);
            request.setReadTimeout(25000);
            try (var source = request.getInputStream()) {
                CliCache.transfer(source, path, sha, CHECK);
            }
        });
        var process = new ProcessBuilder(binary.toString(), "--version").redirectErrorStream(true).start();
        try {
            require(process.waitFor(20, TimeUnit.SECONDS), "Native CLI version check timed out");
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
            require(process.exitValue() == 0 && output.equals("projections " + pin.version()), output);
            System.out.println("PASS: downloaded and executed " + output + " on " + pin.target());
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
