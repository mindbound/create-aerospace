---
navigation:
  title: Lift and drag
  parent: physics/index.md
  position: 10
---

# Lift and drag

A wing pushes air down, and the air pushes the wing up. The part of that force square to the oncoming air is **lift**. The part along it is **drag**.

![Forces on a wing section](forces.png)

*A wing section seen from its left end, flying to the left.*

Both grow with the speed squared, with the density of the air and with the wing's area:

**L = 0.5 ρ V² S CL**

**D = 0.5 ρ V² S CD**

| Symbol | Meaning | Unit |
|---|---|---|
| L, D | lift and drag | pN |
| ρ (rho) | density of the air | kpg/m³ |
| V | speed through the air | m/s |
| S | wing area, seen from above | m² |
| CL, CD | lift and drag coefficient | none |

One block is one meter. Masses are in kpg and forces in pN, as everywhere in Create Aeronautics.

Fly twice as fast and you get four times the lift. The coefficients hold everything else: the wing's shape, and its angle to the air.

## Angle of attack

The angle between the wing and the oncoming air is the **angle of attack**, α (alpha). It isn't the angle to the ground. A craft that sinks steeply with a level nose has a large angle of attack.

Up to the [stall](stall.md), lift grows in a straight line with α:

**CL = a (α − α₀)**

Here a is the **lift slope**, about 0.07 to 0.09 per degree for a usual wing, and α₀ is the angle of zero lift. On the diagram these are the rows "Lift slope" and "Zero lift at". The diagram measures α from the craft's level line, so a wing set 2 degrees nose up already lifts when the craft flies level.

## In steady flight

In level flight, when nothing changes, lift carries the weight: L = W = m g. In a glide it is a few percent less, as [Gliding](gliding.md) shows. That fixes the speed for each angle of attack:

**V = √( 2 W / (ρ S CL) )**

Fast flight needs a small angle, slow flight a large one. To fly slowly, you need a large wing, a light craft, or a high CL.

## The air in this world

| | Here | On Earth |
|---|---|---|
| Gravity g | 11 m/s² | 9.81 m/s² |
| Density at sea level | 0.2 kpg/m³ | 1.225 kg/m³ |
| Density halves every | 173 blocks | about 6.7 km from sea level, less further up |
| Drag on every craft, whatever its shape | yes | no |

The air thins out as you climb, and in the Overworld it ends at y 320. The same craft must fly faster high up.

![Density by height](density.png)

*Density of the Overworld's air by height, and how much faster a craft must fly there.*

| y | Density | Speeds |
|---|---|---|
| 0 | 0.257 | × 0.88 |
| 63 | 0.200 | × 1.00 |
| 150 | 0.141 | × 1.19 |
| 250 | 0.095 | × 1.45 |
| 300 | 0.061 | × 1.81 |
| 320 | 0 | no lift |

Other dimensions have their own air, and a server or a data pack can change all of it. Once the craft is assembled, the tooltip of "Mass" on the diagram shows the true density and gravity at the craft's height.

## What is left out

Of this mod's blocks only aero panels make lift. The sails of Create and Create Simulated have a simple lift and drag of their own, which come from Sable. The diagram doesn't count them. A fuselage has [drag](drag.md) by its shape, but no lift, and it doesn't turn the nose into the wind or out of it.

There is no sound barrier, no ground effect, and a propeller's wash doesn't reach the wings.
