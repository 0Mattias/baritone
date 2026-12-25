# Getting stuck and circling: the test for the Mac

**The marks were set on December 24, 2026, before any flight with this code.** None of them may be changed after a run.

**Builds:** "the cure" is `claude/joined-2-circling` at the commit that the message to you names, which is the second joined build and nothing else but this cure. "Without" is
the second joined build itself, at the commit that [JOINED-2-TEST.md](JOINED-2-TEST.md) was flown with. Take the unoptimized jars. It comes after that list.

**Set-up:** the recorder, server, view distance and settings of the overnight run of December 21 to 22. **Record the position every tick**, the health, every rocket and every line of
chat. For M11 and S2-5 also save the blocks around the flight if the recorder can (48 blocks round it): no recording of M11 shows where it circled.
Before each flight `#set reset all`, then what the row says. Clear, elytra and 640 rockets as in [S3-1-SHAFT.md](S3-1-SHAFT.md). Local server and local accounts only.

A flight **circles** if it stays within 48 blocks for 60 seconds while it's in the air. Time limit 5 minutes for M11, else as overnight.

| # | What | World, start, goal | Setting | Flights | Pass |
| --- | --- | --- | --- | --- | --- |
| 1 | M11, the cause | seed 20261224, `560.5 90 -1054.5`, `#goal 629 -2288` | `#elytraFindWayOut false` | 4 with the cure, 2 without | None with the cure circles, dies or uses more than 40 rockets, and each lands or stops with a message in the chat. Without it, both should circle as they did before; if they don't, say so, since then this row proves nothing |
| 2 | M11 as everybody flies it | the same | none | 4 with the cure, 4 without | All 4 with the cure land within 32 blocks of the goal |
| 3 | S2-5 | seed 424242, `300.5 100 -600.5`, `#goal 300 700` | none | 20 with the cure | All land, none circles |
| 4 | The closed cave H4 | seed 7770001, `124.5 100 881.5`, `#goal 556 247` | `#elytraFindWayOut false` | 20 with the cure | At least 19 end on the ground alive within 90 seconds, none dies in lava, and none ends without a message |
| 5 | Touched down on the way | S2-5. Build a platform of 9 by 9 stone with a rim one block high in the open beside the way, 12 blocks of air round it, and note where. When the bot is past the first 200 blocks, `tp` it there | none | 10 with the cure, 2 without | At least 9 of 10 are in the air again within 6 seconds and land at the goal, none dies. Without it, both stand there |
| 6 | The same with a chest open | the platform of row 5 with a chest on it; open it by hand or by program at once and keep it open for 20 seconds, then close it | none | 2 with the cure | It stays while the chest is open, and is in the air within 6 seconds after |
| 7 | Logging out | as row 4 | also `#disconnectOnArrival true` | 3 with the cure | Each logs out standing on the ground, none in the air |
| 8 | Ordinary flights lose nothing | the 36 routes of the overnight run | none | 1 each with the cure | 36 of 36 land, nobody dies, at most 2 hit a wall, and none says "Stuck", "Found no way on" or "Touched down". A flight that did touch a ledge and took off again counts as landed, but say so |
| 9 | No hitches | from the flights of row 4 | | | No client tick over 50 ms while it looks for dry ground that isn't there in row 1 without the cure |

About 100 flights, by a guess two and a half hours. **If there's only one hour, fly 1, 2, 4 and 5.**

If row 3 or row 8 misses by one flight, fly the same route 10 times with the cure and 10 times without before calling it a failure, and report both numbers.

**Report** for each row what was counted against the mark, and pass or fail. For every flight that circled, died or stopped: the recording, the chat, and where it was.
