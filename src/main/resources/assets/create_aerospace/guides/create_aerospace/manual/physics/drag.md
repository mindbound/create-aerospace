---
navigation:
  title: Three kinds of drag
  parent: physics/index.md
  position: 40
---

# Three kinds of drag

Drag costs height in a glide and thrust in powered flight. In this world it has three parts, and they need different cures.

## Profile drag

The air rubs along the skin and leaves a wake behind the thickest part. This grows with the wing's area and with V². It depends only a little on the lift:

**cd = cd₀ + 0.0035 (cl − cl₀)²**

cd₀ is the least drag, and cl₀ is the lift at which the section has it: 0 for 0012, 0.15 for 2412 and 0.3 for 4412. Close to the stall cd is about twice cd₀.

A clean section has a cd₀ of about 0.008. A plain panel one block deep has 0.119. Cure: a proper section with a closed trailing edge.

## Induced drag

Under the wing the pressure is higher than above it, so air flows around the tips and rolls up into two vortices. Making them takes work, and the wing feels it as drag:

**CDi = CL² / (π A e)**

A is the wing's [aspect ratio](whole_wings.md), its span squared over its area, and e is the span efficiency, about 1 for a good wing. Induced drag is the price of lift. It is largest in slow flight, where CL is high. Cure: more span.

## Universal drag

Sable slows down **every** craft, whatever its shape: it takes 9 percent of the speed in each second.

**Du = 0.09 m V**

Earth has nothing like it. It grows with the craft's mass, not with its size, and no shape helps against it. Cure: a light craft that flies slowly.

![The three parts of the drag by speed](drag_parts.png)

*The drag of the whole first glider by speed near sea level. The universal drag is the largest part at every speed it can fly at.*

## What this means for a design

On Earth a glider flies fast and flat because only the first two count. Here the third one sets a limit that no wing can beat. The flattest glide at a speed V is

**L/D = g / (0.09 V) = 122 / V**

At 12 m/s that is 10 : 1, and at 20 m/s it is 6 : 1. So the best gliders here are **light, large and slow**. In powered flight you need thrust for all three. A craft of 40 kpg at 15 m/s needs 54 pN for the universal drag alone. [Gliding](gliding.md) shows how to work out the whole thrust.
