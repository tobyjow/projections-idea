#!/usr/bin/env python3
"""An isolated experiment, not a viewer implementation. Run from any directory.

python3 scripts/benchmark-viewer-shell.py [pinned-linux-amd64-projections] [--artifacts NEW_DIR]
"""
from dataclasses import dataclass, replace as field_replace
import argparse
import base64
import gzip
import hashlib
import json
from pathlib import Path
import random
import re
import secrets
import shutil
import statistics
import subprocess
import tempfile
import time

ROOT = Path(__file__).resolve().parents[1]
PIN = "fe8c198e579dfd583bbc53a38438128ffa6c1ba20ac784239e2383186b4525c6"
EXPORT = re.compile(rb'<script type="application/json" id="projections-export">([^<]*)</script>')
DOCUMENT = re.compile(rb'"document":"([A-Za-z0-9+/=]+)"')
CSP_NONCE = re.compile(rb"script-src 'nonce-([0-9a-f]{32})'")
SCRIPT_NONCE = re.compile(rb'<script type="module" nonce="([0-9a-f]{32})">')
PROFILES = {
    "java-packages": ("architecture", "Java package dependencies"),
    "maven-dependencies": ("dependencies", "Maven dependencies (declared)"),
}
SAMPLES = 12


def require(predicate, message):
    if not predicate:
        raise ValueError(message)


def unique(pattern, content):
    found = list(pattern.finditer(content))
    require(len(found) == 1, f"Expected exactly one {pattern.pattern!r} match, got {len(found)}")
    return found[0]


def run(args, cwd):
    return subprocess.run(args, cwd=cwd, check=True, capture_output=True, timeout=30).stdout


def graph(projection, count, changed):
    if projection == "java-packages":
        nodes = [{"id": f"java:p{i}", "kind": "package", "label": f"p{i}",
                  "data": {"declaredTypes": i % 7 + (5 if i == changed else 1)}} for i in range(count)]
        edges = [{"id": f"imports:p{i}->p{i + 1}", "from": f"java:p{i}", "to": f"java:p{i + 1}",
                  "kind": "imports", "data": {"importingSources": 1}} for i in range(count - 1)]
    elif count == 0:
        nodes, edges = [], []
    else:
        nodes = [{"id": "maven:root", "kind": "module", "label": "fixture", "data": {"version": "1"}}]
        edges = []
        for i in range(count):
            coordinate = f"demo:dep{i}:jar:"
            target = f"maven:dependency:{coordinate}"
            nodes.append({"id": target, "kind": "package", "label": f"dep{i}",
                          "data": {"groupId": "demo", "version": "2" if i == changed else "1"}})
            edges.append({"id": f"depends:{coordinate}", "from": "maven:root", "to": target,
                          "kind": "depends on", "data": {"scope": "compile", "optional": "false"}})
    return {"protocolVersion": 0, "schema": "graph/v0", "entities": nodes, "relationships": edges}


@dataclass(frozen=True)
class ShellKey:
    cli_sha: str
    projection: str
    renderer: str
    definition_sha: str


def document(raw, key):
    result = json.loads(raw)
    require(result["format"] == "projections.comparison" and result["version"] == 0, "Unknown document schema")
    for side in ("before", "after"):
        snapshot = result[side]
        require(snapshot["projection"]["id"] == key.projection, "Projection mismatch")
        require(snapshot["projection"]["renderer"] == key.renderer, "Renderer mismatch")
        require(snapshot["provenance"]["definitionDigest"] == key.definition_sha, "Definition digest mismatch")
    return result


def identity(raw, cli_sha, projection):
    renderer, _ = PROFILES[projection]
    key = ShellKey(cli_sha, projection, renderer, json.loads(raw)["before"]["provenance"]["definitionDigest"])
    require(re.fullmatch(r"sha256:[a-f0-9]{64}", key.definition_sha), "Missing definition digest")
    document(raw, key)
    return key


