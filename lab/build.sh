#!/bin/bash
# build.sh COMMIT OUT.jar [mod]: Baritone's unoptimized Fabric jar of one commit of this fork. With "mod" the lab's own little mod instead.
set -e
here=$(cd "$(dirname "$0")" && pwd); out=$(realpath -m "$2"); mkdir -p "$(dirname "$out")"
src=$(mktemp -d); cd "$src"; git init -q; git fetch -q --depth 1 "https://github.com/$GITHUB_REPOSITORY" "$1"; git checkout -q FETCH_HEAD
[ "$3" = mod ] && python3 "$here/mod.py" put .
# Maven Central first: the others hand out the descriptions of its parts, but not always the parts
for f in settings.gradle buildSrc/build.gradle; do [ -f $f ] && python3 - $f <<'P'
import re, sys
s = open(sys.argv[1]).read(); m = re.search(r"^( *)mavenLocal\(\)\n", s, re.M); c = m and m[1] + "mavenCentral()\n"
if m and s.count(c) == 1: s = s.replace(c, ""); s = s.replace(m[0], m[0] + c, 1); open(sys.argv[1], "w").write(s)
P
done
# if the lab's mod doesn't fit this version, the log says how the game's own code reads in the places that the mod touches
names() {
  local c="Screenshot|Minecraft|KeyMapping|gui/screens/ConnectScreen|gui/screens/ChatScreen|gui/screens/LevelLoadingScreen|gui/screens/Screen|gui/Gui|gui/components/events/GuiEventListener|input/KeyEvent|input/CharacterEvent|renderer/GameRenderer|multiplayer/ClientLevel"
  find ~/.gradle . -name "*.jar" -size +8M 2> /dev/null | while read -r j; do
    unzip -l "$j" 2> /dev/null | grep net/minecraft/client/Screenshot.class > /dev/null || continue
    echo "== $j"; for k in ${c//|/ }; do javap -protected -cp "$j" "net.minecraft.client.${k//\//.}" 2>&1 | grep -E "^public|grab|creen|connect|ender|extract|update\(|charTyped|keyPressed|Event\(|click|getKey|Target" || true; done; break
  done
}
chmod +x gradlew
make() { ./gradlew :fabric:build -x test -Pavailable_loaders=fabric -Pmod_version=1.0.0 > gradle.log 2>&1; }
# the sites with the parts turn a machine away now and then when many builds start at once. That's no fault of the build
# or say that a part isn't there at all, which gradle then remembers
again() { grep -qE "status code (403|429|5[0-9][0-9])|timed out|Could not find .*\.jar|was not found in any of the following" gradle.log && { echo "turned away by a site, once more in $1 s"; sleep "$1"; ./gradlew --stop > /dev/null 2>&1; rm -rf ~/.gradle/caches/modules-2/metadata-*; make; }; }
make || again 60 || again 180 || again 400 || again 600 || { grep -A3 "error:" gradle.log | head -80; tail -60 gradle.log; [ "$3" = mod ] && names; exit 1; }
jar=$(ls dist/baritone-unoptimized-fabric-*.jar)
if [ "$3" = mod ]; then python3 "$here/mod.py" take "$jar" "$out"; else cp "$jar" "$out"; fi
sha256sum "$out"
