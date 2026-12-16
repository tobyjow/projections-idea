package com.tobyjow.projections.cli;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;

final class CliUpdateProperties {
    private static final Runnable CHECK = () -> {};
    private static final List<String> TARGETS = List.of(
            "darwin-amd64", "darwin-arm64", "linux-amd64", "linux-arm64", "windows-amd64", "windows-arm64");

    private record Tag(String value, int eligiblePatch) {}

    private enum Fault { NONE, CORRUPT, DOWNLOAD_IO, BAD_VIEWER, CANCEL_DOWNLOAD, CANCEL_PROBE }

    private record Update(int offset, Fault fault) {}

    private CliUpdateProperties() {}

    static void check(String host) throws Exception {
        int metadataCases = checkMetadata() + checkMalformedMetadata(host);
        var actions = List.of(new Update(1, Fault.NONE), new Update(2, Fault.NONE),
                new Update(2, Fault.CORRUPT), new Update(2, Fault.DOWNLOAD_IO),
                new Update(2, Fault.BAD_VIEWER), new Update(2, Fault.CANCEL_DOWNLOAD),
                new Update(2, Fault.CANCEL_PROBE));
        for (Update first : actions) {
            for (Update second : actions) checkTrace(host, List.of(first, second));
        }
        checkTrace(host, List.of(actions.getFirst(), actions.get(1), actions.getFirst()));
        System.out.printf("PASS: %d CLI metadata cases and %d bounded update traces.%n",
                metadataCases, actions.size() * actions.size() + 1);
    }

    private static int checkMetadata() {
        int cases = 0;
        for (String target : TARGETS) {
            var pin = CliRelease.bundledPin(target);
            String series = series(pin);
            int base = patch(pin.version());
            var tags = List.of(new Tag("v" + pin.version(), base),
                    new Tag("v" + series + (base + 1), base + 1),
                    new Tag("v" + series + (base + 2), base + 2),
                    new Tag("v" + series + (base + 10), base + 10),
                    new Tag("v" + series + "999999", 999999),
                    new Tag("v" + series + "1000000", -1),
                    new Tag("v" + series + "01", -1),
                    new Tag("v" + series + (base + 1) + "-rc.1", -1),
                    new Tag(series + (base + 1), -1), new Tag("v999.0.1", -1));
            for (int currentPatch : List.of(base, base + 2, base + 10)) {
                var current = new CliRelease(series + currentPatch, target, pin.sha256());
                for (Tag tag : tags) {
                    String officialUrl = officialUrl(tag.value(), pin.assetName());
                    for (int flags = 0; flags < 4; flags++) {
                        for (String asset : List.of(pin.assetName(), "different-platform", "../projections")) {
                            for (String url : List.of(officialUrl, officialUrl.replace("github.com", "example.invalid"),
                                    officialUrl + "?other-file")) {
                                for (String digest : List.of("sha256:" + pin.sha256(), "sha512:" + pin.sha256(),
                                        "sha256:001", "null")) {
                                    boolean expected = tag.eligiblePatch() > currentPatch && flags == 0
                                            && asset.equals(pin.assetName()) && url.equals(officialUrl)
                                            && digest.equals("sha256:" + pin.sha256());
                                    String body = metadata(tag.value(), flags, asset, url, digest);
                                    var actual = CliRelease.compatibleUpdate(body, current);
                                    require(actual.isPresent() == expected, current + " / " + body + " / " + actual);
                                    if (expected) {
                                        require(actual.orElseThrow().downloadUri().toString().equals(url),
                                                "Selected a different URI: " + body);
                                        require(actual.orElseThrow().target().equals(target), "Selected the wrong platform");
                                    }
                                    cases++;
                                }
                            }
                        }
                    }
                }
            }
        }
        return cases;
    }

    private static int checkMalformedMetadata(String host) {
        var pin = CliRelease.bundledPin(host);
        String tag = "v" + series(pin) + (patch(pin.version()) + 1);
        String url = officialUrl(tag, pin.assetName());
        String valid = metadata(tag, 0, pin.assetName(), url, "sha256:" + pin.sha256());
        var malformed = List.of(
                valid.replace("\"draft\":false", "\"draft\":\"false\""),
                valid.replace("\"prerelease\":false", "\"prerelease\":null"),
                valid.replace("\"tag_name\":\"" + tag + "\"", "\"tag_name\":null"),
                valid.replace("\"browser_download_url\":\"" + url + "\"", "\"browser_download_url\":null"),
                "{\"tag_name\":\"" + tag + "\",\"draft\":false,\"prerelease\":false,\"assets\":null}",
                "{\"tag_name\":",
                "[]");
        for (String body : malformed) {
            require(CliRelease.compatibleUpdate(body, pin).isEmpty(), "Malformed metadata accepted: " + body);
        }
        return malformed.size();
    }

