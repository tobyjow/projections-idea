package com.tobyjow.projections.ui;

import com.tobyjow.projections.git.Revision;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.stream.IntStream;

public final class CommitSearchProperties {
    private static final long SEED = 0x7C0A117L;
    private static final String[] WORDS = {"", "FIX", "io", "修复选课", "ß", "Σ", "İ", "B", "x", "0"};

    public static void main(String[] args) {
        provePrefixOnFiniteAlphabet();
        var random = new Random(SEED);
        for (int sample = 0; sample < 150; sample++) {
            var revisions = IntStream.range(0, 10 + random.nextInt(100))
                    .mapToObj(i -> new Revision(String.format("%040x", random.nextLong()),
                            word(random) + "\t" + word(random) + "  •  " + word(random))).toList();
            var index = new CommitSearch(revisions);
            String query = "";
            for (int step = 0; step < 100; step++) {
                query = switch (random.nextInt(6)) {
                    case 0 -> "";
                    case 1 -> query.isEmpty() ? query : query.substring(0, query.length() - 1);
                    case 2 -> query + " " + word(random);
                    case 3 -> query + word(random);
                    case 4 -> revisions.get(random.nextInt(revisions.size())).id().substring(24);
                    default -> word(random) + "\u2003" + word(random);
                };
                var excluded = random.nextBoolean() ? null : revisions.get(random.nextInt(revisions.size()));
                var expected = reference(revisions, excluded, query);
                var actual = index.filter(excluded, query);
                if (!expected.equals(actual)) {
                    throw new AssertionError("seed=" + SEED + " sample=" + sample + " step=" + step + " query=" + query);
                }
            }
        }
        System.out.println("Commit search: 15,000 generated query transitions and bounded prefix proof passed.");
    }

    private static String word(Random random) {
        return WORDS[random.nextInt(WORDS.length)];
    }

    // Original scanning behavior, intentionally kept independent of the production index.
    static List<Revision> reference(List<Revision> revisions, Revision excluded, String query) {
        String[] words = query.strip().toLowerCase(Locale.ROOT).split("\\s+");
        return revisions.stream().filter(revision -> !Revision.same(revision, excluded)).filter(revision -> {
            String searchable = (revision.id() + " " + revision.title()).toLowerCase(Locale.ROOT);
            return Arrays.stream(words).allMatch(searchable::contains);
        }).toList();
    }

    private static void provePrefixOnFiniteAlphabet() {
        List<String> values = words(4);
        for (String old : values) for (String extension : words(2)) {
            String next = old + extension;
            for (String corpus : values) {
                if (matches(corpus, next) && !matches(corpus, old)) {
                    throw new AssertionError("Prefix relation violated: " + old + " < " + next + " for " + corpus);
                }
            }
        }
    }

    private static boolean matches(String corpus, String rawQuery) {
        for (String word : rawQuery.split("\\s+")) if (!corpus.contains(word)) return false;
        return true;
    }

    private static List<String> words(int maxLength) {
        var values = new java.util.ArrayList<String>();
        values.add("");
        for (int length = 1, start = 0; length <= maxLength; length++) {
            int end = values.size();
            for (int i = start; i < end; i++) for (char c : new char[]{'a','b',' '}) {
                values.add(values.get(i) + c);
            }
            start = end;
        }
        return values;
    }
}
