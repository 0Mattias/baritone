#!/usr/bin/env bash
# usage: run.sh   (from the directory that holds bench/, base/ and stack/)
set -u
RUNS=${RUNS:-5}
rm -rf results data tools-out
mkdir -p results tools-out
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
javac -d tools-out bench/tools/T1.java || exit 1

for tree in base stack; do
  cp -R bench/src/test/java/. "$tree/src/test/java/"
  (cd "$tree" && git rev-parse HEAD) > "results/$tree.commit.txt"
  # compile everything once, so that the timed runs below only run
  (cd "$tree" && ./gradlew --no-daemon -q testClasses) > "results/$tree.compile.log" 2>&1 || echo "compile of $tree failed" | tee -a results/failures.txt
done

# upstream and the stack take turns, so that a machine that speeds up or slows down does it to both
for i in $(seq 1 "$RUNS"); do
  for tree in base stack; do
    (cd "$tree" && HWBENCH_OUT="../results/$tree.plain.$i.txt" HWBENCH_DATA="../data" ./gradlew --no-daemon -q cleanTest test --tests '*HwBench') > "results/$tree.gradle.$i.log" 2>&1 \
      || echo "run $i of $tree failed" | tee -a results/failures.txt
  done
done

# the release jar, as people run it
for tree in base stack; do
  (cd "$tree" && ./gradlew --no-daemon -q build -x test) > "results/$tree.build.log" 2>&1 || echo "build of $tree failed" | tee -a results/failures.txt
done
for i in $(seq 1 "$RUNS"); do
  for tree in base stack; do
    jar=$(ls "$tree"/dist/baritone-standalone-1*.jar 2>/dev/null | head -1)
    if [ -n "$jar" ] && [ -d data ]; then
      java -cp "$jar${SEP}tools-out" T1 load "$tree/mapping/mappings-standalone.txt" data 2 5 > "results/$tree.release.$i.txt" 2>&1 \
        || echo "release run $i of $tree failed" | tee -a results/failures.txt
    else
      echo "no release jar or data for $tree" | tee -a results/failures.txt
    fi
  done
done
[ -f results/failures.txt ] && exit 1
exit 0
