# Create: Aerospace: notes for Claude

Read `my-mc-mods\CLAUDE.md` first (how we work, the machines, the pack); this file is the project's own notes.
Keep it current: when a task changes something here, update it before finishing. Say "not confirmed" rather
than guess.

Last updated: 2026-12-21 (02:10): the aero panel's grid turn moved into the block state (roll and mirror, Arets's
choice of 2026-12-20), built and tested in `claude-tmp\claude\aerospace-build-2`, uncommitted on top of 8fa41d0
(the spike, committed by the user; draft message in `claude-tmp\claude\aerospace-spike\COMMIT_MSG.txt`). Before
that, 2026-12-20 (23:40): the aero panel spike (wings step 1) written, built and tested on the PC. Before that, 17:30:
Orekit added and checked, Cosmonautics dropped; scaffold 0.1.0 committed as 941b62a, Orekit as ff9cce7.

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
  clone; copy `src`, the Gradle files and `libs\README.md` over. Since 2026-12-21 the current one is
  `aerospace-build-2` (same layout), made so a check running in the first copy wouldn't be disturbed; the first
  still holds the spike as first reported (FACING only).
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
- Dev client: `gradlew runClient`; `-PpanelTiming` times the aero panel model at the title screen, logs
  `[aero panel timing]` lines to `run\logs\latest.log` and quits (unattended). A fresh `run\` needs
  `options.txt` with `onboardAccessibility:false`, or the accessibility screen stops it before the title screen.
  The scratch copy has the pack's Sodium in `runmods\client\`, which only the client run gets (it crashes the
  dedicated test server); move it to `runmods-off\` for a client run without it. Dev clients
  log a Veil shader error (`veil:light/indirect_sphere`, 'readonly'): Veil 4.3.2 nested in Sable, not Aerospace's.
- Render checks without anyone at the PC: `claude-tmp\claude\aerospace-spike\ScratchScene.java` (scratch copy
  only, never in this clone) builds a flat creative world, places panels, assembles a Sable craft, takes
  screenshots and quits; register it in the scratch `AeroPanelClient` and add `-PpanelScene=<tag>` to the client
  run (sets `create_aerospace.scene`, `--width 1600 --height 900`). Screenshots of 2026-12-20 and 21 (`turn-*`:
  rolled and mirrored panels) in `aerospace-spike\screenshots\`.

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
- `src/main/java/.../AerospaceRegistry.java`: blocks, items, block entity types (DeferredRegister); the aero
  panel goes into the vanilla Building Blocks tab (no tab of our own yet).
- `src/main/java/.../aeropanel/`: the aero panel (wings step 1, a spike). `AeroPanelBlock` (extends Copycats+'s
  `CCWaterloggedCopycatBlock`), `AeroPanelBlockEntity` (extends `CCCopycatBlockEntity`), `AeroPanelShape` (the
  9 x 9 grid, pure data), `AeroPanelFrame` (the one table of grid axes for FACING, roll and mirror, the model's
  assembly transform, the block state's transform), `AeroPanelShapeNbt` (saved form, versioned), `AeroPanelTestShapes`,
  `AeroPanelCommands` (`/aerospace panel shape <pos> <shape>`, dev tool). `client/`: `AeroPanelModel` (extends
  `CopycatModelNeoForge`; writes face normals), `AeroPanelModelCore` (`CopycatModelCore.WithData`), `AeroPanelClient`
  (model swap, tint, listeners), `AeroPanelDevTools` (`/aerospace_client panel timing|normals`, the unattended
  timing), `SubLevelRemesh` (re-mesh on Sable sub-levels after load).
- Data: `physics_block_properties/aero_panel.json` (Sable mass and volume 0.125, placeholders), mineable axe and
  pickaxe tags (as Copycats+), `sable:always_chunk_rendering` (a one-block craft otherwise loses the material).
- `src/gametest/`: game tests (`SetupGameTests`: the hard dependencies load and resolve; `OrekitGameTests`:
  Orekit propagates an orbit with no data files; `AeroPanelGameTests`: the panel's data, every way of turning it
  (Create, vanilla, Sable with Simulated), placement, light, mass).

## Status

- 0.1.0 scaffold, committed as 941b62a. Its build and game test passed on the PC on 2026-12-20 (Gradle 8.14.3,
  Temurin 21.0.13, 1 of 1 test).
- Orekit added after that commit: build and both game tests passed on the PC on 2026-12-20 (after moving
  `additionalRuntimeClasspath` below the `neoForge` block). Jar 11.65 MB with the eight libraries nested; no
  split packages among them. Committed by the user as ff9cce7. Loading the jar in the pack itself (nested jars as
  modules): not tested yet.
- Aero panel spike (wings step 1, design doc "Ready to start"), 2026-12-20, committed by the user as 8fa41d0: build
  clean, 12 of 12 game tests passed (10 new; each checked to fail on deliberately broken code); timing 25 to
  54 us per model build, 192 quads (flat), 160 (camber_twist), 136 (wave); a dev client starts with and without
  the pack's Sodium, and screenshots show every test shape on the ground, upright and on a Sable craft, both ways.
  A review by fresh readers found five real problems: three fixed (copied panels lost their shape, the light test
  could not fail, AO outside the cell), two open (below).
- 2026-12-21: the grid's turn is in the block state (Arets's choice): FACING, `roll` (0 to 3) and `mirrored`, 96
  states with WATERLOGGED; defaults (roll 0, not mirrored) are the spike's old frame, so its saved grids stay
  valid. The block entity no longer remaps anything. Floor and ceiling panels point the chord along the look.
  Build clean, 15 of 15 game tests (13 for the panel; the new ones fail on deliberately broken code); timing
  unchanged for unturned panels, turned ones 40 to 58 us; screenshots of rolled and mirrored panels, flat,
  upright and on a craft, with and without Sodium. Uncommitted on top of 8fa41d0. Waiting: Arets's eye check,
  then the commit.

## Aero panel: what was learned (2026-12-20)

- Copycats+ gives a copycat its material as its appearance (a mixin on `CCCopycatBlock`), so neighbouring
  copycats connect textures to it: `AeroPanelBlock.getAppearance` returns the panel itself.
- Copycats+ forces `canOcclude` true inside every copycat's `BlockState` cache, so the occlusion shape must be
  empty (`getOcclusionShape`), or one cached face shape culls neighbours whatever the panel's heights.
- Create's schematic printer loads the block entity, then calls `setPlacedBy` with a null placer; the spike's
  "new panels get camber_twist" therefore applies only with a placer. Schematic printing (survival and creative)
  keeps only `writeSafe` data; `accept` runs when a schematic merges onto an existing panel.
- Every way of turning a block reaches `AeroPanelBlock.transform(BlockState, StructureTransform)`: Create's
  `StructureTransform.apply` (schematics, contraptions) directly; `Block.rotate` and `mirror` through Copycats+'s
  `ICopycatBlock.rotate`/`mirror`, which build a `StructureTransform`. Vanilla structure placement calls
  `state.mirror(m).rotate(r)` (`StructureTemplate.placeInWorld`); Sable's disassembly calls `state.rotate(rotation)`
  (`SubLevelAssemblyHelper.AssemblyTransform.apply`, used by `moveBlocks`), with positions turned by `Vec3.yRot`
  the same way (Simulated's `SimAssemblyHelper.disassembleSubLevel`, from its physics assembler and merging glue,
  passes `4 - rotation.ordinal()` quarter turns). Only Create calls the block entity's `transform`, which is why
  the turn lives in the block state. Create's `rotateFacing` and its vector rotation agree on X, Y and Z.
- Contraptions mesh from the block entity's own `getModelData()`, loaded on the client from the update tag
  (`clientPacket = true`), so the shape is written for client packets too.
- Sodium shades tilted quads from the packed vertex normals (smooth lighting), and Copycats+ keeps the source
  face's axis normal, so the model writes each quad's face normal (visible on slopes under Sodium; no change
  without it). Sable meshes sub-levels with vanilla's section compiler even under Sodium.
- Vanilla's smooth lighting weights its corner samples by a quad's position in the cell and extrapolates outside
  it (light and colour can wrap). Sable meshes sub-levels with vanilla's renderer even under Sodium, so a `tall`
  panel's out-of-cell part came out black on a craft. Fixed: no ambient occlusion for a shape that leaves its
  cell (`AeroPanelModel.useAmbientOcclusion`); Sodium's own lighter clamps and was fine.
- A game test that ends right after Sable takes a craft apart makes the server's shutdown save fail ("Body has
  been removed"): Sable drops the emptied craft a few ticks later. The test waits 25 ticks; in play it doesn't
  arise.
- Panel joints: side strips are never culled, so with translucent materials (glass) the joint between two panels
  shows as a line. Open; belongs with shared edges (build order step 3).
- Copycats+'s `BearingContraptionMixin` makes any copycat with a sail material (wool) a windmill sail; aero
  panels too. Left as is for now.
- Sable reads mass and the collider per block state only (`PhysicsBlockPropertyHelper.getMass`, collision shape
  at `BlockPos.ZERO` with no block entity); mass counts only with a non-empty collision shape. The heights can
  never reach Sable's mass or collider without something like Sable Beyond's per-block mass.
