---
navigation:
  title: Every figure
  parent: reference/index.md
  position: 20
---

# Every figure

The rows on the diagram's right side, in short. Point at a row in the game for more.

A dash means that the diagram can't know this value here. On the design tabs, a blue value is what the design would give.

## Wing

| Row | Meaning |
|---|---|
| Area | seen from above, in m² |
| Span | from tip to tip. For a fin: height |
| Aspect ratio | span² / area |
| Mean chord | the average depth of the wing, larger parts counting more |
| Lift slope | lift coefficient gained for each degree |
| Zero lift at | the angle at which the craft lifts nothing. Negative with camber or incidence |
| Max lift (CL) | the lift coefficient when the first strip stalls |
| Stalls at | the angle of attack at that moment |
| Stall starts | where, in percent from the root to the tip |
| Span efficiency | 1 is ideal |

On a fin some rows have other names: **Force slope**, **No force at** and **Max force (CY)**. They mean the same for its force to the side.

## Section

On the Chord and NACA tabs. These are for the section alone, without what the wing's tips take away.

| Row | Meaning |
|---|---|
| Section slope | lift coefficient gained for each degree |
| Section zero lift | the angle at which it lifts nothing. Negative with camber |
| Section cl max | the largest lift coefficient it reaches before it stalls |
| Section cd min | its smallest drag coefficient. A plain panel one block deep has about 0.12 |

## Glide

| Row | Meaning |
|---|---|
| Stall speed | the slowest speed that carries the weight |
| Best glide | the flattest glide and its speed. A star: it lies at the stall |
| Wing alone | the same without body drag and Sable's drag. Shows how clean the wing is |
| Min sink | the slowest way down |
| Body drag | how much of the craft, apart from its wings, stands in the wind, in m². [Smaller is better](../physics/drag.md) |

## Balance

| Row | Meaning | Stable when |
|---|---|---|
| Static margin | how far the neutral point lies behind the center of mass, in percent of the mean chord | above 0 |
| Neutral point | on the ground, in place of the margin: how far behind the wing's center it lies | |
| Yaw in sideslip | how strongly the nose turns into air from the side | above 0 |
| Roll in sideslip | how the picked surface's dihedral rolls the craft in air from the side. Below 0 it rolls away from that air, back to level. On the Span tab | below 0 |
| Mass | with all flaps. Its tooltip shows the air and the gravity here | |

## Good to know

- Glide and balance are always those of the whole craft, whichever surface is picked.
- The rows Max lift, Stalls at and Stall starts tell of the surface you picked. While the main wing is picked, a tail that stalls first isn't noticed. Pick the tail to see its own stall. The stall speed is always the main wing's.
- A real stall comes 2 to 4 percent slower than the figure.
- Flaps count as they stand without a signal: at their neutral angle, or where a servo [holds](../parts/servo.md) them. What a lever does through a servo that centers doesn't count.
- An engine's thrust and the gaps beside flaps aren't in the figures.
- A change to the body is in the figures a second later.

## Signs

| Angle | Positive |
|---|---|
| Angle of attack, incidence, twist | nose up |
| Dihedral | tip up |
| Flap | trailing edge down. On a fin: to the left |
| Fin's toe | nose to the right |
| Fin's lean | to the right |
