# runmods/

Extra mods for the dev runs only (for example JEI), never needed to build. Put jars here: each run's `mods/`
folder gets them next to the pack's jars from `libs/`. Client-only mods (Sodium) go in `runmods/client/`, which
only `runClient` gets: on the dedicated server of `runServer` and `runGameTestServer` they crash at launch. The
jars here are git-ignored.
