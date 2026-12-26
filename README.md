<p align="center">
  <img src="https://raw.githubusercontent.com/0mattias/baritone/media/banner.gif" alt="Baritone" width="100%">
</p>

<p align="center"><b>Google Maps for block game.</b></p>

A fork of [cabaletta/baritone](https://github.com/cabaletta/baritone), the Minecraft pathfinder bot. It takes 2 to 6 times less tick time and fails fewer trips.

<p align="center">
  <img src="https://raw.githubusercontent.com/0mattias/baritone/media/flight.webp" alt="#elytra flight through the Nether" width="100%">
  <br><sub><code>#elytra</code> in the Nether, real speed.</sub>
</p>

## Compared to upstream

<p align="center">
  <picture>
    <source media="(max-width: 600px) and (prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/0mattias/baritone/media/chart-dark-phone.png">
    <source media="(max-width: 600px)" srcset="https://raw.githubusercontent.com/0mattias/baritone/media/chart-light-phone.png">
    <source media="(prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/0mattias/baritone/media/chart-dark.png">
    <img src="https://raw.githubusercontent.com/0mattias/baritone/media/chart-light.png" alt="Fork compared to upstream. Time per tick: 1.9 to 6.1 times less. Slowest ticks: 1.3 to 5.1 times shorter. Memory per tick: 2.1 to 16 times less. Background CPU: 1.4 to 4.4 times less. Trips without problems: 208 of 229, upstream 196. Houses built: 22 of 22, upstream 16. Nether walks: 19 of 20, upstream 15. Nether flights landed: 72 of 72, upstream 68." width="100%">
  </picture>
</p>

Tick times are Baritone's own, not FPS.

- **Same:** walking, mining, farming, building and flying speed, path search, map loading.
- **Slower:** drawing a path or a build, by 20 to 45% (under 0.03 ms per frame).

[All numbers and how they were measured](https://github.com/0mattias/baritone/tree/media)

## Changes

- `#elytra` flies out of caves 3 or more blocks wide and takes off again after touching the ground. After 30 seconds of circling with no way on, it lands, away from lava and water if it can.
- `#build` places slabs under water, finishes floors of stairs or furnaces, and places candles, doors and wall torches as in the schematic. It can build from ladders and vines.
- `#mine` skips ore that no tool in the hotbar can harvest.
- Steps away from lava and fire while working. Digs out of powder snow and cobwebs.
- Avoids breaking spawners, shulker boxes and turtle eggs.
- Separate map and home for each world behind one server address, unless the server hides its seed.

<p align="center">
  <img src="https://raw.githubusercontent.com/0mattias/baritone/media/temple.webp" alt="#build placing a stepped temple" width="100%">
  <br><sub><code>#build</code>, 3,294 blocks, 90x speed.</sub>
</p>

Leave air around the build in the schematic, or scaffolding stays behind. `#build` can get stuck on its own scaffolding on tall, thin towers.

## Baritone Swarm

<p align="center">
  <img src="https://raw.githubusercontent.com/0mattias/baritone/media/swarm.jpg" alt="Baritone Swarm with three bots flying, a bot list and a timeline" width="100%">
  <br><sub>Three bots following a player.</sub>
</p>

An app that controls several bots from one window. **Not released yet.**

The jars can already take orders from a planner that you run. Set `swarmPlanner` to its address (off by default). This repo has [a planner](swarm/FIRST-TEST.md) that sends elytra bots after a flying player. It needs Rust and one running game per bot.

## Install

Needs Fabric, Forge or NeoForge.

| Minecraft | Branch | Java | Jars |
|---|---|---|---|
| 1.21.4 | [`1.21.4`](https://github.com/0mattias/baritone/tree/1.21.4) | 21 | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A1.21.4+event%3Apush+is%3Asuccess) |
| 1.21.5 | [`1.21.5`](https://github.com/0mattias/baritone/tree/1.21.5) | 21 | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A1.21.5+event%3Apush+is%3Asuccess) |
| 1.21.6 to 1.21.8 | [`1.21.8`](https://github.com/0mattias/baritone/tree/1.21.8) | 21 | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A1.21.8+event%3Apush+is%3Asuccess) |
| 1.21.9, 1.21.10 | [`1.21.10`](https://github.com/0mattias/baritone/tree/1.21.10) | 21 | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A1.21.10+event%3Apush+is%3Asuccess) |
| 1.21.11 | [`1.21.11`](https://github.com/0mattias/baritone/tree/1.21.11) | 21 | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A1.21.11+event%3Apush+is%3Asuccess) |
| 26.1 | [`26.1`](https://github.com/0mattias/baritone/tree/26.1) | 25 | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A26.1+event%3Apush+is%3Asuccess) |
| 26.2 | [`26.2`](https://github.com/0mattias/baritone/tree/26.2) | 25 | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A26.2+event%3Apush+is%3Asuccess) |

All branches have the same fixes. For 26.3, or anything before 1.21.4, use [upstream](https://github.com/cabaletta/baritone).

1. Sign in to GitHub, open the builds for your version and pick the top one.
2. Download `Artifacts` at the bottom and unzip it.
3. Put the `baritone-standalone` jar for your loader in `mods` and remove any other Baritone. If another mod uses Baritone, take `baritone-api` instead.

Or build it (`gradlew.bat` on Windows). The jars end up in `dist`.

```
git clone -b 1.21.4 --depth 1 https://github.com/0mattias/baritone.git
cd baritone
./gradlew build
```

To go back, swap in [upstream's jar](https://github.com/cabaletta/baritone/releases). Settings, homes and maps stay, except that only the first world behind a server address keeps them, and some LAN worlds start fresh.

## Commands

| Command | What it does |
|---|---|
| `#goto 1000 500` | Goes there, digging and bridging where needed. |
| `#mine diamond_ore deepslate_diamond_ore` | Mines until `#stop`, death, or no tool in the hotbar fits. |
| `#build house.schem` | Builds a file from `schematics`, starting at your feet. |
| `#goal 1000 500`, then `#elytra` | Flies there. Needs an elytra and more than five fireworks in the hotbar. Jump off something to start. |

`#set allowInventory true` uses the whole inventory, not just the hotbar. `#set allowBreak false` stops it from breaking blocks, which also ends `#mine`.

`#help` lists all commands. More in [USAGE.md](USAGE.md) and [the settings](src/api/java/baritone/api/Settings.java).

## Credits

Baritone is by [leijurv](https://github.com/leijurv), Brady, [ZacSharp](https://github.com/ZacSharp), [wagyourtail](https://github.com/wagyourtail), [Babbaj](https://github.com/babbaj) and [others](https://github.com/cabaletta/baritone/graphs/contributors). Report bugs in this fork [here](https://github.com/0mattias/baritone/issues), not upstream.

License: [LGPL 3.0](LICENSE) with [anime exception](LICENSE-Part-2.jpg).

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.
