# libs/

Compile-only copies of the mods Aerospace builds against. They are never bundled into Aerospace's jar, and the
jars here are git-ignored.

`./gradlew syncPackJars` (run by every build) mirrors these from the pack's `mods` folder
(`packMods` in `gradle.properties`, default `C:/Games/Minecraft/instances/1.21.1/minecraft/mods`):

- `create-1.21.1-<version>.jar`: Create (with Ponder, Flywheel and Registrate nested inside)
- `sable-neoforge-1.21.1-<version>.jar`: Sable (with Sable Companion, its Rapier natives and Veil nested inside)
- `create-aeronautics-bundled-1.21.1-<version>.jar`: Aeronautics, Simulated and Offroad, all three nested
- `copycats-<version>+mc.1.21.1-neoforge.jar`: Create: Copycats+
- `guideme-<version>.jar`: GuideME, which shows the manual
- `create_controlling-neoforge-<version>-1.21.1.jar`: Create Controlling ("Control Panels"), for the cockpit console

Their nested jars are unpacked into `build/libs-nested/` for the compiler (`extractNestedJars`). Where the pack's
folder isn't there (a cloud build), put the same jars here by hand; the sync then leaves them alone.

Mods Aerospace has code for but runs without go to `libs/optional/` the same way (`optionalPackJars` in `build.gradle`), and
into a dev run only with `-Poptional`:

- `create_atmospherics-<version>.jar`: Create: Atmospherics, for its wind
- `drivebysable-<version>.jar`: Drive-By-Sable, for its cables on cockpit plates
- `gadgets-and-gizmos-bundled-<version>.jar`: Gadgets & Gizmos, for its computers. Only its library (MIT), nested inside, is compiled against
- `cc-tweaked-1.21.1-forge-<version>.jar`: CC: Tweaked, for the scripts of those computers
