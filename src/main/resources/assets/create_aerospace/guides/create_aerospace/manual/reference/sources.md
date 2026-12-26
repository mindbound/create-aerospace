---
navigation:
  title: Where the physics comes from
  parent: reference/index.md
  position: 50
---

# Where the physics comes from

The mod doesn't make its numbers up. It uses the methods engineers used before computers were fast, and its results were compared with published measurements and calculations.

## How it works

Each wing, tail and fin is cut into strips, 8 for every block of span. Each strip sheds two vortices, and every strip feels the vortices of all the others. The strips' lift follows from the condition that the air runs along the wing at three quarters of its chord. This is **Weissinger's lifting line**. It covers aspect ratio, sweep, taper, twist, dihedral, induced drag and the downwash on a tail, all at once.

What a single strip can do comes from its section: thin airfoil theory for the angle of zero lift and the moment, and measured NACA data for the lift slope, the greatest lift and the drag.

The forces are worked out 40 times a second and given to Sable, which moves the craft.

## Sources

| Part | Source |
|---|---|
| Lifting line | J. Weissinger, 1947 |
| Lift of straight wings | E. O. Tuck, 1993 |
| Lift of swept wings | J. Weber and G. G. Brebner, ARC R&M 2882 |
| Where a tapered wing stalls | NACA Report 703 |
| Roll damping | NACA TN 1862 |
| Section shapes | NACA Reports 460 and 537 |
| Section data | NACA Report 669; Abbott and von Doenhoff, *Theory of Wing Sections* |
| NACA 0012 | C. L. Ladson, NASA TM 4074 |
| Past the stall | L. A. Viterna and R. D. Corrigan, NASA CP-2230 |
| Flaps | NACA TN 796; USAF DATCOM; A. D. Young for the drag |
| Blunt edges and bodies | S. F. Hoerner, *Fluid-Dynamic Drag* |
| Blocks behind each other | Indian Standard IS 875, part 3 |
| Skin of bodies | F. Götten and others, 2021 |
| Open cockpits | D. P. Raymer, *Aircraft Design* |

Some things had no source and are the mod's own estimates. The main ones are how a body's drag is split between front and rear, how it grows with the slope of a nose or tail, the drag of a panel's square nose, how a sharp-nosed, cambered plate stalls, how much the roundness of a nose counts, how a cambered wing stalls upside down, and how a flap loses effect past 15 degrees.

## Read on

Three books go from here to as deep as you like:

- J. D. Anderson, *Introduction to Flight*
- D. P. Raymer, *Aircraft Design: A Conceptual Approach*
- M. Simons, *Model Aircraft Aerodynamics*
