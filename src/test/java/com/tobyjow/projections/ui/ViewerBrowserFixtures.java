package com.tobyjow.projections.ui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** Apply the actual plugin adapter to the optional browser benchmark's synthetic exports. */
public final class ViewerBrowserFixtures {
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        var theme = new ViewerPage.Theme("dark", "#99aaff", Map.of(
                "color-bg", "#24272b", "color-fg", "#dddddd",
                "color-accent", "#99aaff", "color-surface-canvas", "#202327",
                "color-surface-raised", "#292c31"));
        for (String target : new String[]{"java-packages", "maven-dependencies"}) {
            for (String arm : new String[]{"official", "rebuilt"}) {
                Path directory = root.resolve(target);
                String html = Files.readString(directory.resolve(arm + ".html"));
                Files.writeString(directory.resolve(arm + "-dark-zh.html"), ViewerPage.adapt(html, theme, true));
            }
        }
    }
}
