#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
project="$PWD"
mkdir -p build
work=$(mktemp -d "$project/build/projections-test.XXXXXX")/idea-regression
mkdir -p "$work/classes/META-INF" "$work/plugin/lib" "$work/repo"
export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 25)}"
idea="${IDEA_PATH:-$HOME/Applications/IntelliJ IDEA.app}"
token="-Dprojections.regression.token=$work"
stop_ide() {
  ps -axo pid=,command= | awk -v token="$token" 'index($0, token) && /com.intellij.idea.Main/ && /idea.config.path=/ && !/awk -v/ {print $1}' |
    while read -r pid; do kill -TERM "$pid" 2>/dev/null || true; done
}
trap stop_ide EXIT
"$JAVA_HOME/bin/javac" -proc:none -cp "$idea/Contents/lib/*" -d "$work/classes" scripts/idea-smoke/ProjectionRegression.java
cat > "$work/classes/META-INF/plugin.xml" <<'XML'
<idea-plugin>
  <id>local.projections.regression</id>
  <name>Local Projections Regression Test</name>
  <vendor>Local</vendor>
  <version>1</version>
  <depends>com.intellij.modules.platform</depends>
  <depends>com.tobyjow.idea.plugin.projections</depends>
  <extensions defaultExtensionNs="com.intellij">
    <postStartupActivity implementation="test.ProjectionRegression"/>
  </extensions>
</idea-plugin>
XML
"$JAVA_HOME/bin/jar" --create --file "$work/plugin/lib/regression.jar" -C "$work/classes" .
(
  cd "$work/repo"
  git init -q
  git -c user.name=Fixture -c user.email=fixture@example.invalid commit -q --allow-empty -m 'No POM'
  cat > pom.xml <<'POM'
<project><artifactId>fixture-project</artifactId><dependencies><dependency><groupId>demo</groupId><artifactId>fixture</artifactId><version>1</version></dependency></dependencies></project>
POM
  git add pom.xml
  git -c user.name=Fixture -c user.email=fixture@example.invalid commit -qm 'Add POM'
  git rm -q pom.xml
  git -c user.name=Fixture -c user.email=fixture@example.invalid commit -qm 'Remove POM'
)
cat > "$work/regression.init.gradle" <<'GRADLE'
gradle.beforeProject { project ->
  project.pluginManager.withPlugin("org.jetbrains.intellij.platform") {
    def work = new File(System.getProperty("projections.regression.work"))
    project.extensions.getByName("intellijPlatform").sandboxContainer.set(new File(work, "sandbox"))
  }
}
gradle.projectsEvaluated {
  def root = rootProject
  def work = new File(System.getProperty("projections.regression.work"))
  root.tasks.named("runIde") {
    systemProperty "idea.trust.all.projects", "true"
    systemProperty "projections.regression.token", work.absolutePath
    systemProperty "user.language", "en"
    systemProperty "user.country", "US"
  }
  root.tasks.named("prepareSandbox_runIde") {
    doLast {
      root.copy {
        from(new File(work, "plugin"))
        into(sandboxPluginsDirectory.dir("projections-regression"))
      }
    }
  }
}
GRADLE
./gradlew -PideaPath="$idea" -Dprojections.regression.work="$work" -I "$work/regression.init.gradle" runIde --args="$work/repo" > "$work/run.log" 2>&1 &
launcher=$!
for ((i=0;i<90;i++)); do
  if [[ -s "$work/result.txt" ]]; then
    cat "$work/result.txt"
    printf '\n'
    grep -q '^PASS:' "$work/result.txt"
    exit
  fi
  if ! kill -0 "$launcher" 2>/dev/null; then break; fi
  sleep 1
done
tail -40 "$work/run.log" >&2
printf 'No regression result. Log: %s\n' "$work/run.log" >&2
exit 1
