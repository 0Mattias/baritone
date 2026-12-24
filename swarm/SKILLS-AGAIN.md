# The three skills that missed, once more

Part 6 of the first joined list met 32 of its 35 marks on December 24, at `22830b26`. Three skills failed each time. What was wrong, and what is different now:

| Skill | What was wrong | Now |
| --- | --- | --- |
| Into the End, 0 of 5 | Over the frame it's still as high as the ground beside that. It took that for having been pushed away, and went back to the edge | It goes on for as long as a frame or a portal is under it |
| Lights a portal, 0 of 5 | It stood where the side of the frame hides the ground in it, and only looked along two lines across the block | It looks for nine places on the side of a block. When none shows, it works out where one does and goes there |
| An enderman, from under a roof, 0 of 5 | It wanted to see its eyes, and those are higher than the roof | Any part of it that is in reach and in sight will do |

The marks are those of `skills.py`, set before the first run. Set-up as in part 2 of [SIXTH-TEST.md](SIXTH-TEST.md), with the commit that the message to you names. About 25 minutes:

    python3 swarm/skills.py PASSWORD --only step_end,light,enderman,step_nether,use_ground,use_wall,use_chest,bucket,eye_frame,sleep,hit,hit_zombie,hit_not

- **1. The three again:** `step_end` 5 of 5, `light` 5 of 5, `enderman` 3 of 5.
- **2. What goes the same way** and passed before: the other ten, each with its own mark. A miss there is new and matters more than one of the three.

If `step_end` passes, all ten that part 3 of SIXTH-TEST needs have passed, and the last part of the joined list can fly.
