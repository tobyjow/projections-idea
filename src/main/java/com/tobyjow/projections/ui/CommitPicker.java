package com.tobyjow.projections.ui;

import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.JBUI;
import com.tobyjow.projections.git.Revision;
import java.awt.BorderLayout;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import static com.tobyjow.projections.i18n.ProjectionMessages.text;

final class CommitPicker extends JButton {
    private ComboBoxModel<Revision> model = new DefaultComboBoxModel<>();
    private final String field;
    private Supplier<Revision> excluded = () -> null;
    private Runnable changed = () -> {};

    CommitPicker(String field) {
        super(text("commit.choose") + " ▾");
        this.field = field;
        setHorizontalAlignment(LEFT);
        getAccessibleContext().setAccessibleName(text("commit.aria", field));
        addActionListener(event -> openChooser());
    }

    void exclude(Supplier<Revision> other) { excluded = other; }
    void onChanged(Runnable onChange) { changed = onChange; }
    int getItemCount() { return model.getSize(); }
    Revision getItemAt(int index) { return model.getElementAt(index); }
    Revision getSelectedItem() { return (Revision) model.getSelectedItem(); }

    void setModel(ComboBoxModel<Revision> next) {
        model = next;
        updateLabel();
    }

    void setSelectedIndex(int index) { setSelectedItem(model.getElementAt(index)); }

    void setSelectedItem(Object value) {
        if (Objects.equals(model.getSelectedItem(), value)) return;
        model.setSelectedItem(value);
        updateLabel();
        changed.run();
    }

    private void updateLabel() {
        Revision revision = getSelectedItem();
        setText(revision == null ? text("commit.choose") + " ▾" : compact(revision.title()) + "  ▾");
        setToolTipText(revision == null ? text("commit.search")
                : revision.title() + " (" + revision.id() + ")");
    }

    private record Chooser(JPanel panel, JBTextField query, JBList<Revision> results) {}

    private void openChooser() {
        var popup = new JBPopup[1];
        var chooser = buildChooser(selected -> {
            popup[0].cancel();
            setSelectedItem(selected);
        });
        popup[0] = JBPopupFactory.getInstance().createComponentPopupBuilder(chooser.panel(), chooser.query())
                .setFocusable(true).setRequestFocus(true).setCancelOnClickOutside(true).createPopup();
        popup[0].showUnderneathOf(this);
    }

    private Chooser buildChooser(Consumer<Revision> selectedCommit) {
        var filter = new JBTextField();
        filter.getEmptyText().setText("Search commit hash or message");
        filter.getAccessibleContext().setAccessibleName(text("commit.search.aria", field));
        var choices = new DefaultListModel<Revision>();
        var result = new JBList<>(choices);
        result.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        result.getEmptyText().setText(text("commit.no.results"));
        result.getAccessibleContext().setAccessibleName(text("commit.results.aria", field));
        var panel = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        panel.setBorder(JBUI.Borders.empty(8));
        panel.add(filter, BorderLayout.NORTH);
        panel.add(new JBScrollPane(result), BorderLayout.CENTER);
        var hint = new JBLabel(text("commit.exclude"));
        panel.add(hint, BorderLayout.SOUTH);
        panel.setPreferredSize(JBUI.size(460, 320));
        Runnable refresh = () -> {
            choices.clear();
            var revisions = new ArrayList<Revision>();
            for (int i = 0; i < model.getSize(); i++) revisions.add(model.getElementAt(i));
            choices.addAll(filter(revisions, excluded.get(), filter.getText()));
            if (!choices.isEmpty()) result.setSelectedIndex(0);
        };
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { refresh.run(); }
            @Override public void removeUpdate(DocumentEvent event) { refresh.run(); }
            @Override public void changedUpdate(DocumentEvent event) { refresh.run(); }
        });
        Runnable choose = () -> {
            Revision selected = result.getSelectedValue();
            if (selected != null && !Revision.same(selected, excluded.get())) {
                selectedCommit.accept(selected);
            }
        };
        filter.addActionListener(event -> choose.run());
        bind(filter, "UP", () -> move(result, -1));
        bind(filter, "DOWN", () -> move(result, 1));
        bind(result, "ENTER", choose);
        result.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                int row = result.locationToIndex(event.getPoint());
                if (row >= 0 && result.getCellBounds(row, row).contains(event.getPoint())) choose.run();
            }
        });
        refresh.run();
        return new Chooser(panel, filter, result);
    }

    private static void move(JList<?> list, int delta) {
        if (list.getModel().getSize() == 0) return;
        int index = Math.max(0, Math.min(list.getModel().getSize() - 1, list.getSelectedIndex() + delta));
        list.setSelectedIndex(index);
        list.ensureIndexIsVisible(index);
    }

    private static void bind(JComponent target, String key, Runnable action) {
        target.getInputMap().put(KeyStroke.getKeyStroke(key), "projection-commit-" + key);
        target.getActionMap().put("projection-commit-" + key, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { action.run(); }
        });
    }

    private static String compact(String title) {
        return title.length() > 48 ? title.substring(0, 45) + "…" : title;
    }

    static List<Revision> filter(List<Revision> revisions, Revision excluded, String query) {
        String[] words = query.strip().toLowerCase(Locale.ROOT).split("\\s+");
        return revisions.stream().filter(revision -> !Revision.same(revision, excluded)).filter(revision -> {
            String searchable = (revision.id() + " " + revision.title()).toLowerCase(Locale.ROOT);
            return java.util.Arrays.stream(words).allMatch(searchable::contains);
        }).toList();
    }
}
