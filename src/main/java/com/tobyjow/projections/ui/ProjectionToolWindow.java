package com.tobyjow.projections.ui;

import com.intellij.ide.BrowserUtil;
import com.intellij.ide.impl.TrustedProjects;
import com.intellij.ide.ui.LafManagerListener;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.content.ContentFactory;
import com.intellij.util.ui.JBUI;
import com.tobyjow.projections.compare.Comparison.Engine;
import com.tobyjow.projections.compare.Comparison.Target;
import com.tobyjow.projections.compare.Comparison;
import com.tobyjow.projections.compare.GraphCatalog;
import com.tobyjow.projections.compare.ProjectionWorkflow;
import com.tobyjow.projections.compare.RevisionRange;
import com.tobyjow.projections.git.Revision;
import com.tobyjow.projections.i18n.ProjectionMessages;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.*;
import org.jetbrains.annotations.NotNull;
import static com.tobyjow.projections.i18n.ProjectionMessages.text;

public final class ProjectionToolWindow implements ToolWindowFactory {
    @Override
    public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
        var panel = new Panel(project);
        var content = ContentFactory.getInstance().createContent(panel, "", false);
        content.setDisposer(panel);
        toolWindow.getContentManager().addContent(content);
        SwingUtilities.invokeLater(panel::start);
    }

    private record View(String label, Target target) {
        static final View JAVA = new View(text("view.java"), new Target("java-packages", Engine.JAVA, true));
        static final View MAVEN = new View(text("view.maven"), new Target("maven-dependencies", Engine.MAVEN, true));

        @Override
        public String toString() { return label; }
    }

    private static final class Panel extends JPanel implements Disposable {
        private final Project project;
        private final Path root;
        private final JBList<GalleryType> views = new JBList<>(GalleryType.values());
        private final java.util.Map<GalleryType,List<View>> byType = new java.util.EnumMap<>(GalleryType.class);
        private final ComboBox<View> variant = new ComboBox<>();
        private final JBSplitter split = new JBSplitter(false, 0.19f);
        private final JBSplitter stageSplit = new JBSplitter(false, 0.76f);
        private final JPanel details = new JPanel();
        private final JPanel sidebar = new JPanel(new BorderLayout());
        private final Timer rangeTimer = new Timer(240, event -> compare());
        private final java.util.LinkedHashMap<Comparison, Path> previews =
                new java.util.LinkedHashMap<>(8, 0.75f, true);
        private static final Revision WORKTREE = new Revision(RevisionRange.WORKING_TREE, text("working.tree"));
        private final JButton refresh = new JButton(com.intellij.icons.AllIcons.Actions.Refresh);
        private final JButton browser = new JButton("↗");
        private boolean hasJava;
        private boolean hasMaven;
        private List<GraphCatalog.Entry> catalog = List.of();
        private final CommitPicker before = new CommitPicker(text("before"));
        private final CommitPicker after = new CommitPicker(text("after"));
        private final JButton compare = new JButton(text("compare"));
        private final JBLabel status = new JBLabel();
        private final CardLayout cards = new CardLayout();
        private final JPanel body = new JPanel(cards);
        private final JBLabel empty = new JBLabel("", SwingConstants.CENTER);
        private final JPanel previewPanel = new JPanel(new BorderLayout());
        private Consumer<Path> preview;
        private boolean previewInitialized;
        private boolean busy;
        private boolean loadingCatalog;
        private boolean started;
        private boolean recheckPending;
        private boolean recheckRunning;
        private volatile ProgressIndicator updater;
        private long previewGeneration;
        private volatile boolean disposed;
        private volatile ProgressIndicator running;
        private Path current;

        Panel(Project project) {
            super(new BorderLayout());
            this.project = project;
            root = project.getBasePath() == null ? null : Path.of(project.getBasePath());
            var title = new JBLabel("Projection types");
            title.setLabelFor(views);
            title.setBorder(JBUI.Borders.empty(10, 12, 6, 12));
            views.getAccessibleContext().setAccessibleName("Projection types");
            views.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            views.setCellRenderer((list, view, index, selected, focused) -> {
                var row = new JPanel();
                row.setLayout(new BoxLayout(row, BoxLayout.Y_AXIS));
                row.setBorder(JBUI.Borders.empty(6, 10));
                row.setBackground(selected ? list.getSelectionBackground() : list.getBackground());
                var name = new JBLabel(view.title());
                name.setForeground(selected ? list.getSelectionForeground() : list.getForeground());
                var detail = new JBLabel(view.stack());
                var muted = UIManager.getColor("Label.infoForeground");
                detail.setForeground(selected || muted == null ? name.getForeground() : muted);
                name.setAlignmentX(LEFT_ALIGNMENT);
                detail.setAlignmentX(LEFT_ALIGNMENT);
                row.add(name);
                if (!detail.getText().isEmpty()) row.add(detail);
                row.getAccessibleContext().setAccessibleName(
                        detail.getText().isEmpty() ? name.getText() : name.getText() + ", " + detail.getText());
                return row;
            });
            var choices = new JBScrollPane(views);
            choices.setBorder(JBUI.Borders.empty());
            sidebar.add(title, BorderLayout.NORTH);
            sidebar.add(choices, BorderLayout.CENTER);
            sidebar.setMinimumSize(JBUI.size(132, 70));

            var rangeRow = new JPanel(new java.awt.GridBagLayout());
            rangeRow.setBorder(JBUI.Borders.empty(6, 8));
            var beforeLabel = new JBLabel(text("before"));
            beforeLabel.setLabelFor(before);
            var afterLabel = new JBLabel(text("after"));
            afterLabel.setLabelFor(after);
            addRangeControl(rangeRow, beforeLabel, 0, false);
            addRangeControl(rangeRow, before, 1, true);
            addRangeControl(rangeRow, afterLabel, 2, false);
            addRangeControl(rangeRow, after, 3, true);
            addRangeControl(rangeRow, compare, 4, false);
            addRangeControl(rangeRow, refresh, 5, false);
            addRangeControl(rangeRow, browser, 6, false);
            refresh.setToolTipText(text("menu.refresh"));
            refresh.getAccessibleContext().setAccessibleName(text("menu.refresh"));
            browser.setToolTipText(text("menu.browser"));
            browser.getAccessibleContext().setAccessibleName(text("menu.browser"));

            variant.getAccessibleContext().setAccessibleName(text("variant"));
            variant.setToolTipText(text("variant.hint"));
            variant.addActionListener(event -> {
                if (!busy) { refreshDetails(); showSelectedGraph(); }
            });
            body.add(empty, "message");
            body.add(previewPanel, "preview");
            var stage = new JPanel(new BorderLayout());
            var stageHeader = new JPanel(new BorderLayout());
            stageHeader.add(rangeRow, BorderLayout.NORTH);
            var variants = new JPanel(new BorderLayout());
            variants.setBorder(JBUI.Borders.empty(0, 8, 4, 8));
            variants.add(variant, BorderLayout.WEST);
            stageHeader.add(variants, BorderLayout.SOUTH);
            stage.add(stageHeader, BorderLayout.NORTH);
            stage.add(body, BorderLayout.CENTER);
            status.setBorder(JBUI.Borders.empty(4, 8));
            stage.add(status, BorderLayout.SOUTH);
            stage.setMinimumSize(JBUI.size(220, 70));
            details.setLayout(new BoxLayout(details, BoxLayout.Y_AXIS));
            details.setBorder(JBUI.Borders.empty(13, 14));
            var detailScroll = new JBScrollPane(details,
                    ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            detailScroll.setMinimumSize(JBUI.size(155, 60));
            detailScroll.setBorder(JBUI.Borders.empty());
            stageSplit.setFirstComponent(stage);
            stageSplit.setSecondComponent(detailScroll);
            split.setFirstComponent(sidebar);
            split.setSecondComponent(stageSplit);
            add(split, BorderLayout.CENTER);

            compare.addActionListener(event -> compare(false));
            rangeTimer.setRepeats(false);
            before.exclude(after::getSelectedItem);
            after.exclude(before::getSelectedItem);
            before.onChanged(this::rangeEdited);
            after.onChanged(this::rangeEdited);
            refresh.addActionListener(event -> loadRevisions(false));
            browser.addActionListener(event -> openViewer());
            views.addListSelectionListener(event -> {
                if (!busy && !event.getValueIsAdjusting()) {
                    selectCategory(null);
                    showSelectedGraph();
                }
            });
            ApplicationManager.getApplication().getMessageBus().connect(this)
                    .subscribe(LafManagerListener.TOPIC, manager -> SwingUtilities.invokeLater(() -> {
                        if (!disposed && current != null && preview != null) showPreview(current);
                    }));
            addHierarchyListener(event -> {
                if ((event.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 &&
                        isShowing() && started && !disposed) {
                    recheckPending = true;
                    checkAfterReopen();
                }
            });
            loadViews();
            configureControls();
        }

        private void checkAfterReopen() {
            if (!recheckPending || recheckRunning || loadingCatalog || disposed) return;
            recheckPending = false;
            recheckRunning = true;
            new Task.Backgroundable(project, text("job.cli.check"), true) {
                @Override
                public void run(@NotNull ProgressIndicator indicator) {
                    Path directory = null;
                    updater = indicator;
                    try {
                        if (disposed) return;
                        directory = Files.createTempDirectory("projections-cli-check-");
                        if (ProjectionWorkflow.checkCliUpdate(directory, ViewerPage::compatible, indicator)) {
                            SwingUtilities.invokeLater(() -> {
                                if (!disposed) invalidateStoredPreviews();
                            });
                        }
                    } catch (IOException ignored) {
                        // The active CLI remains usable if the update cannot start.
                    } finally {
                        updater = null;
                        if (directory != null) deleteDirectory(directory);
                    }
                }

                @Override
                public void onFinished() {
                    recheckRunning = false;
                    checkAfterReopen();
                }
            }.queue();
        }

        private void invalidateStoredPreviews() {
            previewGeneration++;
            for (Path path : previews.values()) {
                if (!path.equals(current)) deleteDirectory(path.getParent());
            }
            previews.clear();
        }

        private static void addRangeControl(JPanel row, JComponent control, int position, boolean stretch) {
            var constraints = new java.awt.GridBagConstraints();
            constraints.gridx = position;
            constraints.weightx = stretch ? 1 : 0;
            constraints.fill = stretch ? java.awt.GridBagConstraints.HORIZONTAL : java.awt.GridBagConstraints.NONE;
            constraints.insets = JBUI.insets(0, 0, 0, position == 6 ? 0 : 6);
            if (stretch) control.setMinimumSize(new java.awt.Dimension(JBUI.scale(72), control.getPreferredSize().height));
            row.add(control, constraints);
        }

        private void refreshDetails() {
            GalleryType type = views.getSelectedValue();
            details.removeAll();
            if (type != null) {
                View selected = selectedView();
                detailHeading(type.stack(), false);
                detailHeading(type.title(), true);
                detailText(type.summary());
                detailHeading(text("section.how"), false);
                detailText(type.generation());
                detailHeading(text("section.use"), false);
                detailText(type.use());
                detailHeading(text("section.repo"), false);
                detailText(selected != null ? text("repo.available", selected.label())
                        : type == GalleryType.REPOSITORY ? text("repo.map.disabled")
                        : type == GalleryType.DATA ? text("repo.no.data") : text("repo.no.match"));
                if (type == GalleryType.SERVICES && selected == null && hasBuild()) {
                    var spring = new JButton(text("menu.spring"));
                    spring.setAlignmentX(LEFT_ALIGNMENT);
                    spring.addActionListener(event -> addSpringView());
                    details.add(spring);
                }
            }
            details.revalidate();
            details.repaint();
        }

        private void detailHeading(String text, boolean large) {
            var label = new JBLabel(text);
            var font = label.getFont();
            label.setFont(font.deriveFont(java.awt.Font.BOLD, font.getSize2D() + (large ? 3 : 0)));
            label.setAlignmentX(LEFT_ALIGNMENT);
            details.add(label);
            details.add(Box.createVerticalStrut(JBUI.scale(6)));
        }

        private void detailText(String text) {
            var description = new JTextArea(text);
            description.setFont(UIManager.getFont("Label.font"));
            description.setLineWrap(true);
            description.setWrapStyleWord(true);
            description.setEditable(false);
            description.setFocusable(false);
            description.setOpaque(false);
            description.setAlignmentX(LEFT_ALIGNMENT);
            description.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, JBUI.scale(90)));
            details.add(description);
            details.add(Box.createVerticalStrut(JBUI.scale(12)));
        }

        private void rangeEdited() {
            if (busy || before.getSelectedItem() == null || after.getSelectedItem() == null) return;
            clearPreview();
            configureControls();
            if (isStatic(selectedView())) {
                message(text("status.updating"));
                rangeTimer.restart();
            } else {
                rangeTimer.stop();
                message(text("status.compare"));
            }
        }

        private void showSelectedGraph() {
            if (isStatic(selectedView())) compare();
            else {
                clearPreview();
                message(selectedView() == null
                        ? text("repo.no.graph")
                        : text("status.generate"));
            }
        }

        private boolean hasBuild() {
            return root != null && List.of("pom.xml", "build.gradle", "build.gradle.kts").stream()
                    .anyMatch(name -> Files.isRegularFile(root.resolve(name)));
        }

        private Path themedViewer() throws IOException {
            return ViewerPage.prepare(current, ViewerPage.ideaTheme(), ProjectionMessages.chinese());
        }

        private void openViewer() {
            if (current == null) return;
            try {
                BrowserUtil.browse(themedViewer().toUri());
            } catch (IOException error) {
                message(text("status.theme.error"));
            }
        }

        void start() {
            if (disposed) return;
            if (root == null || !Files.exists(root.resolve(".git"))) {
                message(text("status.no.git"));
                return;
            }
            started = true;
            loadRevisions(true);
        }

        private void loadRevisions(boolean initial) {
            if (root == null || busy) return;
            rangeTimer.stop();
            if (!initial) {
                clearPreview();
                for (Path path : previews.values()) deleteDirectory(path.getParent());
                previews.clear();
            }
            recheckPending = true;
            run(text("job.history"), (dir, indicator) -> ProjectionWorkflow.history(root, dir, indicator), history -> {
                List<Revision> items = history.items();
                hasJava = history.javaSources();
                hasMaven = history.mavenSources();
                Object oldBefore = before.getSelectedItem();
                Object oldAfter = after.getSelectedItem();
                busy = true;
                before.setModel(new DefaultComboBoxModel<>(items.toArray(Revision[]::new)));
                var endings = new DefaultComboBoxModel<Revision>();
                endings.addElement(WORKTREE);
                items.forEach(endings::addElement);
                after.setModel(endings);
                if (!items.isEmpty()) {
                    before.setSelectedItem(oldBefore != null && items.contains(oldBefore) ? oldBefore : items.get(Math.min(1, items.size() - 1)));
                    after.setSelectedItem(WORKTREE.equals(oldAfter) || (oldAfter != null && items.contains(oldAfter)) ? oldAfter
                            : items.size() > 1 ? items.getFirst() : WORKTREE);
                }
                if (Revision.same(before.getSelectedItem(), after.getSelectedItem())) {
                    after.setSelectedItem(WORKTREE);
                }
                busy = false;
                loadCatalog(initial);
            }, null);
        }

        private void loadCatalog(boolean initial) {
            run(text("job.catalog"), (dir, indicator) -> ProjectionWorkflow.catalog(root, dir, indicator), entries -> {
                catalog = entries;
                loadViews();
                if (initial && hasJava) {
                    busy = true;
                    views.setSelectedValue(GalleryType.ARCHITECTURE, true);
                    selectCategory(View.JAVA);
                    busy = false;
                    configureControls();
                }
                if (before.getItemCount() == 0) message(text("status.none"));
                else showSelectedGraph();
            }, null, true);
        }

        private View selectedView() { return (View) variant.getSelectedItem(); }

        private boolean isStatic(View view) {
            return view != null && view.target().automatic();
        }

        private void loadViews() {
            View prior = selectedView();
            GalleryType category = views.getSelectedValue();
            boolean wasBusy = busy;
            busy = true;
            byType.clear();
            if (hasJava) addView(GalleryType.ARCHITECTURE, View.JAVA);
            if (hasMaven) addView(GalleryType.PACKAGES, View.MAVEN);
            for (var entry : catalog) addView(GalleryType.from(entry), new View(entry.title(), new Target(entry.id(), Engine.CLI, !entry.requiresTrust())));
            if (category == null || !byType.containsKey(category)) {
                if (hasJava) category = GalleryType.ARCHITECTURE;
                else if (hasMaven) category = GalleryType.PACKAGES;
                else if (byType.containsKey(GalleryType.INFRA)) category = GalleryType.INFRA;
                else category = byType.keySet().stream().findFirst().orElse(GalleryType.ARCHITECTURE);
            }
            views.setSelectedValue(category, true);
            selectCategory(prior);
            views.repaint();
            busy = wasBusy;
            configureControls();
        }

        private void addView(GalleryType type, View view) {
            byType.computeIfAbsent(type, ignored -> new java.util.ArrayList<>()).add(view);
        }

        private void selectCategory(View preferred) {
            GalleryType type = views.getSelectedValue();
            List<View> choices = type == null ? List.of() : byType.getOrDefault(type, List.of());
            boolean wasBusy = busy;
            busy = true;
            variant.setModel(new DefaultComboBoxModel<>(choices.toArray(View[]::new)));
            if (preferred != null && choices.contains(preferred)) variant.setSelectedItem(preferred);
            variant.setVisible(choices.size() > 1);
            busy = wasBusy;
            refreshDetails();
            configureControls();
        }

        private void configureControls() {
            boolean gitProject = root != null && Files.exists(root.resolve(".git"));
            boolean ready = !busy && gitProject;
            boolean canPick = gitProject && (ready || loadingCatalog);
            compare.setEnabled(ready && selectedView() != null && before.getSelectedItem() != null
                    && after.getSelectedItem() != null && !Revision.same(before.getSelectedItem(), after.getSelectedItem()));
            views.setEnabled(!busy);
            variant.setEnabled(!busy);
            before.setEnabled(canPick && before.getItemCount() > 0);
            after.setEnabled(canPick && after.getItemCount() > 0);
            refresh.setEnabled(ready);
            browser.setEnabled(!busy);
            browser.setVisible(current != null);
        }

        private void addSpringView() {
            if (root == null || busy) return;
            if (!TrustedProjects.isTrusted(project)) {
                status.setText(text("status.trust.add"));
                return;
            }
            if (Messages.showYesNoDialog(project,
                    text("dialog.add.body"),
                    text("dialog.add.title"), Messages.getQuestionIcon()) != Messages.YES) return;
            run(text("job.spring"), (dir, indicator) -> {
                ProjectionWorkflow.addSpringView(root, dir, indicator);
                return null;
            }, ignored -> {
                if (catalog.stream().noneMatch(entry -> entry.id().equals("spring-beans"))) {
                    var updated = new java.util.ArrayList<>(catalog);
                    updated.add(new GraphCatalog.Entry("spring-beans", text("view.spring"), "dependency-injection", true));
                    catalog = List.copyOf(updated);
                }
                loadViews();
                busy = true;
                views.setSelectedValue(GalleryType.SERVICES, true);
                selectCategory(new View(text("view.spring"), new Target("spring-beans", Engine.CLI, false)));
                busy = false;
                configureControls();
                message(text("status.spring.added"));
            }, null);
        }

        private void compare() { compare(true); }

        private void compare(boolean reuse) {
            rangeTimer.stop();
            if (disposed || busy || root == null) return;
            View view = selectedView();
            Revision base = before.getSelectedItem();
            Revision head = after.getSelectedItem();
            if (view == null || base == null || head == null) return;
            if (Revision.same(base, head)) {
                message(text("status.different"));
                return;
            }
            try {
                var selection = new Comparison(view.target(), new RevisionRange(base.id(), head.id()), false);
                Path saved = reuse && selection.cacheable() ? previews.get(selection) : null;
                if (saved != null && Files.isRegularFile(saved)) {
                    showPreview(saved);
                    return;
                }
                clearPreview();
                runComparison(selection);
            } catch (IllegalArgumentException error) {
                message(error.getMessage());
            }
        }

        private void runComparison(Comparison selection) {
            Engine engine = selection.target().engine();
            String sdkHome = null;
            if (engine == Engine.CLI && selection.trusted()) {
                var sdk = ProjectRootManager.getInstance(project).getProjectSdk();
                sdkHome = sdk == null ? null : sdk.getHomePath();
            }
            String javaHome = sdkHome;
            String title = switch (engine) {
                case JAVA -> text("job.java");
                case MAVEN -> text("job.maven");
                case CLI -> text("job.compare", selection.target().id());
            };
            long generation = previewGeneration;
            run(title, (dir, indicator) -> ProjectionWorkflow.compare(root, selection, dir, javaHome, indicator),
                    file -> showGenerated(selection, file, generation), engine == Engine.CLI ? selection : null);
        }

        private void showGenerated(Comparison selection, Path file, long generation) {
            if (generation == previewGeneration && selection.cacheable()) {
                Path replaced = previews.put(selection, file);
                if (replaced != null) deleteDirectory(replaced.getParent());
                while (previews.size() > 4) deleteDirectory(previews.pollFirstEntry().getValue().getParent());
            }
            showPreview(file);
        }

        private void showPreview(Path file) {
            if (current != null && !current.equals(file)) clearPreview();
            current = file;
            if (!previewInitialized) {
                previewInitialized = true;
                try {
                    preview = EmbeddedPreview.create(this,
                            component -> previewPanel.add(component, BorderLayout.CENTER));
                } catch (LinkageError unsupported) {
                    preview = null;
                }
            }
            if (preview == null) {
                message(text("status.browser"));
            } else {
                try {
                    preview.accept(themedViewer());
                } catch (IOException error) {
                    message(text("status.theme.error"));
                    return;
                }
                cards.show(body, "preview");
                status.setText(selectedView() == View.MAVEN ? text("status.maven")
                        : selectedView() == View.JAVA ? text("status.java") : text("status.ready"));
            }
            configureControls();
        }

        private void message(String text) {
            empty.setText(text);
            cards.show(body, "message");
            status.setText("");
            status.setToolTipText(null);
        }

        private void clearPreview() {
            if (current != null && !previews.containsValue(current)) deleteDirectory(current.getParent());
            current = null;
            browser.setVisible(false);
        }

        @FunctionalInterface
        private interface Job<T> {
            T execute(Path dir, ProgressIndicator indicator) throws Exception;
        }

        private <T> void run(String title, Job<T> job, Consumer<T> done, Comparison approvalCandidate) {
            run(title, job, done, approvalCandidate, false);
        }

        private <T> void run(String title, Job<T> job, Consumer<T> done, Comparison approvalCandidate,
                             boolean catalogOnly) {
            busy = true;
            loadingCatalog = catalogOnly;
            configureControls();
            status.setText(title + "…");
            if (current == null) message(title + "…");
            new Task.Backgroundable(project, title, true) {
                private Path directory;
                private T result;
                private String error;

                @Override
                public void run(@NotNull ProgressIndicator indicator) {
                    running = indicator;
                    try {
                        if (disposed) throw new ProcessCanceledException();
                        directory = Files.createTempDirectory("projections-idea-");
                        result = job.execute(directory, indicator);
                    } catch (ProcessCanceledException cancelled) {
                        throw cancelled;
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new ProcessCanceledException();
                    } catch (Exception failure) {
                        error = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
                    } finally {
                        running = null;
                        if (directory != null && !(result instanceof Path)) deleteDirectory(directory);
                    }
                }

                @Override
                public void onSuccess() {
                    if (disposed) {
                        if (result instanceof Path file) deleteDirectory(file.getParent());
                        return;
                    }
                    busy = false;
                    loadingCatalog = false;
                    if (catalogOnly && error != null) {
                        catalog = List.of();
                        loadViews();
                    }
                    configureControls();
                    if (error == null) {
                        done.accept(result);
                    } else if (approvalCandidate != null && !approvalCandidate.trusted()
                            && error.contains("Explicit --trust is required")
                            && TrustedProjects.isTrusted(project)) {
                        message(text("status.trust"));
                        if (Messages.showYesNoDialog(project,
                                text("dialog.trust.body"),
                                text("dialog.trust.title"), Messages.getWarningIcon()) == Messages.YES) {
                            Panel.this.runComparison(approvalCandidate.withApproval());
                        } else {
                            message(text("status.no.run"));
                        }
                    } else {
                        message(text("status.error"));
                        status.setText(error.lines().findFirst().orElse(text("status.unknown")));
                        status.setToolTipText(error);
                    }
                    checkAfterReopen();
                }

                @Override
                public void onCancel() {
                    if (result instanceof Path file) deleteDirectory(file.getParent());
                    if (!disposed) {
                        busy = false;
                        loadingCatalog = false;
                        if (catalogOnly) {
                            catalog = List.of();
                            loadViews();
                        }
                        configureControls();
                        message(text("status.cancel"));
                        checkAfterReopen();
                    }
                }
            }.queue();
        }

        @Override
        public void dispose() {
            disposed = true;
            rangeTimer.stop();
            ProgressIndicator indicator = running;
            if (indicator != null) indicator.cancel();
            ProgressIndicator update = updater;
            if (update != null) update.cancel();
            clearPreview();
            for (Path path : previews.values()) deleteDirectory(path.getParent());
            previews.clear();
        }

        private static void deleteDirectory(Path dir) {
            try (var paths = Files.walk(dir)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            } catch (IOException ignored) {
                dir.toFile().deleteOnExit();
            }
        }
    }
}
