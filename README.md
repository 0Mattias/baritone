<p align="center">
  <img src="https://raw.githubusercontent.com/0mattias/baritone/media/banner.gif" alt="Baritone, in pixel letters over a lava lake" width="100%">
</p>

<p align="center"><b>Google Maps for block game.</b></p>

Baritone is a bot that plays Minecraft for you: tell it where to go, what to mine or what to build, and it does the walking, digging, building and flying. This is a fork of [cabaletta/baritone](https://github.com/cabaletta/baritone) that takes about two to six times less of your game's time and finishes more of what it starts.

<p align="center">
  <img src="https://raw.githubusercontent.com/0mattias/baritone/media/flight.webp" alt="A player with an elytra flies out of a canyon of basalt and lava into a blue valley" width="100%">
  <br><sub><code>#elytra</code> through the Nether, at real speed. Nobody touches the keyboard.</sub>
</p>

## Where the fork is ahead

<p align="center">
  <picture>
    <source media="(max-width: 600px) and (prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/0mattias/baritone/media/chart-dark-phone.png">
    <source media="(max-width: 600px)" srcset="https://raw.githubusercontent.com/0mattias/baritone/media/chart-light-phone.png">
    <source media="(prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/0mattias/baritone/media/chart-dark.png">
    <img src="https://raw.githubusercontent.com/0mattias/baritone/media/chart-light.png" alt="Thirty-eight numbers where the fork is ahead of upstream. Time per game tick: 1.9 to 6.1 times less. Slowest ticks: 1.3 to 5.1 times shorter. Memory thrown away: 2.1 to 16 times less. Work on other cores: 1.4 to 4.4 times less. Waits: 2 to 16 times shorter. Houses finished: 22 of 22, upstream 16. Trips without trouble: 208 of 229, upstream 196." width="100%">
  </picture>
</p>

The times are Baritone's own share, about a thousandth of a second per tick, not your frame rate.

This is only where it's ahead. **Even:** how fast it walks, mines, farms, builds and flies, how long it looks for a path, and loading the map. **Behind:** drawing a path or a build takes 20 to 45% longer, which is a few hundredths of a millisecond a frame. <a href="https://github.com/0mattias/baritone/tree/media">Every number and how it was measured</a>.

## What's different

- **Flying.** `#elytra` finds ways out of caves that are 3 blocks wide or more, takes off again after it touches the ground on the way, and notices when it's circling with nowhere to go.
- **Staying alive.** It steps away from lava and fire that reach it while it works, and digs itself out of powder snow and cobwebs.
- **Building.** Slabs go in under water, a floor of stairs or furnaces gets finished, and candles, doors and wall torches go where the plan has them. It can build from a ladder or a vine.
- **Your things.** It goes around spawners, shulker boxes and turtle eggs where it can, and `#mine` leaves ore alone when no tool in the hotbar gets anything out of it.
- **Maps and homes.** Worlds behind one server address get their own map and home, unless the server hides its seed.

<p align="center">
  <img src="https://raw.githubusercontent.com/0mattias/baritone/media/temple.webp" alt="A bot builds a stepped temple of dark stone and copper on a meadow, row by row, with a snowy mountain behind it" width="100%">
  <br><sub><code>#build</code> with 3,294 blocks, 90 times faster than it really went. The plan has air around it, so the bot takes its own scaffolding down.</sub>
</p>

Still rough: on tall, thin towers `#build` can get stuck on its own scaffolding. Wide and stepped works best.

## Many bots, one window

<p align="center">
  <img src="https://raw.githubusercontent.com/0mattias/baritone/media/swarm.jpg" alt="Baritone Swarm: Ann, Ben and Cleo fly out of a village, each outlined with a name, with a list of what they do on the left and a timeline along the bottom" width="100%">
  <br><sub>Three real games in one window, following a fourth. Drag along the bottom to go back in time.</sub>
</p>

Baritone Swarm leads several players from one window: you type `follow Runner` and watch it live in 3D. **The app isn't out yet.**

What you can have today is the half that sits in the game. Every jar of this fork can take orders from a program that you run yourself. It's off until you set `swarmPlanner`. [The planner in here](swarm/FIRST-TEST.md) is such a program: it sends a few bots with elytras after a flying player. It needs Rust and one running game per bot.

## Get it

You need Fabric, Forge or NeoForge installed, and the branch for your Minecraft.

| Minecraft | Branch | Java | Jars |
|---|---|---|---|
| 1.21.4 | [`1.21.4`](https://github.com/0mattias/baritone/tree/1.21.4) | 21 | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A1.21.4+event%3Apush+is%3Asuccess) |
| 1.21.5 | [`1.21.5`](https://github.com/0mattias/baritone/tree/1.21.5) | 21 | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A1.21.5+event%3Apush+is%3Asuccess) |
| 1.21.6 to 1.21.8 | [`1.21.8`](https://github.com/0mattias/baritone/tree/1.21.8) | 21 | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A1.21.8+event%3Apush+is%3Asuccess) |
| 1.21.9, 1.21.10 | [`1.21.10`](https://github.com/0mattias/baritone/tree/1.21.10) | 21 | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A1.21.10+event%3Apush+is%3Asuccess) |
| 1.21.11 | [`1.21.11`](https://github.com/0mattias/baritone/tree/1.21.11) | 21 | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A1.21.11+event%3Apush+is%3Asuccess) |
| 26.1 | [`26.1`](https://github.com/0mattias/baritone/tree/26.1) | 25 | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A26.1+event%3Apush+is%3Asuccess) |
| 26.2 | [`26.2`](https://github.com/0mattias/baritone/tree/26.2) | 25 | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A26.2+event%3Apush+is%3Asuccess) |

All seven have the same fixes. 26.3 and everything before 1.21.4 is [upstream's](https://github.com/cabaletta/baritone) only.

**Download.** There are no releases yet. Sign in to GitHub, open the builds of your version in the table, pick the top one and take `Artifacts` at the bottom. It's a zip with the jars for every loader.

**Or build it.** With the Java from the table, and `gradlew.bat` on Windows. The jars end up in `dist`.

```
git clone -b 1.21.4 --depth 1 https://github.com/0mattias/baritone.git
cd baritone
./gradlew build
```

Put the `baritone-standalone` jar for your loader into the `mods` folder of your game, and take any other Baritone out. If another mod talks to Baritone, use the `baritone-api` jar instead.

**Going back.** Swap the jar for [upstream's](https://github.com/cabaletta/baritone/releases). Your settings stay, and so do your homes and maps. Where a server has several worlds behind one address, only the first one's stay, and a few LAN worlds start fresh.

## First steps

Type these into the chat:

| Type | What it does |
|---|---|
| `#goto 1000 500` | goes there, and digs or bridges where it has to |
| `#mine diamond_ore deepslate_diamond_ore` | mines until you say stop, it dies, or no tool in the hotbar fits |
| `#build house.schem` | builds a file from the `schematics` folder, starting at your feet |
| `#goal 1000 500`, then `#elytra` | flies there. Wear an elytra, keep more than five fireworks in the hotbar, and jump off something. The first time it shows a notice to read |
| `#stop` | stops |

`#set allowInventory true` lets it use your whole bag and not only the hotbar. `#set allowBreak false` keeps it from breaking anything, which also ends `#mine`. `#help` lists every command. The rest is in [USAGE.md](USAGE.md) and [the list of settings](src/api/java/baritone/api/Settings.java).

Many servers don't allow bots. Ask first.

## Credits

Baritone is the work of [leijurv](https://github.com/leijurv), Brady, [ZacSharp](https://github.com/ZacSharp), [wagyourtail](https://github.com/wagyourtail), [Babbaj](https://github.com/babbaj) and [many others](https://github.com/cabaletta/baritone/graphs/contributors). This fork stands on all of it, and what's wrong with the fork is the fork's fault, not theirs. Please report it [here](https://github.com/0mattias/baritone/issues) and not there.

Same license as upstream: [LGPL 3.0](LICENSE) with [anime exception](LICENSE-Part-2.jpg).

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.
