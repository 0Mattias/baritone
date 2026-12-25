#!/bin/bash
# clean.sh RUNDIR PREFIX "shot:from-to:name,..." : each shot by itself, nothing on it, in full quality
d=$1; p=$2; C=/mnt/project-files/baritone-survival/film/clean
IFS=,; for x in $3; do IFS=: read s r n <<< "$x"; a=${r%-*}; b=${r#*-}
 f=$(awk -F'\t' -v s=$s '$2==s{print NR-1; exit}' $d/frames.tsv); read A B <<< "$(python3 -c "print(round($f+$a*30), round($f+$b*30))" | tr ' ' '\t' | tr '\t' ' ' | IFS=' ' cat)"
 A=$(python3 -c "print(round($f+$a*30))"); B=$(python3 -c "print(round($f+$b*30))")
 ffmpeg -v error -nostdin -y -i $d/film.mp4 -vf "trim=start_frame=$A:end_frame=$B,setpts=PTS-STARTPTS" -c:v libx264 -crf 13 -preset fast -pix_fmt yuv420p -movflags +faststart $C/$p$(printf %02d $((s+1)))-$n.mp4; done
