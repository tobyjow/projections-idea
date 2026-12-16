package com.tobyjow.projections.ui;

import com.google.gson.Gson;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.vcs.FileStatus;
import com.intellij.ui.JBColor;
import java.awt.Color;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.UIManager;

final class ViewerPage {
    private static final Gson JSON = new Gson();
    private static final String MOUNT = "transport: GAe(t), assets: KAe(t, r), chrome: \"none\"";
    private static final String FRAME_HEAD = "n.content = $G, r.head.prepend(n)";
    private static final String NO_LINKS = "a[href^='http:'],a[href^='https:'],a[href^='//']{display:none!important}";
    private static final Map<String,String> CHINESE = translations();
    private static final Pattern LABELS = Pattern.compile("\"(?:" + CHINESE.keySet().stream()
            .map(Pattern::quote).collect(java.util.stream.Collectors.joining("|")) + ")\"");

    private ViewerPage() {}

    record Theme(String colorMode, String accent, Map<String,String> tokens) {}

    static Theme ideaTheme() {
        boolean light = JBColor.isBright();
        Color panel = ui("Panel.background", light ? new Color(0xf2f3f5) : new Color(0x2b2d30));
        Color ink = ui("Label.foreground", light ? new Color(0x24262a) : new Color(0xe1e3e6));
        Color canvas = EditorColorsManager.getInstance().getGlobalScheme().getDefaultBackground();
        Color border = ui("Component.borderColor", mix(panel, ink, .22));
        Color accent = ui("Component.focusColor", ui("List.selectionBackground", new Color(0x3574d4)));
        Color raised = ui("PopupMenu.background", panel);
        Color accentInk = light ? new Color(0x182132) : Color.WHITE;
        var tokens = new LinkedHashMap<String, String>();
        color(tokens, "fg", ink);
        color(tokens, "fg-muted", mix(canvas, ink, .68));
        color(tokens, "fg-subtle", mix(canvas, ink, .62));
        color(tokens, "fg-on-emphasis", accentInk);
        color(tokens, "bg", panel);
        color(tokens, "bg-subtle", mix(panel, ink, .055));
        color(tokens, "bg-inset", canvas);
        color(tokens, "bg-overlay", raised);
        color(tokens, "border", border);
        color(tokens, "border-muted", mix(panel, border, .62));
        color(tokens, "border-emphasis", mix(border, ink, .25));
        color(tokens, "divider", mix(border, ink, .28));
        color(tokens, "surface-canvas", canvas);
        color(tokens, "surface-raised", raised);
        color(tokens, "surface-header", panel);
        color(tokens, "surface-inset", mix(canvas, ink, .045));
        color(tokens, "accent", accent);
        color(tokens, "accent-emphasis", accent);
        color(tokens, "accent-muted", mix(canvas, accent, .15));
        color(tokens, "focus", accent);
        color(tokens, "highlight", mix(canvas, accent, .23));
        state(tokens, "added", FileStatus.ADDED.getColor(), canvas, light ? 0x24704b : 0x77c597);
        state(tokens, "removed", FileStatus.DELETED.getColor(), canvas, light ? 0x9e3837 : 0xe28683);
        state(tokens, "modified", FileStatus.MODIFIED.getColor(), canvas, light ? 0x285ea3 : 0x87ace6);
        state(tokens, "moved", accent, canvas, 0x537aaf);
        return new Theme(light ? "light" : "dark", hex(accent), Map.copyOf(tokens));
    }

    static Path prepare(Path comparison, Theme theme, boolean chinese) throws IOException {
        String tag = Integer.toUnsignedString(theme.hashCode(), 16) + (chinese ? "-zh" : "-en");
        Path file = comparison.resolveSibling("idea-view-" + tag + ".html");
        if (Files.isRegularFile(file)) return file;
        Files.writeString(file, adapt(Files.readString(comparison), theme, chinese));
        return file;
    }

    static boolean compatible(String html) {
        return html.contains(MOUNT) && html.contains(FRAME_HEAD) && html.contains("</head>");
    }

