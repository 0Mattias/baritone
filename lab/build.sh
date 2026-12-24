#!/bin/bash
# build.sh COMMIT OUT.jar [mod]: Baritone's unoptimized Fabric jar of one commit of this fork. With "mod" the lab's own little mod instead.
set -e
here=$(cd "$(dirname "$0")" && pwd); out=$(realpath -m "$2"); mkdir -p "$(dirname "$out")"
src=$(mktemp -d); cd "$src"; git init -q; git fetch -q --depth 1 "https://github.com/$GITHUB_REPOSITORY" "$1"; git checkout -q FETCH_HEAD
[ "$3" = mod ] && python3 "$here/mod.py" put .
chmod +x gradlew
./gradlew :fabric:build -x test -Pavailable_loaders=fabric -Pmod_version=1.0.0 > gradle.log 2>&1 || { tail -80 gradle.log; exit 1; }
jar=$(ls dist/baritone-unoptimized-fabric-*.jar)
if [ "$3" = mod ]; then python3 "$here/mod.py" take "$jar" "$out"; else cp "$jar" "$out"; fi
sha256sum "$out"
