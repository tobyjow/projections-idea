package com.tobyjow.projections.ui;

import com.tobyjow.projections.git.Revision;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.IntStream;

/** Headless timing of the search model, excluding Swing layout and painting. */
public final class CommitSearchBenchmark {
    private static volatile Object result;

    public static void main(String[] args) {
        var subjects = List.of("修复课程筛选", "Release queue cleanup", "优化教师名单导出", "Rework spring integrations");
        var revisions = IntStream.range(0, 2_000).mapToObj(i -> new Revision(
                String.format("%040x", i), subjects.get(i % subjects.size()) + " [" + i + "] "
                + ("Project configuration, server response and reports. ".repeat(i % 5)))).toList();
        var excluded = revisions.get(0);
        record Case(String name, List<String> queries) {}
        for (var scenario : List.of(
                new Case("typing, result narrows", List.of("r", "re", "rel", "release", "release q", "release queue", "release queue 499")),
                new Case("typing after no match", List.of("z", "zx", "zxq", "zxqw", "zxqwv", "zxqwvm", "zxqwvmn")),
                new Case("replace/backspace/multilingual", List.of("修", "修复", "修", "导出", "spring", "ring", "spring [12")))) {
            var probe = new CommitSearch(revisions);
            for (String query : scenario.queries) {
                if (!CommitSearchProperties.reference(revisions, excluded, query).equals(probe.filter(excluded, query))) {
                    throw new AssertionError("Benchmark implementations disagree: " + query);
                }
            }
            Supplier<?> original = () -> {
                for (var query : scenario.queries) result = CommitSearchProperties.reference(revisions, excluded, query);
                return result;
            };
            var search = new CommitSearch(revisions);
            Supplier<?> optimized = () -> {
                for (var query : scenario.queries) result = search.filter(excluded, query);
                return result;
            };
            double[] base = new double[60], candidate = new double[60];
            for (int i = -30; i < base.length; i++) {
                double baseline, indexed;
                if ((i & 1) == 0) {
                    baseline = time(original);
                    indexed = time(optimized);
                } else {
                    indexed = time(optimized);
                    baseline = time(original);
                }
                if (i >= 0) { base[i] = baseline; candidate[i] = indexed; }
            }
            System.out.printf(java.util.Locale.ROOT, "%s: %.3f → %.3f ms p50 (%.1fx); %.3f → %.3f ms p90%n",
                    scenario.name, percentile(base, .5), percentile(candidate, .5),
                    percentile(base, .5) / percentile(candidate, .5), percentile(base, .9), percentile(candidate, .9));
        }
        System.out.printf(java.util.Locale.ROOT, "index creation: %.3f ms p50%n",
                percentile(IntStream.range(0, 60).mapToDouble(i -> time(() -> new CommitSearch(revisions))).toArray(), .5));
    }

    private static double time(Supplier<?> action) {
        long start = System.nanoTime();
        result = action.get();
        return (System.nanoTime() - start) / 1e6;
    }

    private static double percentile(double[] times, double rank) {
        Arrays.sort(times);
        return times[(int) Math.ceil(rank * times.length) - 1];
    }
}
