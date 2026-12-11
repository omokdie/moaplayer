#!/bin/bash
# Robolectric tests (pull to refresh, refresh storage sync, subtitle files) without Gradle.
# Needs JDK 17+, Maven with access to Maven Central, and GitHub (androidx.test monitor sources).
#   bash tools/cloud/robolectric/run.sh            # all tests
#   bash tools/cloud/robolectric/run.sh -Dtest=PullRefreshLayoutTest
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
REPO=$(cd "$HERE/../../.." && pwd)
APP=$REPO/android/app/src/main/java/com/moa/player
WORK=${WORK:-$HOME/.cache/moa-robolectric}
M2=${M2:-$HOME/.m2/repository}
AA_VER=15-robolectric-14663667-2       # Android 15 (the tests use @Config(sdk = 35))
EP_VER=2.36.0
AT_COMMIT=94e4a83a17cd3fb56104ee5f3a385c37f73884da   # github.com/android/android-test, 2026-12-08
mkdir -p "$WORK"

# the framework jars: plain (to compile against) and instrumented (what Robolectric runs; fetched here
# so that Robolectric finds it in the local repository)
mvn -q -B dependency:get -Dartifact=org.robolectric:android-all:$AA_VER -Dtransitive=false
mvn -q -B dependency:get -Dartifact=org.robolectric:android-all-instrumented:$AA_VER-i7 -Dtransitive=false
AA=$M2/org/robolectric/android-all/$AA_VER/android-all-$AA_VER.jar

# 1) androidx.test monitor + espresso idling-resource (Robolectric needs them; they are only on Google's Maven)
MON=$WORK/androidx-test-monitor.jar
if [ ! -f "$MON" ]; then
  mvn -q -B dependency:get -Dartifact=com.google.errorprone:error_prone_annotations:$EP_VER -Dtransitive=false
  EP=$M2/com/google/errorprone/error_prone_annotations/$EP_VER/error_prone_annotations-$EP_VER.jar
  AT=$WORK/android-test
  if [ ! -d "$AT/runner/monitor" ]; then
    rm -rf "$AT" && git init -q "$AT"
    git -C "$AT" remote add origin https://github.com/android/android-test.git
    git -C "$AT" sparse-checkout set runner/monitor espresso/idling_resource
    git -C "$AT" fetch -q --depth 1 --filter=blob:none origin $AT_COMMIT
    git -C "$AT" checkout -q FETCH_HEAD
  fi
  B=$WORK/monitor-build && rm -rf "$B" && mkdir -p "$B/hidden" "$B/out"
  JC="javac -nowarn -encoding UTF-8 --release 17 -proc:none"
  # compile-time view of hidden Instrumentation APIs, then the library, then the runtime version of that class
  $JC -cp "$AA:$EP" -sourcepath "$REPO/tools/cloud/stubs" -d "$B/hidden" \
    "$AT/runner/monitor/java/androidx/test/internal/runner/hidden/ExposedInstrumentationApi.java"
  { find "$AT/runner/monitor/java" "$AT/espresso/idling_resource/java" -name "*.java" \
      | grep -v 'ExposedInstrumentationApi.java\|ActivityInvoker\$\$CC\|ActivityInvokerDesugar'
    find "$HERE/monitor" -name "*.java"; } > "$B/sources.txt"
  # the two Kotlin files of the library are replaced by the Java versions in monitor/
  $JC -cp "$AA:$EP:$B/hidden" -sourcepath "$REPO/tools/cloud/stubs" -d "$B/out" @"$B/sources.txt"
  $JC -cp "$AA:$EP:$B/out" -sourcepath "$REPO/tools/cloud/stubs" -d "$B/out" \
    "$AT/runner/monitor/java/androidx/test/internal/runner/runtime/ExposedInstrumentationApi.java"
  rm -rf "$B/out/androidx/annotation"   # compile-only stubs
  (cd "$B/out" && jar cf "$MON.tmp" .) && mv "$MON.tmp" "$MON"
fi

# 2) a Maven project around the app files under test (they need no Media3) and the tests
P=$WORK/project && rm -rf "$P" && mkdir -p "$P/src/main/java/com/moa/player" "$P/src/test/java"
cp "$HERE/pom.xml" "$P/"
for f in PullRefreshLayout MediaRepo VideoItem FolderItem Util HistoryDb Prefs MediaRef FileOps SubtitleParser; do
  ln -s "$APP/$f.java" "$P/src/main/java/com/moa/player/$f.java"
done
cp "$HERE/support/com/moa/player/R.java" "$P/src/main/java/com/moa/player/"
cp -r "$HERE/test/." "$P/src/test/java/"
mvn -B -q -f "$P/pom.xml" test -Dmonitor.jar="$MON" "$@"
echo "Robolectric tests passed"
