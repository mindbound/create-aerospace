---
navigation:
  title: Designing a wing
  parent: parts/index.md
  position: 40
  icon: minecraft:filled_map
---

# Designing a wing

A design is a drawing on the sheet. The panels change only when you press **Apply**.

1. Build the wing from panels first, roughly in the outline you want.
2. Shape the design on the four tabs below. Figures it would change are blue. Their tooltip shows the wing as it is now.
3. Press **Apply**. One press is one step to undo.

**Apply never adds or removes blocks.** It moves the edges of panels that are there by half a block at most, and their surfaces to half a block above or below their cell at most. The drawing tells you where that isn't enough:

| Mark | Means | Do this |
|---|---|---|
| amber | a panel can't follow the design all the way | build closer to the outline, or clear the block in front |
| red | a panel outside the design keeps its shape | remove it, or widen the design |
| dashed squares | a panel is missing here | place one |

The other half of the wing always gets the same design.

## Planform

The outline is a row of **stations** from the root to the tip, joined by straight lines.

| Do | To |
|---|---|
| click the preset button | go through Straight, Tapered, Delta, Elliptic and As built |
| drag a corner | move the leading or trailing edge there |
| hold Shift, then drag | move the station along the span too |
| hold C while you drag | move in whole blocks |
| click a segment, then **+** | split it in two |
| click a segment, then **−** | remove its outer station. On the segment at the tip, the inner one goes instead, so the span stays |

"As built" reads the wing as it stands. The line below the drawing is about one segment, the one you clicked: its length, its chord at the outer end, and the sweep of its leading edge.

## Span

Three drawings, one below the other: the wing from behind, the angle of the section, and the lift at the stall.

| Do | To |
|---|---|
| click near a station | pick it. The Chord and NACA tabs then work on this station |
| drag its handle in the top drawing | set the dihedral |
| drag its handle in the middle one | set the twist |
| hold Shift, then drag | change only this segment or station |
| press **−** or **+** | change the dihedral by half a degree, with Shift by a tenth |

In the lowest drawing the black line is how hard each part works when the wing starts to stall. The red line is what its section can give. Keep the black line well below the red one near the tips.

**Dihedral needs height.** A panel reaches only half a block above or below its cell. For more, build the outer panels a layer higher. Then look at the button beside **−** and **+**. It says **Stepped** or **Smooth**, and a click changes it. **Smooth** runs one straight line through all the layers. **Stepped** keeps the steps. The button works only on a wing that has such steps.

Dihedral goes up to 45 degrees and twist up to 10. Both are laid together with a section. If the design has none, a drag starts one from NACA 0012.

## Chord

The section at the picked station, seen from the side with the nose to the left.

| Handle | Moves |
|---|---|
| filled squares | the upper or the lower surface |
| filled squares with Shift | both: the thickness alone |
| hollow squares | the camber line |
| diamond at the nose | how round the nose is |
| diamond behind the tail | the incidence: the angle to the craft |
| bar at the tail | how thick the trailing edge is |

The button **Round** makes the nose sharp. It then reads **Sharp**, and another click makes the nose round again. **−** and **+** change the incidence by half a degree, with Shift by a tenth. Hold C for round values.

The dashed blue line is the craft's level line. The gray dots are the points the panels will have.

One section covers the wing's whole chord, however many panels deep it is.

## NACA

Point at a section to see its figures. Click it to use it at the picked station. [Wing sections](../physics/sections.md) explains the names.

The top row takes the section away again. At the root it is called "Keep the panels' heights", and the dihedral and the twist go with it. At another station it is called "Blend from the neighbors".

**Clear heights** removes the heights you shaped by hand on this surface. Do that before you lay a section on a wing you [shaped by hand](shaping.md), or the two add up.

## Fins

A fin is designed as a wing lying on its left side. "Upper" is its right side, incidence is **toe**, and dihedral is **lean**. **Root** on the Planform tab says which end stands on the craft.
