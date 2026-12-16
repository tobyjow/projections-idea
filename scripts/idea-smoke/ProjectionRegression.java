package test;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.StartupActivity;
import com.intellij.openapi.wm.ToolWindowManager;
import org.jetbrains.annotations.NotNull;

import javax.swing.JButton;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;

public final class ProjectionRegression implements StartupActivity.DumbAware {
    private int stage;
    private int ticks;
    private Path first;

    @Override
    public void runActivity(@NotNull Project project) {
        if (project.getBasePath() == null || !project.getBasePath().endsWith("/idea-regression/repo")) return;
        SwingUtilities.invokeLater(() -> new Timer(250, e -> sample(project, (Timer) e.getSource())).start());
    }

    private void sample(Project project, Timer timer) {
        try {
            require(++ticks < 160, "Timed out at stage " + stage);
            var tool = ToolWindowManager.getInstance(project).getToolWindow("Projections");
            if (tool == null) return;
            if (stage == 0) {
                stage++;
                tool.activate(null);
                return;
            }
            var content = tool.getContentManager().getContent(0);
            if (content == null) return;
            var panel = content.getComponent();
            var refresh = (JButton) field(panel, "refresh");
            Path current = (Path) field(panel, "current");
            if (stage == 5) {
                var status = (javax.swing.JLabel) field(panel, "status");
                if (refresh.isEnabled() && status.getText().contains("Neither selected revision")) {
                    require(current == null, "Missing POM on both sides kept an old graph");
                    finish(project, timer, "PASS: historical Maven view, committed add/remove, working-tree deletion, both sides absent, refresh and range invalidation.");
                }
                return;
            }
            if (current == null || !Files.isRegularFile(current) || !refresh.isEnabled()) return;
            switch (stage) {
                case 1 -> {
                    assertSnapshots(current, true, false);
                    first = current;
                    refresh.doClick(0);
                    require(field(panel, "current") == null, "Refresh kept the old comparison visible");
                    require(!((JButton) field(panel, "browser")).isVisible(), "Refresh kept the old browser target");
                    stage++;
                }
                case 2 -> {
                    require(!first.equals(current) && Files.notExists(first), "Refresh did not replace the previous artifact");
                    assertSnapshots(current, true, false);
                    clickRevision(field(panel, "before"), 2);
                    require(field(panel, "current") == null, "Range change kept the old comparison visible");
                    clickRevision(field(panel, "after"), 2);
                    first = current;
                    stage++;
                }
                case 3 -> {
                    if (first.equals(current)) return;
                    assertSnapshots(current, false, true);
                    clickRevision(field(panel, "after"), 0);
                    clickRevision(field(panel, "before"), 1);
                    first = current;
                    stage++;
                }
                case 4 -> {
                    if (first.equals(current)) return;
                    assertSnapshots(current, true, false);
                    clickRevision(field(panel, "before"), 2);
                    stage++;
                }
                default -> throw new IllegalStateException("Unexpected stage " + stage);
            }
        } catch (Exception error) {
            finish(project, timer, "FAIL: " + error);
        }
    }

    private static void assertSnapshots(Path comparison, boolean before, boolean after) throws Exception {
        var snapshots = comparison.resolveSibling("renderer");
        String oldGraph = Files.readString(snapshots.resolve("before.json"));
        String newGraph = Files.readString(snapshots.resolve("after.json"));
        require(oldGraph.contains("maven:dependency:demo:fixture") == before, "Unexpected before snapshot: " + oldGraph);
        require(newGraph.contains("maven:dependency:demo:fixture") == after, "Unexpected after snapshot: " + newGraph);
    }

    private static void clickRevision(Object picker, int index) throws Exception {
        Method select = picker.getClass().getDeclaredMethod("setSelectedIndex", int.class);
        select.setAccessible(true);
        select.invoke(picker, index);
    }

    private static Object field(Object object, String name) throws Exception {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static void finish(Project project, Timer timer, String result) {
        timer.stop();
        try {
            Files.writeString(Path.of(project.getBasePath()).resolveSibling("result.txt"), result);
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }
}
