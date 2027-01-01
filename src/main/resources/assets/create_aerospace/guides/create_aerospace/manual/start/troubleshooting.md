---
navigation:
  title: What went wrong?
  parent: start/index.md
  position: 30
  icon: minecraft:spyglass
---

# What went wrong?

| The craft | Because | Do this |
|---|---|---|
| dives and never pulls out | it balances where the wing lifts nothing | run the trim back if there is one; else tilt the tail more nose down, or give the wing a cambered section such as 2412 |
| rears up, falls, rears up again | it balances past the stall, or its weight is too far back | run the trim back if there is one; else tilt the tail less; if the static margin is red, move weight forward |
| swings slowly up and down | it trades height for speed and back | wait about 25 seconds, or launch it at its hands-off speed |
| banks and stays in a turn | nothing levels its wings | 4 to 6 degrees of dihedral |
| drops one wing when slow | the tips stall first | taper less, or 2 to 4 degrees of washout |
| flies sideways or backward | the flight direction is wrong, or there is no fin | press **Flight direction** on the diagram; yaw in sideslip must be above 0 |
| sinks fast, or is too slow to take off | too much of it stands in the wind, or it is too heavy for its engine | look at **Body drag** on the diagram: cover the body, close windshields with glass, pull the tips small ([Four kinds of drag](../physics/drag.md)). Then make its skin [light](../parts/solid_skin.md) with a Rigging Tool |
| falls like a stone | it gets no air force at all | see below |

## No air force at all

- The craft has fins but no level wing. The flight direction comes from the wing, so there must be one.
- It is too large: more than 1024 strips, 8 for each block of span of all wings, tails and fins.
- It is too high. In the Overworld there is no air from y 320 up.
- The panels turn on a Create bearing. There they only weigh. On a craft they fly.

## A flap doesn't move

- The craft isn't assembled. On the ground flaps are part of the wing.
- The wire is orange. Point at it with a [Rigging Tool](../parts/rigging_tool.md) set to **One wire** to read why. If it is cut, lay it again. If the flap isn't whole, mend the wing and draw the flap again.
- Nobody has the stick, or its wire goes to the other half of its foot. The front half is for pitch, the rear half for roll.
- Nothing comes in at the servo's red or blue side. It reads only those two. Look at it with goggles.
- A diagram or a painting hangs on the flap. Take it down.
- Something else is wrong with the flap itself. Pick it on the Flaps tab: the diagram says what.

## A flap moves slowly, or doesn't come back

Its servo holds. You see a brass wheel under its arm. Click the servo with both hands empty, and it goes back to the middle whenever the signal ends.

If it runs on by itself, a signal is still on. Look for a button that stays pressed, break it and put it back.

## The stick does nothing

- You have it only after a click on it, with no wrench, no Rigging Tool and no part for the wires in your hands. The display beside the hotbar shows that you do.
- Another player has it.
- Another mod's desk or joystick has the mouse. Leave that one first.

## A spool doesn't turn

- Its wire is orange. Point at it with a Rigging Tool set to **One wire** to read why, and lay it again.
- The machines on both ends together need more SU than the engine has. The whole network stands still then.

## The craft forgot which way it flies

A craft that is taken apart and assembled again without a diagram on it forgets its flight direction, and the mod guesses it anew. Leave one diagram hanging on the fuselage, and it will always know.
