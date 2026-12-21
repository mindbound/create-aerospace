# Create: Aerospace: notes for Claude

Read `my-mc-mods\CLAUDE.md` first (how we work, the machines, the pack); this file is the project's own notes.
Keep it current: when a task changes something here, update it before finishing. Say "not confirmed" rather
than guess.

Last updated: 2026-12-21 (05:54): wings step 3 committed by the user as 8a3d6d2 (both parts in one commit), and
Arets's eye check passed with Sodium (every step; drags smooth, undo and redo keys work, Sable crafts fine); the run
without Sodium comes later. Before that, 04:40: wings step 3, shaping, written in two parts (the coordinator's brief; Arets
chose "aim and hold right-click" for dragging): part 1, the data and the server side (format v2 with design and
offsets, in-plane edges, shared edges, placement, the edit service, undo, payloads, dev commands); part 2, the wrench's
shaping mode. Built and tested in `claude-tmp\claude\aerospace-build-2`; uncommitted on top of ac3a93a, with two
commit drafts and patches in `claude-tmp\claude\aerospace-shaping\` (the notes of 03:23 below go with part 1).
Before that, 03:23: the turn change is committed (ac3a93a, by the user); the blank-copycat finding
is fixed in the pack by packfixes 1.46.0 (`copycat_blank_redraw`), nothing changed in Aerospace. Before that, 02:10: the aero panel's grid turn moved into the block state (roll and mirror, Arets's
choice of 2026-12-20), built and tested in `claude-tmp\claude\aerospace-build-2`. Before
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
- Game tests use two templates: `empty` (1 x 1 x 1) and `panel_field` (24 x 6 x 24, empty), for tests that place
  several panels or a copy of them. Panel tests that need a player use `FakePlayerFactory` with a fresh profile:
  `makeMockServerPlayerInLevel` gets other mods' payloads (Simulated's), which its test connection refuses.
- Mutation checks (scratch only): `claude-tmp\claude\aerospace-shaping\mutate.py` breaks one rule at a time in the
  scratch copy's sources and runs the game tests; every mutation must fail a test. Don't sync the scratch copy while
  it runs (about a minute a mutation).
- Shaping harnesses (scratch only, in `claude-tmp\claude\aerospace-spike\`): `ScratchShaping.java` (two hand-shaped
  8 x 8 wings, one on a craft; screenshots and section re-mesh timing) and `ScratchShapingMode.java` (clicks and holds
  the use key itself: enters the shaping mode, drags a height, an edge in the plane, undo and redo, then on a craft;
  frame time, re-meshed sections, screenshots). Register them in the scratch `AeroPanelClient` and run the client with
  `-PshapingTag=<tag>` (the scratch `build.gradle` sets `create_aerospace.shapingTag` and 1600 x 900).
- `/aerospace_client panel remesh [runs]` times a re-mesh of the looked-at block's chunk section the vanilla way
  (also how Sable builds its crafts' sections under Sodium).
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
- `src/main/java/.../aeropanel/`: the aero panel (wings steps 1 and 3). `AeroPanelBlock` (extends Copycats+'s
  `CCWaterloggedCopycatBlock`; placement and adoption; the wrench), `AeroPanelBlockEntity` (extends
  `CCCopycatBlockEntity`; the data, and on the client the shaping prediction), `AeroPanelLayer` (one layer: heights
  and edge offsets), `AeroPanelData` (design + offsets), `AeroPanelShape` (the resolved shape: limits, Coons
  places, fold and extent checks), `AeroPanelFrame` (the one table of grid axes for FACING, roll and mirror, the
  model's assembly transform, the block state's transform), `AeroPanelShapeNbt` (saved form, v2, reads v1),
  `AeroPanelSharing` (shared points, groups, the invariant check, placement adoption), `AeroPanelEdits` (the edit
  service, server and client prediction), `AeroPanelHistory` (undo and redo), `AeroPanelNetwork` (payloads, checks,
  rate limit), `AeroPanelGizmo` (ray-to-axis, picking, snapping), `AeroPanelTestShapes`, `AeroPanelCommands`
  (`/aerospace panel shape|height|edge|clear|cleargroup|undo|redo|check`, dev tools). `client/`: `AeroPanelModel`
  (extends `CopycatModelNeoForge`; writes face normals), `AeroPanelModelCore` (`CopycatModelCore.WithData`; moves
  vertices in the plane too), `AeroPanelClient` (model swap, tint, listeners), `AeroPanelShapingMode` (the wrench's
  mode: entering, picking, dragging, prediction, leaving), `AeroPanelMarkers` (the grid points drawn),
  `AeroPanelKeys` (the mode's keys), `AeroPanelDevTools` (`/aerospace_client panel timing|normals|remesh`, the
  unattended timing), `SectionRemeshTimer`, `SubLevelRemesh` (re-mesh on Sable sub-levels after load).
- Data: `physics_block_properties/aero_panel.json` (Sable mass and volume 0.125, placeholders), mineable axe and
  pickaxe tags (as Copycats+), `sable:always_chunk_rendering` (a one-block craft otherwise loses the material).
- `src/gametest/`: game tests (`SetupGameTests`: the hard dependencies load and resolve; `OrekitGameTests`:
  Orekit propagates an orbit with no data files; `AeroPanelGameTests`: the panel's data, every way of turning it
  (Create, vanilla, Sable with Simulated), placement, light, mass; `AeroPanelShapingGameTests`: format v2, Coons,
  limits, shared points in every frame, random edits, placement, undo, the hand-shaped wing through saving,
  schematics and a craft; `AeroPanelNetworkGameTests`: the payload checks; `AeroPanelGizmoGameTests`: the drag maths).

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
  upright and on a craft, with and without Sodium. Committed by the user as ac3a93a (2026-12-21 02:24).
- Arets's eye checks, 2026-12-21, with Sodium: in the first copy (8fa41d0), static panels, a panel on a turning
  Create bearing and a craft with two propellers all rendered right. In the second copy (the turn change, world
  test2): a schematic placed rotated and mirrored, a craft turned and partly taken apart (each wing kept its
  bulge on the same side, Arets), a world reload; all right except blank Copycats+ copycats vanishing after the
  craft was taken apart (not Aerospace's, see below). Not yet checked: floor and ceiling placement following the
  look, the old-version panels of world test1 (copied into the second copy's saves), a run without Sodium, the
  normals comparison (the commit came before these, Arets's call).
- 2026-12-21, wings step 3 part 1 (shape data and the server side), committed as 8a3d6d2: format v2 (design + offsets,
  in-plane edge offsets, zero parts left out), Coons places, limits, shared edges in every frame, placement
  adoption, the edit service, undo and redo, payloads with their checks, dev commands. A design critique and a
  review by fresh readers found real problems (folded cells, a step at adopted edges, undo gaps, diagonal cells,
  joins drawing edges apart, ...), all fixed. Game tests: 51 of 51 for part 1 alone; mutation checks: every rule
  broken on purpose fails a test (31 mutations, all caught). Measured: a corner edit with four holders 60 to 75 us,
  an inner point 3 us; model build unchanged with in-plane offsets (38 to 55 us); a section holding a 64-panel wing
  re-meshes in about 7 ms (one flat panel's section 1 ms).
- 2026-12-21, wings step 3 part 2 (the wrench's shaping mode), committed as 8a3d6d2: works in a dev client with Sodium
  (entering, markers, hover, a height drag with the lock, an edge in the plane, undo and redo, the same on a Sable
  craft); 53 of 53 game tests. Markers for a 64-panel group (4225 points) cost about 0.5 ms a frame; a 20 Hz drag
  re-meshes about 13 sections a second on the ground, up to about 40 on a craft (points near section corners).
  Arets's eye check, 2026-12-21, with Sodium: every step passed (drags smooth and responsive, the undo and redo
  keys work, no problems on assembled Sable crafts); the run without Sodium is still to do. Then, for comparison
  only, markers faded by their angle from the view ray (full within 12 degrees, 18 % beyond 35) in the scratch copy
  (harness `claude-tmp\claude\aerospace-spike\ScratchMarkerFade.java`, the change as `marker-fade.diff` beside it);
  about 0.15 ms a frame more for 4225 markers. Arets's decision: the markers stay as they are, no fade; a config
  toggle for it maybe later. The scratch copy is back to the clone's sources.

## Shaping (wings step 3): what was learned (2026-12-21)

- With each edge's points spread evenly between its corners, the Coons patch reduces to straight interpolation
  along rows and columns, so rows never fold while the chord is positive. Cells can still fold: a corner moved in
  along both axes, or two edge points next to a corner moved in (a rounded tip). So edits search for the furthest
  value that folds nothing (each cell's turn is linear in the value), and a folded planform from data is drawn flat.
- Shared points are kept as identical copies in every holder (schematics, contraptions and crafts carry them), and
  the check compares the stored values; but a value the shape has to move (a chord below 1/16) is drawn elsewhere
  though stored equal, so edits that would do that are refused (`areExtentsHeld`).
- Placement: free edges sloping straight between their corners and blending the middle and thickness keeps a new
  panel from a step or a hole; two neighbours reaching into the same cell from two sides can still fold it, and their
  reach is taken back. Placed against a panel's side (a face in its plane), a panel copies its frame; otherwise
  wings built in the air would get a perpendicular panel and share nothing.
- Copycats+ takes the material back on a plain wrench click (`ICopycatBlock.onWrenched`), and sneak + wrench calls
  that and then picks the block up; the panel overrides both, so the click is the mode's and sneak still returns the
  material. The client takes the click first (`InputEvent.InteractionKeyMappingTriggered`, cancelled).
- Sable: `player.canInteractWithBlock` is sub-level aware (Sable's mixin), so it is the reach check; on the client
  `Sable.HELPER.getContainingClient(pos).renderPose()` takes plot positions to the world for drawing, and its
  inverse takes the view ray into plot space for picking and dragging.
- A blank flat panel moved by Sable needs a redraw on its first data from the server, as Copycats+ redraws only for
  a new material (packfixes' `copycat_blank_redraw` does the same in the pack).
- NeoForge payload handlers run on the server thread by default; a payload the other side lacks refuses the login.
- Undo per panel: a step is undone only in its dimension and only for panels the player may change; joins after an
  undo keep edges closed but never fold or narrow a neighbour; a stroke merges into its step only if no one changed
  its panels in between. History is lost on logout and server stop (by design, in memory).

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
- Blank copycats (no material) vanish when Sable moves them: onto a craft (assembly) or back into the world
  (taking it apart), until something re-meshes their section; a reload brings them back. Reproduced 2026-12-21
  with and without Sodium, also with no aero panels anywhere, so it is Copycats+ with Sable, not Aerospace: the
  client meshes the section before the new block entity has model data, NeoForge's model-data refresh doesn't
  re-mesh, and Copycats+ redraws on data only when the material changes. Aero panels redraw when their shape
  arrives, and on a craft `SubLevelRemesh` re-meshes their section, which also brings back copycats beside them.
  Fixed in the pack by packfixes 1.46.0's `copycat_blank_redraw` (2026-12-21, installed); upstream is Copycats+
  #419, our comment posted by the user (draft in `packfixes\reports\`); nothing in Aerospace. Probe and reproduction harnesses in
  `claude-tmp\claude\aerospace-spike\` (`ScratchProbe`, `ScratchRepro`, which also covers Create's, multi-state and
  Additions' copycats; it is registered in a scratch copy only).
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
