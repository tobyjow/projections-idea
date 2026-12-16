package com.tobyjow.projections.ui;

import com.tobyjow.projections.compare.Comparison;
import com.tobyjow.projections.compare.Comparison.Engine;
import com.tobyjow.projections.compare.RevisionRange;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public final class PreviewCacheProperties {
    enum Event { START, COMPLETE, CANCEL, CLI_UPDATE, REFRESH, LOOKUP, RELEASE, EXTERNAL_LOSS }

    private record Entry(Comparison key, Path file) {}
    private record Pending(long epoch, Entry entry) {}
    private static final long SEED = 0x50726f6aL;

    public static void main(String[] args) {
        testEligibility();
        int bound = 5;
        int cases = 1 << (bound * 3); // Eight events at each step.
        for (int id = 0; id < cases; id++) {
            Event[] trace = new Event[bound];
            int digits = id;
            for (int i = 0; i < bound; i++, digits >>>= 3) trace[i] = Event.values()[digits & 7];
            check(trace, id);
        }
        for (int id = 0; id < 1_000; id++) {
            var random = new Random(SEED + id);
            Event[] trace = new Event[40];
            Arrays.setAll(trace, ignored -> Event.values()[random.nextInt(Event.values().length)]);
            check(trace, id);
        }
        // Force a sixth distinct cached key and evict older paths.
        Event[] eviction = new Event[12];
        Arrays.setAll(eviction, i -> i % 2 == 0 ? Event.START : Event.COMPLETE);
        check(eviction, 0);
        System.out.printf("PASS: %d exhaustive and 1,000 seeded preview traces; LRU eviction; 24 cache policy permutations.%n", cases);
    }

    private static void testEligibility() {
        for (var engine : Engine.values())
            for (boolean automatic : List.of(false, true))
                for (boolean trusted : List.of(false, true))
                    for (boolean working : List.of(false, true)) {
                        var comparison = new Comparison(new Comparison.Target("view", engine, automatic),
                                new RevisionRange("a".repeat(40), working ? RevisionRange.WORKING_TREE : "b".repeat(40)), trusted);
                        boolean expected = (engine == Engine.JAVA || engine == Engine.MAVEN)
                                && automatic && !trusted && !working;
                        require(comparison.cacheable() == expected, "Cache policy: " + comparison);
                    }
    }

    private static Comparison key(int index) {
        return new Comparison(new Comparison.Target("view-" + index, Engine.JAVA, true),
                new RevisionRange("a".repeat(40), "b".repeat(40)), false);
    }

    private static void check(Event[] events, int offset) {
        var state = new Model();
        try {
            for (int step = 0; step < events.length; step++) {
                state.advance(events[step], (offset + step) % 7);
            }
            state.dispose();
        } catch (AssertionError failure) {
            throw new AssertionError("seed=" + SEED + ", offset=" + offset + ", trace=" + Arrays.toString(events), failure);
        }
    }

    private static final class Model {
        final Set<Path> created = new HashSet<>();
        final Set<Path> deleted = new HashSet<>();
        final Set<Path> gone = new HashSet<>();
        // Independent specification: list from newest to oldest, not an access-order Map.
        final List<Entry> retained = new ArrayList<>();
        final PreviewCache cache = new PreviewCache(dir -> {
            Path file = dir.resolve("comparison.html");
            require(created.contains(file) && deleted.add(file), "Wrong or duplicate removal: " + file);
        }, file -> created.contains(file) && !gone.contains(file) && !deleted.contains(file));
        Pending inFlight;
        Path shown;
        long epoch;
        int nextId;

        void advance(Event event, int n) {
            switch (event) {
                case START -> {
                    if (inFlight != null) break;
                    release();
                    var file = Path.of("render-" + nextId++, "comparison.html");
                    created.add(file);
                    inFlight = new Pending(cache.epoch(), new Entry(key(n), file));
                }
                case COMPLETE -> {
                    if (inFlight == null) break;
                    var entry = inFlight.entry;
                    boolean expected = inFlight.epoch == epoch;
                    require(cache.publish(inFlight.epoch, entry.key, entry.file) == expected, "Stale publication");
                    if (expected) {
                        retained.removeIf(old -> old.key.equals(entry.key));
                        retained.addFirst(entry);
                        if (retained.size() > 4) retained.removeLast();
                        shown = entry.file;
                    }
                    inFlight = null;
                }
                case CANCEL -> {
                    if (inFlight == null) break;
                    cache.release(inFlight.entry.file);
                    inFlight = null;
                }
                case CLI_UPDATE -> invalidate();
                case REFRESH -> {
                    if (inFlight == null) { release(); invalidate(); }
                }
                case LOOKUP -> {
                    if (inFlight != null) break;
                    var key = key(n);
                    var hit = retained.stream().filter(e -> e.key.equals(key)).findFirst().orElse(null);
                    if (hit != null) retained.remove(hit);
                    if (hit != null && gone.contains(hit.file)) hit = null;
                    Path expected = hit == null ? null : hit.file;
                    require(java.util.Objects.equals(cache.lookup(key, shown), expected), "Wrong lookup");
                    if (hit != null) {
                        retained.addFirst(hit);
                        if (!hit.file.equals(shown)) release();
                        shown = hit.file;
                    }
                }
                case RELEASE -> release();
                case EXTERNAL_LOSS -> {
                    if (shown != null) gone.add(shown);
                    if (!retained.isEmpty()) gone.add(retained.getLast().file);
                }
            }
            var owned = new HashSet<Path>();
            retained.forEach(e -> owned.add(e.file));
            if (shown != null) owned.add(shown);
            if (inFlight != null) owned.add(inFlight.entry.file);
            require(java.util.Collections.disjoint(owned, deleted), "Deleted an owned file");
            owned.addAll(deleted);
            require(owned.equals(created), "Leaked an unreferenced file");
            require(cache.epoch() == epoch, "Diverged epoch");
        }

        void release() { cache.release(shown); shown = null; }

        void invalidate() { cache.invalidate(shown); retained.clear(); epoch++; }

        void dispose() {
            // A task that finishes after disposal relinquishes its output on callback.
            release();
            invalidate();
            if (inFlight != null) {
                Entry entry = inFlight.entry;
                require(!cache.publish(inFlight.epoch, entry.key, entry.file), "Published after dispose");
            }
            require(created.equals(deleted), "Leaked file on dispose");
        }
    }

    private static void require(boolean condition, String detail) {
        if (!condition) throw new AssertionError(detail);
    }
}
