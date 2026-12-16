package com.tobyjow.projections.cli;

import java.io.IOException;
import java.nio.file.Files;

public final class DesktopPlatformTest {
    public static void main(String[] args) throws IOException {
        expect("darwin-arm64", "Mac OS X", "aarch64", "projections");
        expect("darwin-amd64", "Darwin", "x86_64", "projections");
        expect("linux-amd64", "Linux", "amd64", "projections");
        expect("linux-arm64", "Linux", "arm64", "projections");
        expect("windows-amd64", "Windows 11", "amd64", "projections.exe");
        expect("windows-arm64", "Windows 11", "aarch64", "projections.exe");
        try {
            DesktopPlatform.detect("Linux", "riscv64");
            throw new AssertionError("An unsupported architecture was accepted");
        } catch (IOException expected) {
            if (!expected.getMessage().contains("riscv64")) throw expected;
        }
        var nativePlatform = DesktopPlatform.current();
        var git = nativePlatform.git();
        if (!git.isAbsolute() || !Files.isRegularFile(git)) throw new AssertionError("Git did not resolve to a file");
        if (nativePlatform.findInPath(".", git.getFileName().toString()) != null) {
            throw new AssertionError("Relative PATH entries must not resolve a Git command");
        }
        System.out.println("PASS: six platform mappings and native Git resolution (" + nativePlatform.id() + ")");
    }

    private static void expect(String target, String os, String arch, String cli) throws IOException {
        var platform = DesktopPlatform.detect(os, arch);
        if (!target.equals(platform.id()) || !cli.equals(platform.executable("projections"))) {
            throw new AssertionError("Unexpected mapping for " + os + " / " + arch + ": " + platform);
        }
    }
}
