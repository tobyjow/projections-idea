#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
archive="$PWD/build/distributions/projections-idea-0.6.6.zip"
work=$(mktemp -d "${TMPDIR:-/tmp}/projection-smoke.XXXXXX")
trap 'rm -rf "$work"' EXIT
unzip -q "$archive" -d "$work"
cli="$work/projections-idea/bin/projections"
test -x "$cli"
test -s "$work/projections-idea/bin/LICENSE-projections"
"$cli" --version | grep -Fx 'projections 0.7.0'
mkdir "$work/repo"
cd "$work/repo"
git init -q
mkdir -p .github/workflows
cat > .github/workflows/demo.yml <<'YAML'
name: Demo
on: [push]
jobs:
  test:
    runs-on: ubuntu-latest
    steps:
      - run: echo test
YAML
"$cli" init pipeline --extractor github-actions-jobs --input workflowPath=.github/workflows/demo.yml --no-skill
git add .
git -c user.name=Example -c user.email=example@example.invalid commit -qm 'Start fixture'
cat >> .github/workflows/demo.yml <<'YAML'
  deploy:
    needs: test
    runs-on: ubuntu-latest
    steps:
      - run: echo deploy
YAML
git add .
git -c user.name=Example -c user.email=example@example.invalid commit -qm 'Add deploy job'
"$cli" compare -p pipeline --definition-revision working-tree --html "$work/comparison.html" -- HEAD~1..HEAD > "$work/result"
grep -F 'Added entity deploy' "$work/result"
grep -F 'Added relationship test' "$work/result"
test -s "$work/comparison.html"
"$cli" init spring-beans --extractor spring-di --no-skill >/dev/null
if "$cli" compare -p spring-beans --definition-revision working-tree -- HEAD~1..HEAD > "$work/denied" 2>&1; then
  echo 'Expected the Spring extractor to require trust.' >&2
  exit 1
fi
grep -F -- '--trust' "$work/denied"
printf 'ZIP, native executable, rendered comparison and default Spring trust gate passed.\n'
