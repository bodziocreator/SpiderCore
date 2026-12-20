# SpiderCore

Dynamic movement and web-based abilities for Minecraft Paper 1.21.6.

![Java 21](https://img.shields.io/badge/Java-21-e76f00)
![Paper 1.21.6](https://img.shields.io/badge/Paper-1.21.6-3854ad)
![Minecraft 1.21.6](https://img.shields.io/badge/Minecraft-1.21.6-507f35)
![Gradle 8.14.3](https://img.shields.io/badge/Gradle-8.14.3-02303a)
![Status Beta](https://img.shields.io/badge/Status-Beta-b45309)

[Download the beta](https://github.com/bodziocreator/SpiderCore/releases/tag/v1.0.0-beta.1) · [Installation](#installation) · [Controls](#controls) · [Developer guide](docs/DEVELOPMENT.md)

## Introduction

SpiderCore turns buildings into traversal routes. Swing from a high anchor, shorten the rope to clear a street, then release into the air toward the next wall. A single Web Shooter handles block anchors, pulls and mob restraints.

## Features

- **Web Swing** uses a rope constraint, active pumping, directional steering, braking and dynamic rope shortening.
- **Dynamic Web Zip** pulls the player toward a safe position near a surface. A timed Point Launch can carry the player over a roof edge.
- **Web Bind** temporarily restrains eligible mobs and draws particle strands toward nearby surfaces.
- **Wall traversal** includes crawling, ceiling traversal, wall running, automatic ledge climbing and directional wall jumps.
- **Strength and agility** provide melee bonuses, enhanced movement and jumping, reduced fall damage, advanced air control and dive momentum.
- **Player preferences** persist in SQLite. An optional resource pack supplies the custom 3D glove model.

## Movement System

Swing, Zip and Crawl share one movement loop. Only one controller owns a player's velocity at a time.
Swing limits outward motion while preserving tangential momentum where the rope geometry allows.
Zip accelerates and brakes toward a destination offset from the wall. Crawl checks the player's collision box against the surface.

Use **F** to release without a launch impulse. Use **Space** to commit to a launch or wall jump.

## Controls

Hold the Web Shooter in your main hand for web actions.

| Context | Input | Action |
| --- | --- | --- |
| Aiming at a block | Right-click | Attach or change the swing anchor |
| Aiming at a hostile mob | Right-click | Web Bind |
| Aiming at a block | Sneak + right-click | Web Zip |
| Swing | W / S | Pump / brake |
| Swing | A / D | Steer left / right |
| Swing | Hold Sneak | Shorten the rope |
| Swing | Space | Swing Launch |
| Zip near a clear roof edge | Tap Space | Point Launch |
| Crawl enabled | Face a nearby wall or ceiling | Attach to the surface |
| On a wall | WASD / Sprint / Sneak | Climb or move sideways / run / move precisely |
| Approaching a roof | Hold W | Climb over a clear ledge |
| On a wall | Space with optional direction | Jump away from the wall |
| Airborne with agility | WASD / hold Sneak while falling | Steer / dive |
| Swing, Zip or Crawl | F | Release or cancel |

## Requirements

- Paper 1.21.6 for Minecraft Java Edition and Java 21.
- No additional gameplay plugins or client mods are required.
- Paper resolves the SQLite JDBC library on first startup. Allow network access for that download.

## Installation

1. Download `SpiderCore-1.0.0-beta.1.jar` from the [beta release](https://github.com/bodziocreator/SpiderCore/releases/tag/v1.0.0-beta.1).
2. Stop the server, place the JAR in `plugins/` and start the server.
3. Review `config.yml`, `abilities.yml` and `messages.yml` in `plugins/SpiderCore/`. Back up this directory before upgrading.
4. Run `spider give PlayerName` in the server console with the player online and a free inventory slot.
5. Aim at a high block, right-click and hold W. Press F to release.

## Resource Pack

Download `SpiderCore-resource-pack-1.0.0-beta.1.zip` from the same release.
Place the unopened ZIP in the client's `resourcepacks/` folder and enable it under **Options → Resource Packs**.

The glove uses the `spidercore:web_shooter` item model. Gameplay identifies the item through persistent data, so the abilities remain available without the pack. Ordinary carrots on sticks keep their vanilla appearance.

## Commands

| Command | Purpose | Permission |
| --- | --- | --- |
| `/spider` | Show help | Any permission below |
| `/spider give <player>` | Give a Web Shooter | `spidercore.give` |
| `/spider crawl` | Toggle surface attachment | `spidercore.use` |
| `/spider powers` | View passive abilities | `spidercore.use` |
| `/spider powers on` or `off` | Enable or disable passive powers | `spidercore.use` |
| `/spider powers strength` or `agility` | Toggle one ability | `spidercore.use` |
| `/spider stats` | View player statistics | `spidercore.use` |
| `/spider reload` | Reload settings | `spidercore.admin` |
| `/spider debug` | View movement diagnostics | `spidercore.debug` |

Players receive `spidercore.use` by default. The other permissions default to operators.

## Building from Source

Set `JAVA_HOME` to a JDK 21 installation. Run the included Gradle Wrapper from the project root.

```sh
# Linux or macOS
./gradlew assemble

# Windows PowerShell
.\gradlew.bat assemble
```

The plugin is written to `build/libs/` and the pack to `build/distributions/`.
Use the `resourcePack` task to rebuild only the ZIP. Assembly does not run the test suite.

## Documentation

- [Development guide (Polish)](docs/DEVELOPMENT.md)
- [Blockbench and resource pack guide (Polish)](docs/RESOURCE_PACK.md)
- [Changelog](CHANGELOG.md)

## Project Status

**Beta.** Dynamic movement combinations and glove rendering still need in-game evaluation.
A rare detachment has been observed when moving from a south-facing wall to a west-facing wall.
Try the plugin on a staging server before deploying it to a live world.

## Author

Created by Majkel

Portfolio: https://majkel-3d.pages.dev

SpiderCore is an independent fan project with no official affiliation with Mojang, Microsoft or Marvel.
