# The flight lab: run Baritone's tests in real Minecraft, in the cloud

It lives on the branch `claude/flight-lab` of the fork and runs on GitHub's Linux machines. Every machine starts its own private Minecraft server and one to four games on it, flies one part of a test list, and throws everything away.

## Run a part

1. Get the branch: `git fetch origin claude/flight-lab && git worktree add ../lab claude/flight-lab`
2. Write what to fly into `lab/plan.txt`, one machine a line: `NAME | PART | BUILD | MORE`. For example:
   - `flat | bots | second | A1` flies the flat check of the second build
   - `routes | flights | 1a2b3c... | routes --only H1,H7 --n 3` flies two routes of any commit on the fork
   - `day | build | second vs fork | C3,C5` flies two builds side by side
   - `new | versions | v26.2 | 1 2 5` flies checks 1, 2 and 5 of the newer versions' list on Minecraft 26.2
   - `NAME*3` starts three machines with the same line
3. Commit and push. The push starts it. `BUILD` is a name out of `lab/builds.txt` or a whole commit.

An empty plan runs nothing. At most 8 machines run at once for one push, because other tasks use the same ones. **Only one session pushes at a time**: look at the running "Flight lab" runs first.

## Read the answer

- Each machine's log ends with lines like `RESULT A1 pass: ...` or `MISS` or `can not say`, with what was counted and the mark. `can not say` means that the lab's own set-up didn't work out.
- `SPEED` lines say whether the machine kept up. Good is a middle tick of 50 ms and 99% under 100 ms.
- The recordings, game logs and results are kept for 30 days as `out-NAME` at the bottom of the run's page on GitHub.
- From a cloud session: `gh api repos/0mattias/baritone/actions/runs/RUN/jobs` for the machines, `gh api repos/0mattias/baritone/actions/jobs/JOB/logs` for a log. The recordings can't be downloaded from there.

## The parts

| PART | What | MORE |
|---|---|---|
| skills | the ten skills on foot | `--only step_nether,light` |
| core | the bug hunt's 27 first checks | `1.3,1.12 --times 3` |
| batch34, batch56, batch789, batch10 | the rest of the bug hunt | numbers, or nothing for all |
| flights | routes in the Nether, and the shaft on S3-1 | `routes --only H1 --n 3`, `shaft --n 8 --fresh` |
| bots | part A: bots come down whole | `A1`, `A2a:1` to `A2b:3`, `A3` to `A12`, `--rounds N` |
| ways | part B: long ways, with the controller | `4.2` to `4.12`, `B1`, `B2`, `--rounds N` |
| build | part C | `C1` to `C5` |
| together | part D: build, farm and fish, with the controller | `5.2` to `5.14`, `--rounds N` |
| moves | part E: search, escort, swap | `search` |
| gaps | part F: the known gaps | `1,2,3`, or nothing for all |
| soar | part H: climb and dive | `B`, `C`, `D`, `E`, `F:1` |
| speed | part I: time per tick | `I2`, `I3`, `I4` |
| circling | the circling test | `1` to `8` |
| versions | the 13 checks on newer Minecraft | `1` to `13`, `start` |

## Write a new check

A part is a Python file in `lab/parts` with `run(lab, more)`. It starts a server and games, types commands, looks at the recording of every tick, and calls `lab.result(number, what, passed, counted, mark)`. `core.py` is the simplest to copy. `lab.py` starts the game.

## Keep in mind

- The fork is public, and so is everything on this branch and in the logs. No keys, no private notes.
- Local accounts only, and a server that listens on its own machine only.
- The builds under test are Gradle's own, unchanged. A little mod of the lab types, records and leaves out the drawing. What needs eyes gives `can not say` and a picture.
