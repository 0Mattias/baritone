# startcrew.sh DIR VERSION SEED MINUTES [KIT]
mkdir -p /home/claude/play/$1; cd /home/claude/play/$1
[ -n "$5" ] && export LAB_KIT=$5
setsid nohup python3 ../$2/lab/crew.py /home/claude/mc ../$2/bot.jar ../$2/baritone-brain 4 $3 $4 out 20 > crew.log 2>&1 &
