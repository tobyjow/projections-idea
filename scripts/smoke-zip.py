#!/usr/bin/env python3

import argparse
import hashlib
import json
import os
import platform
import re
import subprocess
import tempfile
from io import BytesIO
from pathlib import Path
from xml.etree import ElementTree
from zipfile import ZipFile


TARGETS = ("darwin-amd64", "darwin-arm64", "linux-amd64", "linux-arm64", "windows-amd64", "windows-arm64")
DESCRIPTOR = "META-INF/plugin.xml"
MANIFEST = "projection-cli.properties"
LICENSE = "META-INF/LICENSE-projections"
NATIVE_SUFFIXES = (".exe", ".dll", ".so", ".dylib", ".jnilib")
WORKFLOW = """\
name: Demo
on: [push]
jobs:
  test:
    runs-on: ubuntu-latest
    steps:
      - run: echo test
"""
DEPLOY_JOB = """\
  deploy:
    needs: test
    runs-on: ubuntu-latest
    steps:
      - run: echo deploy
"""


def require(condition, reason):
    if not condition:
        raise SystemExit(reason)


def run(cwd, env, *args, check=True):
    result = subprocess.run(
        args, cwd=cwd, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
        encoding="utf-8", errors="replace", timeout=90,
    )
    if check:
        require(result.returncode == 0, f"{args[0]} exited {result.returncode}:\n{result.stdout}")
    return result


