#!/usr/bin/env bash
# usage: run.sh   (from the directory that holds bench/, base/ and stack/)
set -u
ROOT=$(pwd)
RUNS=${RUNS:-5}
mkdir -p results
{
  uname -a
  case "$(uname -s)" in
    Linux) lscpu | grep -E "Model name|^CPU\(s\)|Architecture" ; grep MemTotal /proc/meminfo ;;
    Darwin) sysctl -n machdep.cpu.brand_string hw.ncpu hw.memsize ;;
    *) powershell -Command "(Get-CimInstance Win32_Processor).Name; (Get-CimInstance Win32_Processor).NumberOfLogicalProcessors; (Get-CimInstance Win32_ComputerSystem).TotalPhysicalMemory" ;;
  esac
  java -version 2>&1
} > results/machine.txt 2>&1
cat results/machine.txt

SEP=":"
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) SEP=";" ;; esac
mkdir -p tools-out
javac -d tools-out bench/tools/T1.java || exit 1

for tree in base stack; do
  cp -R bench/src/test/java/. "$tree/src/test/java/"
  (cd "$tree" && git rev-parse HEAD) > "results/$tree.commit.txt"
  for i in $(seq 1 "$RUNS"); do
    (cd "$tree" && HWBENCH_OUT="$ROOT/results/$tree.plain.$i.txt" HWBENCH_DATA="$ROOT/data" ./gradlew --no-daemon -q cleanTest test --tests '*HwBench') > "results/$tree.gradle.$i.log" 2>&1 \
      || echo "run $i of $tree failed" | tee -a results/failures.txt
  done
  # the release jar, as people run it
  (cd "$tree" && ./gradlew --no-daemon -q build -x test) > "results/$tree.build.log" 2>&1 || echo "build of $tree failed" | tee -a results/failures.txt
  jar=$(ls "$tree"/dist/baritone-standalone-1*.jar 2>/dev/null | head -1)
  if [ -n "$jar" ] && [ -d data ]; then
    for i in $(seq 1 "$RUNS"); do
      java -cp "$jar$SEP$ROOT/tools-out" T1 load "$tree/mapping/mappings-standalone.txt" data 2 5 > "results/$tree.release.$i.txt" 2>&1 \
        || echo "release run $i of $tree failed" | tee -a results/failures.txt
    done
  else
    echo "no release jar or data for $tree" | tee -a results/failures.txt
  fi
done
exit 0