def inspect(html, key):
    envelope_match = unique(EXPORT, html)
    payload = envelope_match[1]
    envelope = json.loads(payload)
    require(set(envelope) == {"document", "engine", "format", "renderers", "version"}, "Unknown envelope fields")
    require(envelope["format"] == "projections.html-export" and envelope["version"] == 0, "Unknown export schema")
    require(set(envelope["engine"]) == {"comparator", "wasm", "worker"}, "Unknown engine fields")
    require(set(envelope["renderers"]) == {"catalog", "documents"}, "Unknown renderer fields")
    doc_match = unique(DOCUMENT, payload)
    require(doc_match[1].decode("ascii") == envelope.pop("document"), "Unexpected document encoding")
    parsed = document(gzip.decompress(base64.b64decode(doc_match[1], validate=True)), key)
    csp, script = unique(CSP_NONCE, html), unique(SCRIPT_NONCE, html)
    require(csp[1] == script[1], "CSP and module nonce mismatch")
    span = (envelope_match.start(1) + doc_match.start(1), envelope_match.start(1) + doc_match.end(1))
    return parsed, envelope, [span, csp.span(1), script.span(1)]


def replace(html, spans, replacements):
    for (start, end), value in sorted(zip(spans, replacements), reverse=True):
        html = html[:start] + value + html[end:]
    return html


