#!/usr/bin/env python3

import argparse
import os
import platform
import subprocess
import tempfile
from io import BytesIO
from pathlib import Path
from xml.etree import ElementTree
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[1]
TARGETS = ("darwin-amd64", "darwin-arm64", "linux-amd64", "linux-arm64", "windows-amd64", "windows-arm64")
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


def smoke(archive, target, structure_only):
    cli_name = "projections.exe" if target.startswith("windows-") else "projections"
    bundled_cli = f"projections-idea/bin/{cli_name}"
    with tempfile.TemporaryDirectory(prefix="projection smoke ") as directory:
        work = Path(directory)
        cli = work / cli_name
        with ZipFile(archive) as plugin:
            member = plugin.getinfo(bundled_cli)
            require(member.file_size > 0, "Bundled executable is empty")
            require(plugin.read("projections-idea/bin/platform.txt").decode("ascii").strip() == target,
                    "ZIP platform marker does not match the filename")
            require(plugin.getinfo("projections-idea/bin/LICENSE-projections").file_size > 0, "CLI license is empty")
            jars = [name for name in plugin.namelist()
                    if name.startswith("projections-idea/lib/") and name.endswith(".jar")]
            require(len(jars) == 1, "Expected a single plugin JAR")
            with ZipFile(BytesIO(plugin.read(jars[0]))) as jar:
                info = ElementTree.fromstring(jar.read("META-INF/plugin.xml"))
                factory = info.find("./extensions/toolWindow")
                require(factory is not None and factory.get("factoryClass") ==
                        "com.tobyjow.projections.ui.ProjectionToolWindow", "Tool window factory is not relocated")
                require("com/tobyjow/projections/ui/ProjectionToolWindow.class" in jar.namelist(),
                        "Registered tool window class is missing")
            if cli_name != "projections.exe":
                mode = (member.external_attr >> 16) & 0o777
                require(mode & 0o111, "Unix ZIP does not mark the CLI executable")
            if structure_only:
                return
            cli.write_bytes(plugin.read(member))

        if cli_name != "projections.exe":
            cli.chmod(mode)

        arch = {"x86_64": "amd64", "amd64": "amd64", "aarch64": "arm64", "arm64": "arm64"}.get(
            platform.machine().lower(), platform.machine().lower()
        )
        host = f"{platform.system().lower()}-{arch}"
        require(target == host, f"Cannot run the {target} CLI on {host}; pass --structure-only")
        env = os.environ.copy()
        env.pop("PROJECTIONS_TRUST", None)
        git_config = work / "empty.gitconfig"
        git_config.touch()
        env.update(GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=str(git_config))
        require(run(work, env, cli, "--version").stdout.strip() == "projections 0.7.0", "Unexpected bundled CLI version")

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

        run(repo, env, cli, "init", "spring-beans", "--extractor", "spring-di", "--no-skill")
        denied = run(repo, env, cli, "compare", "-p", "spring-beans", "--definition-revision", "working-tree",
                     "--", "HEAD~1..HEAD", check=False)
        require(denied.returncode != 0 and "--trust" in denied.stdout, "Spring command did not require trust")


def main():
    parser = argparse.ArgumentParser(description="Verify a Projections plugin ZIP and smoke-test its native CLI.")
    parser.add_argument("target", choices=TARGETS)
    parser.add_argument("--archive", type=Path)
    parser.add_argument("--structure-only", action="store_true")
    args = parser.parse_args()
    candidates = [args.archive] if args.archive else sorted(
        (ROOT / "build" / "distributions").glob(f"*-{args.target}.zip")
    )
    require(len(candidates) == 1,
            f"Expected exactly one ZIP for {args.target}, found {len(candidates)}; use --archive to select it")
    smoke(candidates[0], args.target, args.structure_only)
    print(f"PASS: {args.target} packaged CLI and license" +
          (" (structure only)" if args.structure_only else ", rendered pipeline diff, and Spring trust gate"))


if __name__ == "__main__":
    main()
