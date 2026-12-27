# RocketMace

A Fabric mod for Minecraft 1.21.11 that makes a HeroBot player fight with an Elytra and Mace combo: launch, rocket up, dive, swap to chestplate, smash, repeat.

## Requirements
- Java 21 or newer
- Fabric Loader 0.20.1 or newer
- Fabric API
- HeroBot for 1.21.11
- Carpet and Carpet PVP removed (HeroBot conflicts with them)

## Build
1. Push this repo to GitHub.
2. Open **Actions** and wait for **mace** to go green.
3. Download **RocketMace** and extract it.

## Install
Put `rocketmace-1.0.0.jar`, HeroBot and Fabric API in your `mods` folder, then restart.

## Commands
Requires OP or cheats.

| Command | What it does |
|---|---|
| `/rocketmace target <player>` | Picks the opponent |
| `/rocketmace start` | Spawns RocketBot at your position and starts |
| `/rocketmace stop` | Stops and removes the bot |
| `/rocketmace status` | Shows phase, hits and misses |

## Testing
Use an open Survival world with plenty of sky. Run `target`, then `start`, and check `status` after a few dives.

## Tuning
At the top of `RocketMace.java`:
- `HEIGHT`: how high it climbs above the target
- `SWAP_AT`: distance at which it swaps Elytra for chestplate
- `REACH`: attack range

## Status
Early version. It has not been compiled or tested in-game yet.
