#!/bin/bash
# The harness of the Alt+B window's data (/api/aden/...): every *Test class of this folder against src/aibots, each in its own empty
# folder. No game, no database, no model; nothing is written outside the temporary folder.
set -euo pipefail
cd "$(dirname "$0")"
repo="$(cd ../.. && pwd)"
jdk="$repo/tools/jdk-27/bin"
build="$(mktemp -d)"
trap 'rm -rf -- "$build"' EXIT
"$jdk/javac" -proc:none -nowarn -g -encoding UTF-8 -cp "$repo/server/libs/*" -d "$build/classes" "$repo"/src/aibots/*.java ./*.java
code=0
for file in *Test.java; do
  name="${file%.java}"
  mkdir "$build/$name"
  echo "--- $name"
  (cd "$build/$name" && "$jdk/java" -Xmx1g -Dstdout.encoding=UTF-8 -cp "$build/classes:$repo/server/libs/*" "org.l2jmobius.gameserver.aibots.$name") || code=1
done
exit "$code"