def verify_archive(archive):
    manifests = []
    with ZipFile(archive) as plugin:
        for member in plugin.namelist():
            require("/bin/" not in member and not member.endswith(NATIVE_SUFFIXES),
                    f"Universal ZIP includes a native payload: {member}")
            if not (member.startswith("projections-idea/lib/") and member.endswith(".jar")):
                continue
            with ZipFile(BytesIO(plugin.read(member))) as jar:
                for resource in jar.namelist():
                    require(not resource.endswith(NATIVE_SUFFIXES),
                            f"Universal ZIP includes a native payload in {member}: {resource}")
                if MANIFEST in jar.namelist():
                    require(DESCRIPTOR in jar.namelist(), f"Plugin descriptor is missing from {member}")
                    descriptor = ElementTree.fromstring(jar.read(DESCRIPTOR))
                    require(descriptor.findtext("id") == "com.tobyjow.idea.plugin.projections", "Wrong IntelliJ plugin ID")
                    factory = descriptor.find("./extensions/toolWindow")
                    require(factory is not None and factory.get("factoryClass") ==
                            "com.tobyjow.projections.ui.ProjectionToolWindow", "Tool window factory is not relocated")
                    require("com/tobyjow/projections/ui/ProjectionToolWindow.class" in jar.namelist(),
                            "Registered tool window class is missing")
                    require(archive.name == f"projections-idea-{descriptor.findtext('version')}.zip",
                            "Universal ZIP name does not match plugin descriptor version")
                    build_version = "projection-build.properties"
                    require(build_version in jar.namelist(), "Plugin build version resource is missing")
                    require(jar.read(build_version).decode("ascii").strip() == f"version={descriptor.findtext('version')}",
                            "CLI cache namespace version does not match plugin descriptor version")
                    require(LICENSE in jar.namelist() and jar.getinfo(LICENSE).file_size > 0,
                            "Pinned CLI license is missing or empty")
                    manifests.append(dict(
                        row.strip().split("=", 1) for row in jar.read(MANIFEST).decode("utf-8").splitlines()
                        if row.strip() and not row.strip().startswith(("#", "!"))
                    ))
    require(len(manifests) == 1, "Expected exactly one CLI pin manifest in the plugin")
    manifest = manifests[0]
    require(re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", manifest.get("version", "")), "Missing or invalid CLI version")
    for target in TARGETS:
        require(re.fullmatch(r"[a-f0-9]{64}", manifest.get(f"{target}.sha256", "")), f"Missing or invalid digest for {target}")
    print("PASS: universal ZIP includes the CLI pins and license but no native executable")
    return manifest


def smoke_download(manifest, cache):
    arch = {"x64": "amd64", "x86_64": "amd64", "aarch64": "arm64"}.get(
        platform.machine().lower(), platform.machine().lower()
    )
    target = f"{platform.system().lower()}-{arch}"
    require(target in TARGETS, f"Unsupported host: {target}")
    version = manifest["version"]
    cli_name = "projections.exe" if target.startswith("windows-") else "projections"
    cli = (cache / version / target / cli_name).resolve()
    require(cli.is_file(), f"Verified cached CLI was not found: {cli}")
    with cli.open("rb") as binary:
        digest = hashlib.file_digest(binary, "sha256").hexdigest()
    require(digest == manifest[f"{target}.sha256"], f"Downloaded CLI does not match ZIP pin for {target}")

    with tempfile.TemporaryDirectory(prefix="projection smoke ") as directory:
        work = Path(directory)
        env = os.environ.copy()
        env.pop("PROJECTIONS_TRUST", None)
        git_config = work / "empty.gitconfig"
        git_config.touch()
        env.update(GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=str(git_config))
        require(run(work, env, cli, "--version").stdout.strip() == f"projections {version}", "Unexpected downloaded CLI version")

        repo = work / "fixture \u6295\u5f71"
        source = repo / ".github" / "workflows" / "demo.yml"
        source.parent.mkdir(parents=True)
        source.write_text(WORKFLOW, encoding="utf-8")
        run(repo, env, "git", "init", "-q")
        git = ("git", "-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid", "-c", "commit.gpgsign=false")
        run(repo, env, cli, "init", "pipeline", "--extractor", "github-actions-jobs",
            "--input", "workflowPath=.github/workflows/demo.yml", "--no-skill")
        run(repo, env, *git, "add", ".")
        run(repo, env, *git, "commit", "-qm", "Start fixture")
        source.write_text(WORKFLOW + DEPLOY_JOB, encoding="utf-8")
        run(repo, env, *git, "add", ".")
        run(repo, env, *git, "commit", "-qm", "Add deploy job")

        html = work / "comparison 投影.html"
        args = ("compare", "-p", "pipeline", "--definition-revision", "working-tree", "--html", html, "--", "HEAD~1..HEAD")
        result = run(repo, env, cli, *args).stdout
        require("Added entity deploy" in result and "Added relationship test" in result,
                f"Pipeline comparison did not report the added job and dependency:\n{result}")
        require(html.is_file() and html.stat().st_size > 0, "Comparison HTML was not produced")

        # The same commit pair is not a complete cache key for an upstream CLI comparison.
        definition, = repo.rglob("projection.json")
        config = json.loads(definition.read_text(encoding="utf-8"))
        config["title"] = "Edited without committing the definition"
        definition.write_text(json.dumps(config), encoding="utf-8")
        document = work / "edited-definition.json"
        run(repo, env, cli, "compare", "-p", "pipeline", "--definition-revision", "working-tree",
            "--output", document, "--", "HEAD~1..HEAD")
        updated = json.loads(document.read_text(encoding="utf-8"))
        require(updated["before"]["projection"]["title"] == config["title"],
                "The unchanged commit pair did not pick up the working-tree definition")

        run(repo, env, cli, "init", "spring-beans", "--extractor", "spring-di", "--no-skill")
        denied = run(repo, env, cli, "compare", "-p", "spring-beans", "--definition-revision", "working-tree",
                     "--", "HEAD~1..HEAD", check=False)
        require(denied.returncode != 0 and "--trust" in denied.stdout, "Spring command did not require trust")


def main():
    parser = argparse.ArgumentParser(description="Verify the universal Projections plugin ZIP and, optionally, its downloaded CLI.")
    parser.add_argument("--archive", type=Path, required=True)
    parser.add_argument("--cli-cache", type=Path, help="reuse the cache produced by verifyCliDownload (no second download)")
    args = parser.parse_args()
    manifest = verify_archive(args.archive)
    if args.cli_cache is not None:
        smoke_download(manifest, args.cli_cache)
        print("PASS: downloaded CLI matches the ZIP pin, rendered a pipeline diff, applied an uncommitted definition, and enforced Spring trust")


if __name__ == "__main__":
    main()
