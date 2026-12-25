# The controller, for the flight lab only

The part of Baritone's bot controller that leads real bots from a command line: `baritone-control run --listen 4747 -c "wait bots 4 60; goto all 0 0 164; wait there 60; stop; wait down 120; who"`.
It is version 4.3 (b541bf5) without its window, its made-up bots and its AI. `fleet`, `group-jobs`, `link`, `pilot` and `planner` are the same code.
The flight lab on `claude/flight-lab` builds it for the checks that need it. It listens on this computer only.
