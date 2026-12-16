package com.tobyjow.projections.cli;

import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.openapi.extensions.PluginId;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

public final class ProjectionCli {
    private ProjectionCli() {}

    public static Path bundledBinary() throws IOException {
        var platform = DesktopPlatform.current();
        var plugin = PluginManagerCore.getPlugin(PluginId.getId("com.tobyjow.idea.plugin.projections"));
        if (plugin == null) throw new IOException("Cannot locate the Projections plugin.");
        Path bin = plugin.getPluginPath().resolve("bin");
        Path marker = bin.resolve("platform.txt");
        if (!Files.isRegularFile(marker) || !Files.readString(marker).strip().equals(platform.id())) {
            throw new IOException("Install the Projections ZIP for " + platform.id() + ".");
        }
        Path binary = bin.resolve(platform.executable("projections"));
        if (!Files.isRegularFile(binary)) throw new IOException("The plugin ZIP is missing its bundled CLI.");
        if (!platform.executableFile(binary) && !binary.toFile().setExecutable(true, true)) {
            throw new IOException("Cannot execute the bundled Projections CLI: " + binary);
        }
        return binary;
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
