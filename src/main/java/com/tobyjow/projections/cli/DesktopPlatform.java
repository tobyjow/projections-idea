package com.tobyjow.projections.cli;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public record DesktopPlatform(String id) {
    public static DesktopPlatform current() throws IOException {
        return detect(System.getProperty("os.name"), System.getProperty("os.arch"));
    }

    static DesktopPlatform detect(String name, String arch) throws IOException {
        String nameLower = name.toLowerCase(Locale.ROOT);
        String os = nameLower.startsWith("windows") ? "windows"
                : nameLower.startsWith("mac") || nameLower.startsWith("darwin") ? "darwin"
                : nameLower.startsWith("linux") ? "linux" : null;
        String cpu = switch (arch.toLowerCase(Locale.ROOT)) {
            case "amd64", "x86_64", "x64" -> "amd64";
            case "arm64", "aarch64" -> "arm64";
            default -> null;
        };
        if (os == null || cpu == null) throw new IOException("Unsupported desktop platform: " + name + " / " + arch);
        return new DesktopPlatform(os + "-" + cpu);
    }

    boolean windows() { return id.startsWith("windows-"); }

    String executable(String name) { return windows() ? name + ".exe" : name; }

    boolean executableFile(Path path) {
        return Files.isRegularFile(path) && (windows() || Files.isExecutable(path));
    }

    static String environment(Map<String, String> environment, String key) {
        return environment.entrySet().stream()
                .filter(entry -> entry.getKey().equalsIgnoreCase(key))
                .map(Map.Entry::getValue).findFirst().orElse("");
    }

    Path findInPath(String path, String name) {
        for (String entry : path.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
            try {
                String directory = entry.strip();
                if (directory.length() >= 2 && directory.charAt(0) == '"' &&
                        directory.charAt(directory.length() - 1) == '"') {
                    directory = directory.substring(1, directory.length() - 1);
                }
                Path base = Path.of(directory);
                if (!base.isAbsolute()) continue;
                Path candidate = base.resolve(name);
                if (executableFile(candidate)) return candidate;
            } catch (InvalidPathException ignored) {
                // Ignore malformed ambient PATH entries without searching the working directory.
            }
        }
        return null;
    }

    public Path git() throws IOException {
        String executable = executable("git");
        String override = System.getProperty("projections.git.path", "");
        if (!override.isBlank()) {
            try {
                Path path = Path.of(override);
                if (path.isAbsolute() && executableFile(path)) return path;
            } catch (InvalidPathException ignored) {
                // The error below names the setting to correct.
            }
            throw new IOException("Set projections.git.path to an absolute path to the Git executable.");
        }
        var env = System.getenv();
        Path found = findInPath(environment(env, "PATH"), executable);
        if (found != null) return found;
        if (windows()) {
            for (String key : List.of("ProgramFiles", "ProgramFiles(x86)", "LOCALAPPDATA")) {
                String base = environment(env, key);
                if (base.isBlank()) continue;
                Path candidate = Path.of(base).resolve(key.equals("LOCALAPPDATA") ? "Programs/Git/cmd" : "Git/cmd")
                        .resolve(executable);
                if (executableFile(candidate)) return candidate;
            }
        } else {
            found = findInPath("/usr/bin:/usr/local/bin:/opt/homebrew/bin", executable);
            if (found != null) return found;
        }
        throw new IOException("Git was not found. Install Git or set the projections.git.path IDE VM option.");
    }
}
