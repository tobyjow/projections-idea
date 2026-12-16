package com.tobyjow.projections.cli;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

final class CliCache {
    private static final long MAX_BYTES = 64L * 1024 * 1024;

    @FunctionalInterface
    interface Source {
        void download(Path temporary, MessageDigest digest) throws IOException;
    }

    @FunctionalInterface
    interface Probe {
        void verify() throws Exception;
    }

    static void approve(Path marker, CliRelease release, Probe probe) throws Exception {
        probe.verify();
        Files.createDirectories(marker.getParent());
        Path temporary = Files.createTempFile(marker.getParent(), ".approved-", ".tmp");
        try {
            Files.writeString(temporary, release.version() + "\n" + release.sha256() + "\n", StandardCharsets.US_ASCII);
            Files.move(temporary, marker, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private CliCache() {}

    static Path install(Path cache, CliRelease release, Runnable check, Source source) throws IOException {
        Path destination = path(cache, release);
        if (verified(destination, release, check)) return destination;
        Files.createDirectories(destination.getParent());
        Path temporary = Files.createTempFile(destination.getParent(), ".download-", ".part");
        try {
            MessageDigest digest = sha256();
            source.download(temporary, digest);
            if (!HexFormat.of().formatHex(digest.digest()).equals(release.sha256())) {
                throw new IOException("SHA-256 mismatch for Projections CLI " + release.version() + ".");
            }
            check.run();
            executable(temporary, release);
            try {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            }
            return destination;
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static Path path(Path cache, CliRelease release) {
        return cache.resolve(release.version()).resolve(release.target()).resolve(release.executable());
    }

    static boolean verified(Path binary, CliRelease release, Runnable check) throws IOException {
        if (!Files.isRegularFile(binary, LinkOption.NOFOLLOW_LINKS) || Files.size(binary) > MAX_BYTES) return false;
        var digest = sha256();
        try (var stream = Files.newInputStream(binary, LinkOption.NOFOLLOW_LINKS)) {
            transfer(stream, null, digest, check);
        }
        if (!HexFormat.of().formatHex(digest.digest()).equals(release.sha256())) return false;
        executable(binary, release);
        return true;
    }

    static void transfer(InputStream source, Path destination, MessageDigest digest, Runnable check) throws IOException {
        try (var output = destination == null ? java.io.OutputStream.nullOutputStream() : Files.newOutputStream(destination)) {
            var bytes = new byte[64 * 1024];
            long total = 0;
            while (true) {
                check.run();
                int count = source.read(bytes);
                if (count < 0) break;
                total += count;
                if (total > MAX_BYTES) throw new IOException("Projections CLI download exceeds the size limit.");
                digest.update(bytes, 0, count);
                output.write(bytes, 0, count);
            }
        }
    }

    private static void executable(Path binary, CliRelease release) throws IOException {
        if (!release.target().startsWith("windows-") && !Files.isExecutable(binary)
                && !binary.toFile().setExecutable(true, true)) {
            throw new IOException("Cannot execute the cached Projections CLI: " + binary);
        }
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }
}
