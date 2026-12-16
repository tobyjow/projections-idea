package com.tobyjow.projections.ui;

import com.tobyjow.projections.git.Revision;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Query index for a single immutable chooser snapshot. Accessed only from the UI thread. */
final class CommitSearch {
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private record Entry(Revision revision, String searchable) {
        Entry(Revision revision) {
            this(revision, (revision.id() + " " + revision.title()).toLowerCase(Locale.ROOT));
        }
    }

    private final List<Entry> all;
    private List<Entry> matches;
    private String previous = "";

    CommitSearch(List<Revision> revisions) {
        all = revisions.stream().map(Entry::new).toList();
        matches = all;
    }

    List<Revision> filter(Revision excluded, String query) {
        String normalized = query.strip().toLowerCase(Locale.ROOT);
        if (!normalized.equals(previous)) {
            // Extending a query can only narrow the old set: all complete words
            // stay the same, and the old final word is a prefix of the new one.
            var pool = normalized.startsWith(previous) ? matches : all;
            String[] terms = WHITESPACE.split(normalized);
            var next = new ArrayList<Entry>();
            candidate: for (Entry entry : pool) {
                for (String term : terms) {
                    if (!entry.searchable().contains(term)) continue candidate;
                }
                next.add(entry);
            }
            previous = normalized;
            matches = next;
        }
        var result = new ArrayList<Revision>(matches.size());
        for (Entry entry : matches) {
            if (!Revision.same(entry.revision(), excluded)) result.add(entry.revision());
        }
        return result;
    }
}
