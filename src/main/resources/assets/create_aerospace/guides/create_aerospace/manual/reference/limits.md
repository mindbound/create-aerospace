---
navigation:
  title: Known limits
  parent: reference/index.md
  position: 40
---

# Known limits

What doesn't work, or only roughly. Better to read it here than to find out in the air.

## In flight

- Panels that turn on a Create bearing only weigh. They give no lift.
- A wing or a flap on Create Simulated's Swivel Bearing is a craft of its own. It does lift, but if it is very light, its lift comes late. Use the [flaps](../parts/flaps.md) of this mod, or put a heavy block on it.
- A short craft without a tail and with a heavy nose shakes in pitch above 80 to 120 m/s.
- A rotor built as a craft of its own has its full lift while it hovers. Flying forward it has 83 to 96 percent.
- Angles far past the stall and flying backward are only rough.
- Many Create sails or much levitite on the same craft make the wings' lift slightly wrong, by up to 8 percent.

## Body drag

- It is counted along the flight, as the diagram's arrow shows it. A craft that flies backward or falls flat has the same.
- A body doesn't lift, and doesn't turn the nose. Only the place of its drag counts.
- A hull whose wings are all crafts of their own, on Swivel Bearings, has none. Neither has a craft without a level wing, or a block that turns on a Create bearing.
- Players and mobs have none either.
- Holes in a [hull](../parts/solid_skin.md) don't add any. Open panels do.
- Panels that stand square to the flight have none.
- Panels that go on into a wide body keep the drag of their edges there.

## On the diagram

- A fin built in steps of half its depth or more reads too low in yaw. A swept fin laid by a design doesn't.
- A flap that is deeper than the wing right up to the root is taken for the wing.
- Take a sheet down, move the craft, and hang it somewhere else: it may show another surface. Leave it hanging and it stays right.

## Airframes

- Hoops, bars and a light skin are only drawn. Nothing bumps into them, nothing can be put on them, and rain and daylight go through.
- Undo gives back what a panel looked like, not a cover that you took off. A cover copies the panels next to it when you put it on. If you then undo an earlier painting, the bays that the new cover shares with painted airframes change back, but its other panels keep the copy.
- Undo doesn't follow a craft. What you changed on the ground can't be undone once the craft is assembled, nor what you changed aboard once it has landed. Undo it before that.
- Bodies are straight, and the same on the left and on the right.
- On the ground a new hoop also goes round what isn't part of the craft but touches it, such as a wall along the row. What reaches 3 blocks out to a side, such as a hill, is left out. Pull the hoop to its size, or build the craft where nothing touches it. Once the craft is assembled, such a hoop goes by the craft's own blocks.

## Hidden parts

- A part that a contraption of Create moves shows while it rides, and may go on showing when it is back.
- The blocks beside a hidden part look as if it weren't there: a pipe ends before it, a casing shows its rim.
- A block that turns into another, such as copper that weathers, shows again.
- A part near two bodies may be kept by the other one, and shows again when your craft leaves. Hide it once your craft is assembled.
- When a craft breaks apart, a part shows again if the airframe nearest to it isn't on the same piece.
- What a Swivel Bearing holds is a craft of its own. Only an airframe on it can keep a part there hidden.
- One end of a hose or a rope draws all of it. From craft to craft, click both ends. If no airframe is near the end that draws, as on the ground, the line still shows.
- Of a large tank only what is within 8 blocks of an airframe is hidden, and one airframe keeps at most 256 blocks.
- Monitors of CC: Tweaked that make one picture, and large vector thrusters of Create: Flight Control in a cluster, are drawn by one of their blocks. Hide each of them.
- A wire of Create: Electro Energetics goes with either of its ends, but not what hangs on it. Wires of Create: Power Grid always show.

## Solid skins

- Daylight goes through a closed roof, as through glass: it is bright inside, and undead burn there.
- Lightning that strikes the roof of a craft in flight can hurt who sits right under it.
- The weight goes by the size of a [hull](../parts/solid_skin.md) and not by what it looks like. How it stands a blast goes by the look, though: a skin of obsidian costs nothing more.
- Skin only looks like its material to the craft itself: ice doesn't let it slide, slime doesn't make it bounce, and levitite doesn't lift it. Who walks on such skin does slide on ice, and falls softly on slime. Skin never burns.
- To Create: Deep Seas all skin is as strong as wool, whatever it looks like: it is crushed at the same depth.
- An end that is shot off opens at the last whole hoop, without a ragged edge.
- The skin of a body ends open after 128 airframes. Use fewer of them in a very long body: a bay can be 8 blocks long.
- A craft stands on the lowest blocks of its hull. So it can stand up to a block higher than its belly is drawn.
- The rounded edges of a hull stop people and rain, but not the ground or another craft.
- In a wild tumble someone too tall for the cabin can be stuck in its wall for a moment. Who sits in a seat isn't.
- Don't sit in a boat inside a craft that flies: with you in it, it isn't carried along and drops out of the craft.
- Under a closed roof in flight rain can still wet somebody, and put them out if they burn, unless Create: Atmospherics is installed.
- On a moving contraption of Create the hull is solid, but it is only a rough shape of its skin: thin slabs, one for each block. Nobody is kept from slipping through them in a tumble.

## Cockpit plates

- On a moving contraption of Create only the first plate of a block is solid.
- A plate that such a contraption tips onto another side lies there as a new one would, not as it was turned.
- The cables of Drive-By-Sable reach only the first plate of a block.
- Computers of CC: Tweaked find cockpit plates only with Gadgets & Gizmos installed, and then no stick, pedals or flight on Control Panels' own consoles.
- A [stick on a console](../parts/console_controls.md) sends 15 steps each way over Redstone Links. Its wires have no steps.
- Two crafts with the same frequencies steer each other while they are near.
- A receiver that leaves the range while you hold the stick may keep its last signal until it is back.

## Dials

- The engine gauge reads what turns: no thrusters, no burners.
- It can't read an engine that a Swivel Bearing holds. Linked to the bearing, it shows that engine's speed only if a shaft goes from the engine into the bearing.
- The tilt indicator reads bearings that face left or right. An engine that was taken off its bearing while tilted, and put on again so, counts from there: set **Built pointing** to up if it points up at 0.
- A dial on a corner console, or on a full-depth console of Control Panels, reads the wrong side in a mirrored copy. Link it anew.
- The hover indicator shows the way over the ground, not over the deck of a ship. When a craft lies on its back, it reads as you see the ground from there.
- A craft that was built standing on its tail gets no lift from its wings. Build it lying down.

## Flaps and wires

- Flaps of the same craft don't bump into each other.
- A flap is drawn a tenth of a second late.
- A button that is pressed at the moment a craft is assembled or taken apart stays pressed. Break it and put it back.
- Wires stay on one craft. They can't go from one craft to another.
- While a Create contraption moves (on a bearing, a piston or a train), the wires on it aren't drawn and carry nothing. They are back when it stops and turns into blocks again.
- You can't put a servo, a hook, a stick or pedals on the floor you stand on.
- A wire from the stick settles which way its flap goes when you lay it. Build on in front or behind afterward, and a flap near the middle may want its wire crossed. On the ground only what stands within 16 blocks of the stick counts, another craft too. Wire a longer craft once it is assembled.
- On a server you have the controls a moment after the click, when the message and the small display appear. Until then Left Shift still gets you off the seat.
- On a server, hitting a part from a seat may do nothing. Land and get up first, then hit it again.
