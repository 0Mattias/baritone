<p align="center">
  <img src="https://raw.githubusercontent.com/0mattias/baritone/media/banner.gif" alt="BARITONE built from magma blocks in a lava cave. Bots run over the letters and into a Nether portal." width="100%">
</p>

<p align="center"><b>Google Maps for block game.</b></p>

This is [Baritone](https://github.com/cabaletta/baritone), the Minecraft bot that walks, mines, builds and flies for you, with our own features added. It can fly out of caves, takes less of your game's time and doesn't fail as often. We're also making [Baritone Swarm](#baritone-swarm), an app that runs a group of these bots from one window. **The app isn't released yet.** The mod you can [install now](#install).

<p align="center">
  <img src="https://raw.githubusercontent.com/0mattias/baritone/media/flight.webp" alt="Flying through the Nether with #elytra" width="100%">
  <br><sub><code>#elytra</code> in the Nether, not sped up</sub>
</p>

## What's different

- `#elytra` can fly out of caves (3 blocks wide or more) and takes off again if it touches the ground. If it circles for 30 seconds and there's no way on, it lands, away from lava and water if it can.
- `#build` can place slabs under water and finish floors made of stairs or furnaces. Candles, doors and wall torches end up the way they are in the schematic. It can also stand on ladders and vines to build.
- `#mine` skips ore if you have no tool for it in your hotbar.
- It steps away from lava and fire while it works, and digs itself out of powder snow and cobwebs.
- It tries not to break spawners, shulker boxes and turtle eggs.
- If a server has several worlds behind one address, each gets its own map and home. That doesn't work if the server hides its seed.

It also takes less time per tick. Less is better:

<p align="center">
  <picture>
    <source media="(max-width: 600px) and (prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/0mattias/baritone/media/time-dark-phone.png">
    <source media="(max-width: 600px)" srcset="https://raw.githubusercontent.com/0mattias/baritone/media/time-light-phone.png">
    <source media="(prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/0mattias/baritone/media/time-dark.png">
    <img src="https://raw.githubusercontent.com/0mattias/baritone/media/time-light.png" alt="Baritone's time per tick in ms, original and ours. Walking 1.39 and 0.40, mining 1.54 and 0.47, farming 1.18 and 0.36, building 1.28 and 0.69, exploring 1.45 and 0.40, flying out 1.12 and 0.49, flying back 1.02 and 0.38, standing still 1.32 and 0.22." width="700">
  </picture>
</p>

This is only Baritone's part of the tick, so don't expect much more FPS from it, and the bot doesn't walk, mine or fly any faster.

It fails less often too. We sent both versions on the same 229 trips in 24 random worlds, and ours did 208 of them without a problem, the original 196. The big difference was small houses: ours built 22 of 22, the original 16.

<details>
<summary>More numbers</summary>

<br>

| | Slowest tick in 100 | Memory per tick | Time on other threads |
|---|---|---|---|
| Walking | 1.33 ms (was 4.36) | 245 KB (was 791) | 1.84 ms (was 2.64) |
| Mining | 1.10 ms (was 2.37) | 223 KB (was 882) | 0.22 ms (was 0.47) |
| Farming | 0.75 ms (was 2.37) | 547 KB (was 1130) | 0.37 ms (was 0.99) |
| Building | 3.30 ms (was 4.20) | 439 KB (was 1002) | 0.31 ms (was 0.59) |
| Exploring | 2.64 ms (was 5.04) | 411 KB (was 914) | 6.30 ms (was 6.69) |
| Flying out | 3.29 ms (was 4.98) | 919 KB (was 900) | 2.81 ms (was 8.49) |
| Flying back | 2.42 ms (was 4.60) | 1631 KB (was 4090) | 4.32 ms (was 17.9) |
| Standing still | 0.95 ms (was 4.87) | 39 KB (was 609) | 0.14 ms (was 0.51) |

Flying back is the way home after flying out.

The first `#mine` after starting the game takes 55 ms if you type it in chat (was 382), getting a path search ready 0.28 ms (was 4.45), caching 289 new chunks 42 ms (was 184), and drawing a farm 0.11 ms per frame (was 0.22). Drawing the path or a build got 20 to 45% slower, which is less than 0.03 ms per frame. Path searches take as long as before.

The 229 trips were walking, digging, mining, building, farming and flying, without monsters and with diamond tools. A problem is anything from losing 3 hearts to getting stuck or running out of time. Walking in the Nether went better with ours (19 of 20, the original 15), walking in the overworld one worse (14 of 24, the original 15), mostly because time ran out.

We also flew 36 routes through the Nether twice with each. Ours landed 72 of 72 times and took no damage on 69, the original 68 and 64. We used those routes while working on it, so take that one with a grain of salt.

All of this is from December 25, on Minecraft 1.21.4. We've changed more since then and haven't measured again.

</details>

[How we measured, with every number](https://github.com/0mattias/baritone/tree/media)

<p align="center">
  <img src="https://raw.githubusercontent.com/0mattias/baritone/media/temple.webp" alt="#build making a temple" width="100%">
  <br><sub><code>#build</code>, 3,294 blocks in 21 minutes, in creative, sped up 90 times</sub>
</p>

Known problems with `#build`: leave some air around the build in your schematic, or it leaves scaffolding behind. On tall, thin towers it can get stuck on its own scaffolding. Very big builds don't always finish.

## Baritone Swarm

<p align="center">
  <img src="https://raw.githubusercontent.com/0mattias/baritone/media/swarm.jpg" alt="Baritone Swarm: an island with bots on it, a list of what each one is doing, and a timeline" width="100%">
  <br><sub>19 simulated bots on a test island</sub>
</p>

**Not released yet.** It shows all your bots live in 3D. You give them orders and can replay what they did. You can also see what each bot sees, one of them or all side by side. Every bot is its own running Minecraft with its own account.

The mod's side of it works now. Point `swarmPlanner` at a program that gives the orders (it's off by default). There's [one in this repo](swarm/FIRST-TEST.md) that sends elytra bots after a flying player. You need Rust and one running game per bot.

## Install

You need Fabric, Forge or NeoForge. Lots of servers ban bots, so check the rules first.

1. Sign in to GitHub, open the builds for your version and pick the top one.
2. Download `Artifacts` at the bottom and unzip it.
3. Put the `baritone-standalone` jar for your loader in `mods` and remove any other Baritone. If another mod uses Baritone, take `baritone-api` instead.

| Minecraft | Branch | Jars |
|---|---|---|
| 1.21.4 | [`1.21.4`](https://github.com/0mattias/baritone/tree/1.21.4) | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A1.21.4+event%3Apush+is%3Asuccess) |
| 1.21.5 | [`1.21.5`](https://github.com/0mattias/baritone/tree/1.21.5) | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A1.21.5+event%3Apush+is%3Asuccess) |
| 1.21.6 to 1.21.8 | [`1.21.8`](https://github.com/0mattias/baritone/tree/1.21.8) | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A1.21.8+event%3Apush+is%3Asuccess) |
| 1.21.9, 1.21.10 | [`1.21.10`](https://github.com/0mattias/baritone/tree/1.21.10) | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A1.21.10+event%3Apush+is%3Asuccess) |
| 1.21.11 | [`1.21.11`](https://github.com/0mattias/baritone/tree/1.21.11) | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A1.21.11+event%3Apush+is%3Asuccess) |
| 26.1 | [`26.1`](https://github.com/0mattias/baritone/tree/26.1) | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A26.1+event%3Apush+is%3Asuccess) |
| 26.2 | [`26.2`](https://github.com/0mattias/baritone/tree/26.2) | [builds](https://github.com/0mattias/baritone/actions/workflows/gradle_build.yml?query=branch%3A26.2+event%3Apush+is%3Asuccess) |

All versions have the same features. For 26.3, or anything before 1.21.4, use [the original](https://github.com/cabaletta/baritone).

You can also build it yourself with Java 21, or 25 for 26.1 and 26.2 (`gradlew.bat` on Windows). The jars end up in `dist`.

```
git clone -b 1.21.4 --depth 1 https://github.com/0mattias/baritone.git
cd baritone
./gradlew build
```

If you want to go back, swap in [the original jar](https://github.com/cabaletta/baritone/releases). Your settings, homes and maps stay. Two exceptions: with several worlds behind one address only the first one keeps them, and some LAN worlds start fresh.

## Commands

You type these in chat.

| | |
|---|---|
| `#goto 1000 500` | Go there. It digs and bridges if it has to. |
| `#mine diamond_ore deepslate_diamond_ore` | Mine until you type `#stop`, die, or have no tool left that fits |
| `#stop` | Stop whatever it's doing |
| `#build house.schem` | Build a file from your `schematics` folder, starting at your feet |
| `#goal 1000 500`, then `#elytra` | Fly there. You need an elytra and more than five fireworks in your hotbar, and you have to jump off something (or `#set elytraAutoJump true`). |

It only uses your hotbar unless you `#set allowInventory true`. If it shouldn't break any blocks, `#set allowBreak false` (then `#mine` doesn't work either).

`#help` lists the rest. There's more in [USAGE.md](USAGE.md), and all settings are in [Settings.java](src/api/java/baritone/api/Settings.java).

## Credits

Most of this is not our work. Baritone was made by [leijurv](https://github.com/leijurv), Brady, [ZacSharp](https://github.com/ZacSharp), [wagyourtail](https://github.com/wagyourtail), [Babbaj](https://github.com/babbaj) and [many others](https://github.com/cabaletta/baritone/graphs/contributors). If you like it, give [their repo](https://github.com/cabaletta/baritone) a star.

If something is broken in this version, [tell us](https://github.com/0mattias/baritone/issues), not them.

[LGPL 3.0](LICENSE) with [anime exception](LICENSE-Part-2.jpg), same as the original.

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.