    static String adapt(String html, Theme theme, boolean chinese) throws IOException {
        if (!compatible(html)) {
            throw new IOException("The bundled viewer export format changed.");
        }
        String themed = html.replace(MOUNT, MOUNT + ", host: (() => { const ideaTheme = " + JSON.toJson(theme)
                + "; return { theme: { get: () => ideaTheme, subscribe: () => () => {} }, openExternal: () => {} }; })()");
        var frameCss = new StringBuilder(":root{color-scheme:").append(theme.colorMode()).append(';');
        theme.tokens().forEach((name, value) ->
                frameCss.append("--projections-").append(name).append(':').append(value).append("!important;"));
        frameCss.append('}').append(NO_LINKS);
        themed = themed.replace(FRAME_HEAD, FRAME_HEAD
                + ", (() => { const css = r.createElement('style'); css.textContent = "
                + JSON.toJson(frameCss.toString()) + "; r.head.appendChild(css); })()");
        String style = "<style>:root{color-scheme:" + theme.colorMode() + ";background:" +
                theme.tokens().get("color-bg") + ";color:" + theme.tokens().get("color-fg") + "}"
                + viewerCss(theme) + NO_LINKS + "</style>";
        int endHead = themed.indexOf("</head>");
        if (endHead < 0) throw new IOException("The bundled viewer is missing its document head.");
        themed = themed.substring(0, endHead) + style + themed.substring(endHead);
        if (chinese) {
            themed = themed.replaceFirst("<html(?: lang=\"[^\"]+\")?>", "<html lang=\"zh-CN\">");
            themed = LABELS.matcher(themed).replaceAll(match ->
                    Matcher.quoteReplacement(JSON.toJson(CHINESE.get(match.group().substring(1, match.group().length() - 1)))));
        }
        return themed;
    }

    private static String viewerCss(Theme theme) {
        var aliases = Map.ofEntries(
                Map.entry("background", "bg"), Map.entry("foreground", "fg"),
                Map.entry("card", "surface-raised"), Map.entry("card-foreground", "fg"),
                Map.entry("popover", "bg-overlay"), Map.entry("popover-foreground", "fg"),
                Map.entry("muted", "bg-subtle"), Map.entry("muted-foreground", "fg-muted"),
                Map.entry("primary", "accent"), Map.entry("primary-foreground", "fg-on-emphasis"),
                Map.entry("accent", "accent-muted"), Map.entry("accent-foreground", "fg"),
                Map.entry("border", "border"), Map.entry("control-border", "border-emphasis"),
                Map.entry("input", "border"), Map.entry("ring", "focus"),
                Map.entry("secondary", "surface-inset"), Map.entry("secondary-foreground", "fg"),
                Map.entry("divider", "divider"), Map.entry("summary-surface", "surface-header"),
                Map.entry("legend-surface", "surface-raised"),
                Map.entry("surface-canvas", "surface-canvas"), Map.entry("surface-raised", "surface-raised"),
                Map.entry("surface-header", "surface-header"), Map.entry("surface-inset", "surface-inset"));
        var css = new StringBuilder(".pj-root{");
        aliases.forEach((variable, name) -> {
            String value = theme.tokens().get("color-" + name);
            if (value != null) css.append("--pj-").append(variable).append(':').append(value).append("!important;");
        });
        for (String state : new String[]{"added", "removed", "modified", "moved"}) {
            for (String suffix : new String[]{"", "-muted", "-border"}) {
                String key = state + suffix;
                String value = theme.tokens().get("color-" + key);
                if (value != null) css.append("--pj-").append(key).append(':').append(value).append("!important;");
            }
        }
        return css.append('}').toString();
    }

    private static Map<String,String> translations() {
        var properties = new Properties();
        try (var input = ViewerPage.class.getResourceAsStream("/messages/Viewer_zh.properties")) {
            if (input == null) throw new IOException("Missing viewer translations.");
            properties.load(new java.io.InputStreamReader(input, StandardCharsets.UTF_8));
        } catch (IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
        var result = new LinkedHashMap<String,String>();
        properties.stringPropertyNames().forEach(key -> result.put(key, properties.getProperty(key)));
        return Map.copyOf(result);
    }

    private static Color ui(String key, Color fallback) {
        Color color = UIManager.getColor(key);
        return color == null ? fallback : color;
    }

    private static Color mix(Color from, Color to, double amount) {
        double rest = 1 - amount;
        return new Color((int)Math.round(from.getRed()*rest + to.getRed()*amount),
                (int)Math.round(from.getGreen()*rest + to.getGreen()*amount),
                (int)Math.round(from.getBlue()*rest + to.getBlue()*amount));
    }

    private static void state(Map<String,String> tokens, String name, Color color, Color canvas, int fallback) {
        Color effective = color == null ? new Color(fallback) : color;
        color(tokens, name, effective);
        color(tokens, name + "-emphasis", effective);
        color(tokens, name + "-border", effective);
        color(tokens, name + "-muted", mix(canvas, effective, .15));
        color(tokens, name + "-inset", mix(canvas, effective, .21));
        color(tokens, name + "-highlight", mix(canvas, effective, .31));
    }

    private static void color(Map<String,String> tokens, String key, Color value) {
        tokens.put("color-" + key, hex(value));
    }

    private static String hex(Color color) { return String.format(Locale.ROOT, "#%06x", color.getRGB() & 0xffffff); }
}
