for l in $(grep -l "START round" -r f b --include=*.log); do
  echo "=== LOG $l"
  # what was said in each round that is odd
  awk '/BENCH START round/{r=$0; sub(/.*START /,"",r); sub(/ .*/,"",r)} /CHAT/||/Baritone/||/WARN|ERROR/{if(!/Farm failed|Took|Given|Teleported|Success|Removed|Changed|filled|Killed|game mode/) print r": "$0}' $l | grep "^round" | cut -c1-220 | sort | uniq -c | sort -rn | head -40
  echo "--- the ones that never ended"
  for r in $(grep -o "JOB round[0-9-]* ticks=1500" $l | awk '{print $2}'); do echo "## $r"; sed -n "/START $r /,/JOB $r /p" $l | cut -c1-260 | head -60; done
  echo "--- farm failed in time: $(grep -c 'Farm failed' $l)"
done
