#!/bin/bash
# Puts what is small enough on a branch that only this job writes, each time in place of what was there: push.sh OUT BRANCH
set -e
d=$(mktemp -d); mkdir $d/run; cd "$1"
for f in story.log server.log machine.tsv trace.tsv hurt.tsv brain.out stack.txt top.txt tap.log; do [ -f $f ] && tail -c 40000000 $f > $d/run/$f; done
grep -v "^\s*$\|STDOUT" game.log 2>/dev/null | tail -c 400000 > $d/run/game.log || true
ls back-*.log >/dev/null 2>&1 && tar cJf $d/run/back.tar.xz back-*.log
for f in *.mp4 replay.log frames.tsv first; do [ -f $f ] && cp $f $d/run/; done
# a file may have 100 MB there at most
for f in $d/run/*.mp4; do [ -f "$f" ] && [ $(stat -c %s "$f") -gt 90000000 ] && split -b 45m -d "$f" "$f." && rm "$f"; done
xz -T1 $d/run/trace.tsv 2>/dev/null || true
cd $d; git init -q; git config user.name "lab"; git config user.email "lab@users.noreply.github.com"
echo "$LAB_NAME" > run/name; git add -A; git commit -qm "$LAB_NAME"
timeout 100 git push -qf "https://x-access-token:$GITHUB_TOKEN@github.com/$GITHUB_REPOSITORY" HEAD:refs/heads/$2 || echo "push failed"
rm -rf $d
