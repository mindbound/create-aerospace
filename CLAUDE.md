# Create: Aerospace: notes for Claude

Read `my-mc-mods\CLAUDE.md` first (how we work, the machines, the pack); this file is the project's own notes.
Keep it current: when a task changes something here, update it before finishing. Say "not confirmed" rather
than guess.

Last updated: 2026-12-20 (17:30): Orekit added and checked, Cosmonautics dropped. Scaffold 0.1.0 committed as 941b62a.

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
- Scale: 1 block = 1 m (Minecraft, Create, Aeronautics; not glasstone's 5 m). Space at 20 km for now (the value
  Cosmonautics used, `OVERWORLD_SPACE_Y = 20000`); not final, and now Aerospace's to decide.
- Spacecraft mechanics live here. Cosmonautics is dropped (2026-12-20): Aerospace doesn't depend on it, and
  the user removes it from the pack. Don't copy code from the Cosmonautics fork without asking: it is GPL-3.0
  and would make the distributed mod GPL-3.0.
- Orekit (Apache-2.0) is bundled for the orbital mechanics, in preparation for the space features (2026-12-20).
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
- Orekit 14.0 and Hipparchus 5.0 come from Maven Central and are bundled with `jarJar` (versions and ranges in
  `gradle.properties`). `additionalRuntimeClasspath` puts them into the dev runs, which on 1.21.1 load no plain
  library otherwise; ModDevGradle creates that configuration only once `neoForge.version` is set, so its
  `dependencies` block must come after the `neoForge` block. Keep `hipparchus_version` equal to the one in Orekit's POM. After a build, check that
  `META-INF/jarjar/metadata.json` in the jar lists orekit and all seven hipparchus modules.
- Dev runs load Veil 4.3.2 (nested in Sable), not the pack's 4.5.2: add Veil to `packJars` once Aerospace uses it.
- Sable logs "Failed to apply tag physics properties. Unknown block: copycats:copycat_catwalk" once per
  dimension: Copycats+ 3.0.11 ships data for a block it doesn't register. The pack has it too; harmless.

## Orekit rules

- Use only what needs no orekit-data: `Frame.getRoot()` and frames of our own (`TransformProvider`),
  `AbsoluteDate.ARBITRARY_EPOCH.shiftedBy(seconds)` for game time, our own bodies with mu = g R^2. Never UTC,
  UT1, ITRF, TOD, MOD, TEME, `CelestialBodyFactory`, gravity-field or space-weather data: those load
  orekit-data files, which Aerospace doesn't ship.
- Game code uses Aerospace's own orbit classes; Orekit stays behind them.
- Propagators aren't thread-safe: one per craft, on the thread that owns that craft. Orbits and dates are
  immutable and can be shared.
- Design notes: the design doc, section "Orbital mechanics (Orekit)".

## Layout

- `src/main/java/io/github/mindbound/createaerospace/CreateAerospace.java`: the mod class; logs the versions of
  the hard dependencies at common setup.
- `src/main/templates/META-INF/neoforge.mods.toml`: filled in from `gradle.properties` (`generateModMetadata`).
- `src/gametest/`: game tests (`SetupGameTests`: the hard dependencies load and resolve; `OrekitGameTests`:
  Orekit propagates an orbit with no data files).

## Status

- 0.1.0 scaffold, committed as 941b62a. Its build and game test passed on the PC on 2026-12-20 (Gradle 8.14.3,
  Temurin 21.0.13, 1 of 1 test).
- Orekit added after that commit: build and both game tests passed on the PC on 2026-12-20 (after moving
  `additionalRuntimeClasspath` below the `neoForge` block). Jar 11.65 MB with the eight libraries nested; no
  split packages among them. Loading the jar in the pack itself (nested jars as modules): not tested yet.