def setup(work):
    repo = work / "fixture"
    repo.mkdir()
    run(["git", "init", "-q", "--template="], repo)
    run(["git", "-c", "user.name=Benchmark", "-c", "user.email=benchmark@example.invalid",
         "-c", "commit.gpgsign=false", "-c", f"core.hooksPath={work / 'empty-hooks'}",
         "commit", "-qm", "Viewer fixture", "--allow-empty"], repo)
    for projection, (renderer, title) in PROFILES.items():
        definition = repo / ".projections" / projection
        definition.mkdir(parents=True)
        (definition / "projection.json").write_text(json.dumps({
            "id": projection, "title": title, "extractor": "openrewrite-data-tables", "renderer": renderer
        }))
        for case, count, changed in (("a", 100, 0), ("b", 101, 12), ("c", 98, 27)):
            if projection == "maven-dependencies" and case == "c":
                count = 0
            (repo / f"{projection}-{case}.json").write_text(json.dumps(graph(projection, count, changed)))
    return repo


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("cli", nargs="?", type=Path, default=ROOT / "build/bundled-cli/linux-amd64/projections")
    parser.add_argument("--artifacts", type=Path, help="Write one verified official/rebuilt HTML pair per projection to a new directory")
    options = parser.parse_args()
    original = options.cli.resolve()
    artifacts = {}
    (ROOT / "build").mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="viewer-shell-bench.", dir=ROOT / "build") as temporary:
        work = Path(temporary)
        binary = work / "projections"
        shutil.copy2(original, binary)
        with binary.open("rb") as source:
            cli_sha = hashlib.file_digest(source, "sha256").hexdigest()
        require(cli_sha == PIN, "Unexpected CLI digest")
        repo = setup(work)
        require(run([binary, "--version"], repo).strip() == b"projections 0.7.0", "Unexpected CLI version")

        def compare(projection, pair, output=None):
            args = [binary, "compare", "-p", projection, "--before-extraction", f"{projection}-{pair[0]}.json",
                    "--after-extraction", f"{projection}-{pair[1]}.json", "--json"]
            if output is not None:
                args += ["--html", output]
            return run(args, repo)

        def rebuild(html, cached_key, requested_key, raw, spans=None):
            require(cached_key == requested_key, "Shell identity mismatch")
            document(raw, requested_key)
            if spans is None:
                _, _, spans = inspect(html, cached_key)
            payload = base64.b64encode(gzip.compress(raw, compresslevel=6, mtime=0))
            nonce = secrets.token_hex(16).encode("ascii")
            return replace(html, spans, [payload, nonce, nonce])

        templates = {}
        for projection in PROFILES:
            template_path = work / f"{projection}-template.html"
            template_raw = compare(projection, ("a", "b"), template_path)
            template_html = template_path.read_bytes()
            key = identity(template_raw, cli_sha, projection)
            template_doc, static_assets, spans = inspect(template_html, key)
            require(template_doc == document(template_raw, key), "Template HTML changed source document")
            normalized_template = replace(template_html, spans, [b"DOCUMENT", b"NONCE", b"NONCE"])
            templates[projection] = (template_html, key, template_raw)

            samples = {k: [] for k in ("full", "rebuild")}
            fixtures = [("b", "c"), ("c", "a"), ("c", "b")]
            for i in range(SAMPLES):
                pair = fixtures[i % len(fixtures)]
                full_output = work / "full.html"
                reuse_output = work / "rebuild.html"
                order = ["full", "rebuild"]
                random.Random(i).shuffle(order)
                raws = {}
                for mode in order:
                    start = time.perf_counter()
                    if mode == "full":
                        raws[mode] = compare(projection, pair, full_output)
                    else:
                        raws[mode] = compare(projection, pair)
                        reuse_output.write_bytes(rebuild(template_html, key, key, raws[mode], spans))
                    samples[mode].append((time.perf_counter() - start) * 1000)
                expected = document(raws["full"], key)
                require(expected == document(raws["rebuild"], key), "CLI output differed across arms")
                require(expected != template_doc, "Comparison fixture accidentally matched the cached source")
                for html in (full_output.read_bytes(), reuse_output.read_bytes()):
                    parsed, assets, slots = inspect(html, key)
                    require(parsed == expected, "Decoded comparison/provenance changed")
                    require(assets == static_assets, "Non-document envelope fields changed")
                    require(replace(html, slots, [b"DOCUMENT", b"NONCE", b"NONCE"]) == normalized_template,
                            "Viewer shell changed outside comparison and nonce")
                if options.artifacts is not None and i == 0:
                    artifacts[projection] = (full_output.read_bytes(), reuse_output.read_bytes())
                full_output.unlink()
                reuse_output.unlink()
            full, reuse = (statistics.median(samples[name]) for name in ("full", "rebuild"))
            print(f"{projection}, each arm n={SAMPLES}: full HTML p50={full:.1f} ms; "
                  f"JSON + template rebuild p50={reuse:.1f} ms; ratio={full / reuse:.2f}x.")

        shell, key, raw = templates["java-packages"]
        _, maven_key, maven_raw = templates["maven-dependencies"]
        nonce = unique(SCRIPT_NONCE, shell)
        wrong_nonce = replace(shell, [nonce.span(1)], [b"f" * 32 if nonce[1] != b"f" * 32 else b"0" * 32])
        cases = [
            ("different binary", shell, field_replace(key, cli_sha="0" * 64), raw, "Shell identity mismatch"),
            ("other projection", shell, maven_key, maven_raw, "Shell identity mismatch"),
            ("wrong renderer", shell, field_replace(key, renderer="dependencies"), raw, "Shell identity mismatch"),
            ("changed definition", shell, field_replace(key, definition_sha="sha256:" + "0" * 64), raw, "Shell identity mismatch"),
            ("wrong document", shell, key, maven_raw, "Projection mismatch"),
            ("unknown schema", shell.replace(b'"format":"projections.html-export","renderers"', b'"format":"unknown","renderers"', 1), key, raw, "Unknown export schema"),
            ("duplicate export", shell + unique(EXPORT, shell)[0], key, raw, "Expected exactly one"),
            ("mismatched CSP", wrong_nonce, key, raw, "CSP and module nonce mismatch"),
        ]
        for name, candidate, request_key, candidate_raw, reason in cases:
            try:
                rebuild(candidate, key, request_key, candidate_raw)
            except ValueError as rejection:
                require(reason in str(rejection), f"Unexpected rejection for {name}: {rejection}")
            else:
                raise ValueError(f"Counterexample accepted: {name}")

        output = work / "official-fallback.html"
        expected = compare("maven-dependencies", ("a", "b"), output)
        require(inspect(output.read_bytes(), maven_key)[0] == document(expected, maven_key),
                "Official export fallback changed comparison")
        print("Verified all non-document fields, nonce-normalized shell, and exact comparison/provenance per target.")
        print(f"{len(cases)} reuse counterexamples rejected; official Maven fallback verified after Java mismatch.")
        print("Experimental synthetic CLI timings only; template seed and JCEF are excluded.")
        if options.artifacts is not None:
            options.artifacts.mkdir()
            for projection, (official, rebuilt) in artifacts.items():
                destination = options.artifacts / projection
                destination.mkdir()
                (destination / "official.html").write_bytes(official)
                (destination / "rebuilt.html").write_bytes(rebuilt)
            print(f"Verified HTML pairs: {options.artifacts.resolve()}")


if __name__ == "__main__":
    main()
