# The controller, for the flight lab only

The part of Baritone's bot controller that leads real bots from a command line: `baritone-control run --listen 4747 -c "wait bots 4 60; goto all 0 0 164; wait there 60; stop; wait down 120; who"`.
It is version 4.2 (966c8fb) without its window, its made-up bots and its AI. `fleet`, `group-jobs`, `link`, `pilot` and `planner` are the same code.
The flight lab on `claude/flight-lab` builds it for the checks that need it. It listens on this computer only.

## Scouts

`scout 3 north 5000` sends any three bots that have `#set swarmScout true` over a strip of 5000 by 2000 blocks from where they are. `scout all 0 0 3000` takes
everything within 3000 blocks of a place, `scout all X1 Z1 X2 Z2` a square. They split it up, take over what a lost one leaves, give every
stranger about 170 blocks of room, and come home while the elytra still lasts. After `chest X Y Z` they fetch new gear there and go on by themselves.
What they find is told as it comes, and `finds` lists it, best first. With `--scouted FOLDER` all land is kept, one file for each server, with
`SERVER.finds.txt` and the map `SERVER.png` beside it, and the next order only looks at what is still missing (or at everything with `again`).

`cargo run --release -p scouts -- finds FILE` and `-- map FILE --out MAP.png` read such a file later. `cargo run --release -p fleet --example
scouts_sim -- "scout all 0 0 3000" 4 432 4 kill=300` flies made-up scouts. `crates/scouts/src/nature.json` says what the game itself builds: from
its own building pieces (`tools/templates.py`) and from worlds that nobody played in (`tools/nature.py`).
