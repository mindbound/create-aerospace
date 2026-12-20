# Create: Aerospace

Advanced aircraft and spacecraft mechanics for [Create Aeronautics](https://modrinth.com/mod/create-aeronautics),
on Minecraft 1.21.1 with NeoForge. Made for a private Create pack first.

Aerospace integrates with other addons instead of re-implementing them: where another mod already provides a
system (craft control from Gadgets & Gizmos or Create: Flight Control, for example), Aerospace builds on it.

## Requirements

| Mod | Version |
| --- | --- |
| NeoForge | 21.1.265 or later |
| Create | 6.0.10 |
| Sable | 2.0.6 |
| Create Aeronautics (bundle: Aeronautics, Simulated, Offroad) | 1.3.3 |
| Create: Copycats+ | 3.0.11 |

## Building

Needs JDK 21. The first build downloads ModDevGradle and NeoForge 21.1.265.

```
gradlew.bat build              ->  build\libs\create-aerospace-<version>.jar
gradlew.bat runGameTestServer  ->  the game tests on a dedicated test server; exits with the number of failures
gradlew.bat runClient          ->  a dev client in run\
```

Every build first copies the dependencies from the pack's `mods` folder into `libs\` (see `libs\README.md`); set
`packMods` in `gradle.properties` or pass `-PpackMods=<folder>` if the pack lives elsewhere.

## License

Code: MIT (see `LICENSE`).
