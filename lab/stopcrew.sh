for c in $(pgrep -f "lab/crew.py /home/claude/mc"); do K=$(pgrep -P $c); kill $c; for k in $K; do kill -KILL -- -$k; done; done; sleep 2; pgrep -c java
