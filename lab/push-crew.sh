#!/bin/bash
# Like push.sh, with a folder for each bot: push-crew.sh OUT BRANCH
set -e
d=$(mktemp -d); mkdir $d/run; cd "$1"
for f in crew.log story.log server.log machine.tsv brain.out; do [ -f $f ] && tail -c 40000000 $f > $d/run/$f; done
for b in Bot*; do
  [ -d $b ] || continue
  mkdir -p $d/run/$b
  for f in story.log trace.tsv hurt.tsv tap.log; do [ -f $b/$f ] && tail -c 40000000 $b/$f > $d/run/$b/$f; done
  grep -v "^\s*$" $b/game.log 2>/dev/null | tail -c 150000 > $d/run/$b/game.log || true
  ls $b/back-*.log >/dev/null 2>&1 && tar cJf $d/run/$b/back.tar.xz $b/back-*.log
  xz -T1 $d/run/$b/trace.tsv 2>/dev/null || true
done
cd $d; git init -q; git config user.name "lab"; git config user.email "lab@users.noreply.github.com"
echo "$LAB_NAME" > run/name; git add -A; git commit -qm "$LAB_NAME"
timeout 100 git push -qf "https://x-access-token:$GITHUB_TOKEN@github.com/$GITHUB_REPOSITORY" HEAD:refs/heads/$2 || echo "push failed"
rm -rf $d
