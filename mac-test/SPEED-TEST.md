# The faster build: a short check for the test Mac

**The marks were set on December 24, 2026, before anybody played it.** None of them may be changed after a run. About 45 minutes. Stop after any part, what was run counts.

- **Two builds, unoptimized jars, made the same way:** *new* is the commit that the message to you names. It is part I of [JOINED-2-TEST.md](JOINED-2-TEST.md). *Old* is `claude/swarm-storm-joined` at `22830b26`.
- One game, the local 1.21.4 test server, a local account. Nothing on a public server. No code changes, no merging. `swarmPlanner` empty. **Render distance 20, on the server too.**
- "Recording" is Java's own: `jcmd <pid> JFR.start settings=profile duration=60s filename=x.jfr`, then `jfr print --stack-depth 64 --events jdk.ExecutionSample x.jfr`. Count the samples of the thread `Render thread` that have a line starting with `baritone.` in them.
- For each check report the counts of both builds, and pass or fail.

| | What | How often | Pass |
| --- | --- | --- | --- |
| 1 | The game starts, makes a new single-player world, leaves it, and joins the server | 1, new only | It does. If not, stop and send the crash report |
| 2 | Recording while standing still for 60 seconds with nothing to do, two minutes after joining | 2 each | New has at most half the samples of old |
| 3 | Recording during `#goto` to a place 400 blocks away over hills | 2 each, same start and goal | New has at most half the samples of old, and gets there |
| 4 | Start the game new, start a recording, type `#mine diamond_ore` by hand (no pasting), stop it after ten seconds | 1 each | In new, `ServerLevelStub.load` is only on threads named `Baritone-...`. In old it's on `Render thread` |
| 5 | Elytra routes H1, H7 and N1 as in the overnight run, with its server, seed, recorder and settings | 3 each, 9 flights with each build | New lands 9 of 9 and nobody dies. From "searching for safe landing spot" to "Found potential landing spot" takes new no longer than old, by the middle one of the nine |
| 6 | `#build house.schem`, `#farm 8`, `#mine 16 oak_log`, `#goto` over 200 blocks of hills | 2 each | Both do the same, and none takes over a tenth longer in new |

In 6, "the same" means the same blocks built, crops harvested and logs mined.
