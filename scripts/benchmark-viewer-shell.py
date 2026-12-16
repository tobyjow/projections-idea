#!/usr/bin/env python3
"""An isolated experiment, not a viewer implementation. Run from any directory.

python3 scripts/benchmark-viewer-shell.py [pinned-linux-amd64-projections]
"""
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
import sys
import tempfile
import time

ROOT = Path(__file__).resolve().parents[1]
PIN = "fe8c198e579dfd583bbc53a38438128ffa6c1ba20ac784239e2383186b4525c6"
EXPORT = re.compile(rb'<script type="application/json" id="projections-export">([^<]*)</script>')
DOCUMENT = re.compile(rb'"document":"([A-Za-z0-9+/=]+)"')
CSP_NONCE = re.compile(rb"script-src 'nonce-([0-9a-f]{32})'")
SCRIPT_NONCE = re.compile(rb'<script type="module" nonce="([0-9a-f]{32})">')
PROJECTION = "viewer-shell-benchmark"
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


def graph(count, changed):
    nodes = [{"id": f"n{i}", "kind": "package", "label": f"Package {i}",
              "data": {"declaredTypes": i % 7 + (5 if i == changed else 1)}} for i in range(count)]
    edges = [{"id": f"e{i}", "from": f"n{i}", "to": f"n{i + 1}", "kind": "imports",
              "data": {"count": 1}} for i in range(count - 1)]
    return {"protocolVersion": 0, "schema": "graph/v0", "entities": nodes, "relationships": edges}


def document(raw):
    result = json.loads(raw)
    require(result["format"] == "projections.comparison" and result["version"] == 0, "Unknown document schema")
    require(result["before"]["projection"]["id"] == PROJECTION, "Unexpected before projection")
    require(result["after"]["projection"]["id"] == PROJECTION, "Unexpected after projection")
    require(result["before"]["projection"]["renderer"] == "architecture", "Unexpected renderer")
    require(result["after"]["projection"]["renderer"] == "architecture", "Unexpected renderer")
    return result


def inspect(html):
    envelope_match = unique(EXPORT, html)
    payload = envelope_match[1]
    envelope = json.loads(payload)
    require(set(envelope) == {"document", "engine", "format", "renderers", "version"}, "Unknown envelope fields")
    require(envelope["format"] == "projections.html-export" and envelope["version"] == 0, "Unknown export schema")
    require(set(envelope["engine"]) == {"comparator", "wasm", "worker"}, "Unknown engine fields")
    require(set(envelope["renderers"]) == {"catalog", "documents"}, "Unknown renderer fields")
    doc_match = unique(DOCUMENT, payload)
    require(doc_match[1].decode("ascii") == envelope.pop("document"), "Unexpected document encoding")
    parsed = document(gzip.decompress(base64.b64decode(doc_match[1], validate=True)))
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
    definition = repo / ".projections" / PROJECTION
    definition.mkdir(parents=True)
    (definition / "projection.json").write_text(json.dumps({
        "id": PROJECTION, "title": "Viewer shell benchmark",
        "extractor": "openrewrite-data-tables", "renderer": "architecture"
    }))
    for filename, model in (("a", graph(100, 0)), ("b", graph(101, 12)), ("c", graph(98, 27))):
        (repo / f"{filename}.json").write_text(json.dumps(model))
    return repo


def main():
    original = Path(sys.argv[1]).resolve() if len(sys.argv) == 2 else ROOT / "build/bundled-cli/linux-amd64/projections"
    require(len(sys.argv) <= 2, "Pass at most one pinned CLI path")
    (ROOT / "build").mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="viewer-shell-bench.", dir=ROOT / "build") as temporary:
        work = Path(temporary)
        binary = work / "projections"
        shutil.copy2(original, binary)
        require(hashlib.file_digest(binary.open("rb"), "sha256").hexdigest() == PIN, "Unexpected CLI digest")
        repo = setup(work)
        require(run([binary, "--version"], repo).strip() == b"projections 0.7.0", "Unexpected CLI version")

        def compare(pair, output=None):
            args = [binary, "compare", "-p", PROJECTION, "--before-extraction", f"{pair[0]}.json",
                    "--after-extraction", f"{pair[1]}.json", "--json"]
            if output is not None:
                args += ["--html", output]
            return run(args, repo)

        template_path = work / "template.html"
        template_raw = compare(("a", "b"), template_path)
        template_html = template_path.read_bytes()
        template_doc, static_assets, spans = inspect(template_html)
        require(template_doc == document(template_raw), "Template HTML changed source document")
        normalized_template = replace(template_html, spans, [b"DOCUMENT", b"NONCE", b"NONCE"])

        def rebuilt(raw):
            document(raw)
            payload = base64.b64encode(gzip.compress(raw, compresslevel=6, mtime=0))
            nonce = secrets.token_hex(16).encode("ascii")
            return replace(template_html, spans, [payload, nonce, nonce])

        samples = {k: [] for k in ("full", "rebuild")}
        fixtures = [("b", "c"), ("c", "a"), ("c", "b")]
        for i in range(SAMPLES):
            pair = fixtures[i % len(fixtures)]
            full_output = work / f"full-{i}.html"
            reuse_output = work / f"rebuild-{i}.html"
            order = ["full", "rebuild"]
            random.Random(i).shuffle(order)
            raws = {}
            for mode in order:
                start = time.perf_counter()
                if mode == "full":
                    raws[mode] = compare(pair, full_output)
                else:
                    raws[mode] = compare(pair)
                    reuse_output.write_bytes(rebuilt(raws[mode]))
                samples[mode].append((time.perf_counter() - start) * 1000)
            require(document(raws["full"]) == document(raws["rebuild"]), "CLI output differed across arms")
            expected = document(raws["full"])
            require(expected != template_doc, "Comparison fixture accidentally matched the cached source")
            for html in (full_output.read_bytes(), reuse_output.read_bytes()):
                parsed, assets, slots = inspect(html)
                require(parsed == expected, "Decoded comparison/provenance changed")
                require(assets == static_assets, "Non-document envelope fields changed")
                require(replace(html, slots, [b"DOCUMENT", b"NONCE", b"NONCE"]) == normalized_template,
                        "Viewer shell changed outside comparison and nonce")
        full, reuse = (statistics.median(samples[name]) for name in ("full", "rebuild"))
        print(f"Each arm n={SAMPLES}: full HTML p50={full:.1f} ms; "
              f"JSON + template rebuild p50={reuse:.1f} ms; ratio={full / reuse:.2f}x.")
        print("Exact comparison/provenance, all non-document fields, and nonce-normalized shell verified.")
        print("Experimental synthetic CLI timings only; template seed and JCEF are excluded.")


if __name__ == "__main__":
    main()