    private static void checkTrace(String target, List<Update> trace) throws Exception {
        Path root = Files.createTempDirectory("update property 投影 ");
        try {
            var pin = CliRelease.bundledPin(target);
            var baseline = fixture(pin, 0);
            Path marker = root.resolve("approved").resolve(target + ".txt");
            var cached = new HashSet<Integer>(Set.of(0));
            int active = 0;
            CliCache.install(root, baseline, CHECK, (path, digest) ->
                    CliCache.transfer(new ByteArrayInputStream(bytes(0)), path, digest, CHECK));
            for (Update update : trace) {
                var candidate = fixture(pin, update.offset());
                int before = active;
                boolean offered = update.offset() > before;
                if (offered && (cached.contains(update.offset()) || update.fault() == Fault.NONE
                        || update.fault() == Fault.BAD_VIEWER || update.fault() == Fault.CANCEL_PROBE)) {
                    cached.add(update.offset());
                    if (update.fault() != Fault.BAD_VIEWER && update.fault() != Fault.CANCEL_PROBE) {
                        active = update.offset();
                    }
                }
                boolean updated = apply(root, marker, baseline, candidate, update);
                require(updated == (active != before), "Activation result differs: " + trace + " / " + update);
                require(markerText(marker).equals(active == 0 ? "" : markerText(fixture(pin, active))),
                        "Active approval differs: " + trace + " / " + update);
                for (int offset = 0; offset <= 2; offset++) {
                    var release = fixture(pin, offset);
                    Path binary = CliCache.path(root, release);
                    require(Files.exists(binary) == cached.contains(offset), "Cache differs: " + trace + " / " + update);
                    if (cached.contains(offset)) require(CliCache.verified(binary, release, CHECK), "Damaged cached CLI");
                }
                try (var files = Files.walk(root)) {
                    require(files.noneMatch(path -> path.toString().endsWith(".part")
                            || path.toString().endsWith(".tmp")), "Leaked staging file: " + trace);
                }
            }
        } finally {
            try (var files = Files.walk(root)) {
                for (var path : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private static boolean apply(Path root, Path marker, CliRelease baseline, CliRelease candidate, Update update)
            throws Exception {
        String previous = markerText(marker);
        String[] approved = previous.split("\n");
        var current = previous.isEmpty() ? baseline
                : new CliRelease(approved[0], baseline.target(), approved[1]);
        String tag = "v" + candidate.version();
        var selected = CliRelease.compatibleUpdate(metadata(tag, 0, candidate.assetName(),
                officialUrl(tag, candidate.assetName()), "sha256:" + candidate.sha256()), current);
        if (selected.isEmpty()) return false;
        var release = selected.orElseThrow();
        try {
            CliCache.install(root, release, CHECK, (path, digest) -> {
                byte[] body = update.fault() == Fault.CORRUPT ? bytes(-1) : bytes(update.offset());
                int[] chunks = {0};
                CliCache.transfer(new ByteArrayInputStream(body), path, digest, () -> {
                    if (update.fault() == Fault.CANCEL_DOWNLOAD && chunks[0]++ > 0) throw new CancellationException();
                });
                if (update.fault() == Fault.DOWNLOAD_IO) throw new IOException("fixture transfer interrupted");
            });
            CliCache.approve(marker, release, () -> {
                require(markerText(marker).equals(previous), "Marked active before the compatibility probe");
                if (update.fault() == Fault.BAD_VIEWER) throw new IOException("fixture viewer rejected");
                if (update.fault() == Fault.CANCEL_PROBE) throw new CancellationException();
            });
            return true;
        } catch (IOException | CancellationException failure) {
            if (update.fault() == Fault.NONE) throw failure;
            return false;
        }
    }

    private static CliRelease fixture(CliRelease pin, int offset) {
        return new CliRelease(series(pin) + (patch(pin.version()) + offset), pin.target(),
                HexFormat.of().formatHex(CliCache.sha256().digest(bytes(offset))));
    }

    private static byte[] bytes(int offset) {
        return ("fixture binary " + offset).getBytes(StandardCharsets.UTF_8);
    }

    private static String officialUrl(String tag, String asset) {
        return "https://github.com/githubnext/projections/releases/download/" + tag + "/" + asset;
    }

    private static String metadata(String tag, int flags, String asset, String url, String digest) {
        return """
                {"tag_name":"%s","draft":%s,"prerelease":%s,"assets":[{
                  "name":"%s","browser_download_url":"%s","digest":%s}]}
                """.formatted(tag, (flags & 1) != 0, (flags & 2) != 0, asset, url,
                "null".equals(digest) ? digest : "\"" + digest + "\"");
    }

    private static String series(CliRelease pin) { return pin.version().substring(0, pin.version().lastIndexOf('.') + 1); }
    private static int patch(String version) { return Integer.parseInt(version.substring(version.lastIndexOf('.') + 1)); }
    private static String markerText(Path marker) throws IOException { return Files.exists(marker) ? Files.readString(marker) : ""; }
    private static String markerText(CliRelease release) { return release.version() + "\n" + release.sha256() + "\n"; }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
