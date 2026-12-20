# Create: Aerospace: notes for Claude

Read `my-mc-mods\CLAUDE.md` first (how we work, the machines, the pack); this file is the project's own notes.
Keep it current: when a task changes something here, update it before finishing. Say "not confirmed" rather
than guess.

Last updated: 2026-12-20, the scaffold (0.1.0, nothing in it yet but the setup check).

## The project

- Create: Aerospace: advanced aircraft and spacecraft mechanics for Create Aeronautics, Minecraft 1.21.1,
  NeoForge 21.1.265 (the pack's). Private, for the user's pack first; a public release is possible later.
- Git: https://github.com/mindbound/create-aerospace, branch `master`, clone at
  `my-mc-mods\create-aerospace`. Our regular procedure: Claude makes the changes and drafts the commit message;
  the user commits and pushes. Claude never commits or pushes in this clone.
- Design doc (Claude Doc): https://claude.ai/artifact/Bq42CEYSzTQ6RMvvfNpfT2. Pack inventory for integrations:
  https://claude.ai/artifact/6hsaaKCyi7HjoSSnK8weo9.
- Mod ID `create_aerospace`, package `io.github.mindbound.createaerospace`, group `io.github.mindbound`,
  jar `create-aerospace-<version>.jar` (released as `create-aerospace-<version>-neoforge-1.21.1.jar`).
  License MIT. Java; Kotlin is allowed too (the user knows it only a little: explain Kotlin choices).

## Decisions (the user, 2026-12-20)

- Integration instead of inclusion: depend on the pack's addons (required or optional) instead of duplicating them.
- Hard dependencies: Create, Sable, the Create Aeronautics bundle (`aeronautics`, `simulated`), Create: Copycats+
  (`copycats`, the base for airframe and aerofoil parts). Everything else optional, in compat code that loads
  only when its mod is there.
- Scale: 1 block = 1 m (Minecraft, Create, Aeronautics; not glasstone's 5 m). Space at 20 km for now, matching
  Cosmonautics' `OVERWORLD_SPACE_Y = 20000`; not final.
- Spacecraft mechanics live here. The Cosmonautics fork may later go away or be replaced by parts of Aerospace
  (decided later). If fork code (GPL-3.0) moves in, the distributed mod must be GPL-3.0 from then on.
- The overlapping thruster mods stay for now; Claude may suggest which are redundant.

## Build and test

- Builds run in a Claude Code session on the PC (the user's choice): JDK 21, Gradle 8.14.3 and NeoForge 21.1.265
  cached in `%USERPROFILE%\.gradle`. Build in a scratch copy, `claude-tmp\claude\aerospace-build`, never in this
  clone; copy `src`, the Gradle files and `libs\README.md` over.
- `build.gradle` takes the dependencies from the pack's `mods` folder (`syncPackJars` into `libs\`, nested jars
  unpacked by `extractNestedJars`; `packMods` in `gradle.properties`). The run folders get the same jars
  (`syncModsFor<Run>`), plus dev-only extras from `runmods\`.
- `gradlew build`; `gradlew runGameTestServer` (fresh world each run, `src/gametest`, dev-only mod
  `create_aerospace_gametest`, template `empty`); `gradlew runClient`. `runServer` stops at the EULA until
  `run-server\eula.txt` says `eula=true` (the user's call).

## Layout

- `src/main/java/io/github/mindbound/createaerospace/CreateAerospace.java`: the mod class; logs the versions of
  the hard dependencies at common setup.
- `src/main/templates/META-INF/neoforge.mods.toml`: filled in from `gradle.properties` (`generateModMetadata`).
- `src/gametest/`: game tests (`SetupGameTests`: the hard dependencies load and resolve).

## Status

- 0.1.0 scaffold written 2026-12-20; build check: not confirmed yet.
