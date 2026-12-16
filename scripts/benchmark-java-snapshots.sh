#!/usr/bin/env bash
# First build compileJava, then run the default 1,000-file or larger fixture:
#   BENCH_CLI="$PWD/build/bundled-cli/linux-amd64/projections" bash scripts/benchmark-java-snapshots.sh
#   BENCH_FILES=5000 BENCH_CLI="$PWD/build/bundled-cli/linux-amd64/projections" bash scripts/benchmark-java-snapshots.sh
set -euo pipefail
cd "$(dirname "$0")/.."
root="$PWD"
jdk="${JAVA_HOME:-$root/build/sdk/jdk25}"
idea="${IDEA_PATH:-$root/build/sdk/idea}"
[[ ! -d "$idea/Contents/lib" ]] || idea="$idea/Contents"
classes="${PROJECTIONS_CLASSES:-$root/build/classes/java/main}"
mkdir -p build
work=$(mktemp -d "$root/build/snapshot-bench.XXXXXX")
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/repo" "$work/classes"
python3 - "$work/repo" "${BENCH_FILES:-1000}" <<'PY'
from pathlib import Path
import sys
r,n=Path(sys.argv[1]),int(sys.argv[2])
if n<100: raise SystemExit("BENCH_FILES must be >=100")
for i in range(n):
    d=r/'src'/'main'/'java'/f'p{i%100}'
    d.mkdir(parents=True,exist_ok=True)
    imports=f'import p{(i+1)%100}.C{(i+1)%n};' if i+1<n else 'import p0.C0;'
    (d/f'C{i}.java').write_text(f'package p{i%100}; {imports} public class C{i} {{}}\n')
PY
(
  cd "$work/repo"
  git init -q
  git config user.name Benchmark
  git config user.email benchmark@example.invalid
  git add .
  git commit -qm baseline
  for i in 1 2; do
    printf 'package p0; public class Added%s {}\n' "$i" > "src/main/java/p0/Added$i.java"
    git add .
    git commit -qm "change $i"
  done
)
cat > "$work/SnapshotBenchmark.java" <<'JAVA'
package com.tobyjow.projections.compare;

import com.intellij.openapi.progress.ProgressIndicator;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;

public class SnapshotBenchmark {
    private static final ProgressIndicator INDICATOR = (ProgressIndicator) Proxy.newProxyInstance(
            ProgressIndicator.class.getClassLoader(), new Class<?>[]{ProgressIndicator.class}, (p,m,a) -> {
        if (m.getName().equals("checkCanceled")) return null;
        throw new AssertionError(m);
    });

    public static void main(String[] args) throws Exception {
        Path root=Path.of(args[0]), work=Path.of(args[1]);
        var expected=new HashMap<String, JavaGraph.Snapshot>();
        for (int i=2;i<args.length;i++) expected.put(args[i],JavaGraph.snapshot(root,args[i],work,INDICATOR));
        int samples=15;
        String executable=System.getenv("BENCH_CLI");
        long[] render=new long[samples], full=new long[samples];
        long[] baseline=new long[samples];
        for(int i=0;i<samples;i++){
            String a=args[2+i%2], b=args[3+i%2];
            long start=System.nanoTime();
            var old=JavaGraph.snapshot(root,a,work,INDICATOR);
            var next=JavaGraph.snapshot(root,b,work,INDICATOR);
            baseline[i]=System.nanoTime()-start;
            if (executable != null && !executable.isBlank()) {
                Path output=Files.createTempDirectory(work,"render-");
                start=System.nanoTime();
                Path html=GraphDocuments.render(Path.of(executable),output,old.document(),next.document(),
                        "java-packages","Java package dependencies","architecture",INDICATOR,Duration.ofSeconds(20));
                render[i]=System.nanoTime()-start;
                full[i]=render[i]+baseline[i];
                if(Files.size(html)==0) throw new AssertionError("Empty comparison HTML");
            }
            if(!expected.get(a).equals(old)||!expected.get(b).equals(next)) {
                throw new AssertionError("Repeated snapshot graph changed");
            }
        }
        Arrays.sort(baseline);
        System.out.printf("samples=%d uncached snapshot pair p50=%.3f ms, p90=%.3f ms. Exact repeated Snapshot equality verified.%n",
                samples,baseline[7]/1e6,baseline[13]/1e6);
        if(executable!=null&&!executable.isBlank()) {
            Arrays.sort(render); Arrays.sort(full);
            System.out.printf("native HTML render p50=%.3f ms, p90=%.3f ms; snapshot+render p50=%.3f ms, p90=%.3f ms.%n",
                    render[7]/1e6,render[13]/1e6,full[7]/1e6,full[13]/1e6);
        }
    }
}
JAVA
cp="$classes:$idea/lib/*"
"$jdk/bin/javac" -proc:none -cp "$cp" -d "$work/classes" "$work/SnapshotBenchmark.java"
revs=()
while IFS= read -r revision; do revs+=("$revision"); done < <(git -C "$work/repo" log --format=%H)
"$jdk/bin/java" -Xmx1g -cp "$work/classes:$cp" com.tobyjow.projections.compare.SnapshotBenchmark "$work/repo" "$work" "${revs[@]}"
