---
navigation:
  title: Four kinds of drag
  parent: physics/index.md
  position: 40
---

# Four kinds of drag

Drag costs height in a glide and thrust in powered flight. In this world it has four parts, and they need different cures. Wings have the first two, everything else on a craft has the third, and the last one comes on top.

## Profile drag

The air rubs along the skin and leaves a wake behind the thickest part. This grows with the wing's area and with V². It depends only a little on the lift:

**cd = cd₀ + 0.0035 (cl − cl₀)²**

cd₀ is the least drag, and cl₀ is the lift at which the section has it: 0 for 0012, 0.15 for 2412 and 0.3 for 4412. Close to the stall cd is about twice cd₀.

A clean section has a cd₀ of about 0.008. A plain panel one block deep has 0.119. Cure: a proper section with a closed trailing edge.

## Induced drag

Under the wing the pressure is higher than above it, so air flows around the tips and rolls up into two vortices. Making them takes work, and the wing feels it as drag:

**CDi = CL² / (π A e)**

A is the wing's [aspect ratio](whole_wings.md), its span squared over its area, and e is the span efficiency, about 1 for a good wing. Induced drag is the price of lift. It is largest in slow flight, where CL is high. Cure: more span.

## Body drag

A fuselage, an engine, wheels and a seat stand in the air's way. It piles up at a blunt front and leaves a dead wake behind a blunt rear. That costs far more than its rubbing along the sides:

**Db = ½ ρ V² × body drag area**

The row "Body drag" on the diagram gives this area. A block has 0.7 m² for its front and 0.2 m² for its rear.

| What | Body drag |
|---|---|
| one block | 0.9 m² |
| a beam of 18 blocks | 1.2 m² |
| two blocks in line, one block apart | 1.4 m² |
| a hull of blocks, 3 wide, 3 high and 16 long | 8.9 m² |
| the same with an open top | 9.9 m² |
| a body of [airframes](../parts/airframe.md), 2 wide, 2 high and 24 long with pointed ends, not covered | 4.3 m² |
| the same, [covered](../parts/airframe_cover.md) | 0.8 m² |

Cure: a slender body, a cover on every airframe, and little that sticks out. On a small craft make the skin [light](../parts/solid_skin.md): it has the same drag and a quarter of the weight. In detail:

- **Hoops without a skin count as if they were filled with blocks.** A single airframe without its cover lets the air in behind the skin, and then the rest of it does no good either.
- **Pull the tip of a nose and of a tail small.** What is left at the tip is blunt.
- **Keep slopes gentle.** Air follows a nose that widens at up to 20 degrees, which is one block to each side on a length of 3. Behind the body it follows a skin that closes at up to 15 degrees, one block on a length of 4. From 30 degrees on a tail is as bad as a flat wall.
- **What you open costs.** At each of its two ends an open panel has 1/8 m² for every block of its width. If you open a panel that slopes, the air meets it like a wall: a windshield of glass is much better than none.
- **Fill gaps.** A block close behind another one lies in its wake and has less drag. Without a gap it has next to none.
- What lies inside a closed hull or skin has none, whatever it is. A [solid skin](../parts/solid_skin.md) drags as much as a light one.

Sails, envelopes and wool have their own drag from Sable, and propellers have theirs in their thrust, so none of them is counted here.

Body drag acts where the parts stand. Legs far below the center of mass turn the nose down, a high cabin turns it up. "Hands off" on the diagram takes that into account.

## Universal drag

Sable slows down **every** craft, whatever its shape: it takes 9 percent of the speed in each second.

**Du = 0.09 m V**

Earth has nothing like it. It grows with the craft's mass, not with its size, and no shape helps against it. Cure: a light craft that flies slowly.

![The four parts of the drag by speed](drag_parts.png)

*The drag of the whole first glider by speed near sea level. The universal drag is the largest part up to 30 m/s. Its fuselage is a beam of 18 blocks.*

## What this means for a design

On Earth a glider flies fast and flat because its body is slim and there is no universal drag. Here that one sets a limit that no craft can beat. The flattest glide at a speed V is

**L/D = g / (0.09 V) = 122 / V**

At 12 m/s that is 10 : 1, and at 20 m/s it is 6 : 1. So the best gliders here are **light, slim and slow, with large wings**. In powered flight you need thrust for all four. A craft of 40 kpg at 15 m/s needs 54 pN for the universal drag alone. [Gliding](gliding.md) shows how to work out the whole thrust.
