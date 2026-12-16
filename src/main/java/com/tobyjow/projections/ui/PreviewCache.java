package com.tobyjow.projections.ui;

import com.tobyjow.projections.compare.Comparison;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Tool-window state, confined to the event dispatch thread. Each render owns a unique directory. */
final class PreviewCache {
    private static final int CAPACITY = 4;
    private final LinkedHashMap<Comparison, Path> files = new LinkedHashMap<>(8, 0.75f, true);
    private final Consumer<Path> delete;
    private final Predicate<Path> available;
    private long epoch;

    PreviewCache(Consumer<Path> delete) { this(delete, Files::isRegularFile); }

    PreviewCache(Consumer<Path> delete, Predicate<Path> available) {
        this.delete = delete;
        this.available = available;
    }

    long epoch() { return epoch; }

    Path lookup(Comparison comparison, Path shown) {
        Path file = files.get(comparison);
        if (file != null && !available.test(file)) {
            files.remove(comparison);
            if (!file.equals(shown)) delete.accept(file.getParent());
            return null;
        }
        return file;
    }

    boolean publish(long requestEpoch, Comparison comparison, Path file) {
        if (requestEpoch != epoch) {
            delete.accept(file.getParent());
            return false;
        }
        if (comparison.cacheable()) {
            Path replaced = files.put(comparison, file);
            if (replaced != null && !replaced.equals(file)) delete.accept(replaced.getParent());
            if (files.size() > CAPACITY) delete.accept(files.pollFirstEntry().getValue().getParent());
        }
        return true;
    }

    void release(Path shown) {
        if (shown != null && !files.containsValue(shown)) delete.accept(shown.getParent());
    }

    void invalidate(Path shown) {
        epoch++;
        for (Path file : files.values()) if (!file.equals(shown)) delete.accept(file.getParent());
        files.clear();
    }
}
