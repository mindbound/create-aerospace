---
navigation:
  title: The whole wing
  parent: physics/index.md
  position: 50
---

# The whole wing

A section is a slice of a wing that never ends. A real wing has tips, and they change everything a little: it lifts less at each angle, stalls at a larger angle, and pays induced drag.

## Aspect ratio

**A = b² / S**, the span squared over the area. For a straight wing that is its span over its chord. A wing 2 blocks deep and 12 wide has 6.

![Four planforms](planforms.png)

*Four outlines of the same span: straight, tapered to half, swept, and a delta.*

A long, narrow wing lifts more at each angle and has less induced drag. A short, deep one stalls only at a larger angle, but at no lower speed. Wings don't bend or break here, so a long one costs you no strength.

| Aspect ratio | Lift per degree | Stalls at | Glides, wing alone | Glides, here |
|---|---|---|---|---|
| 2 | 0.043 | 31.7° | 14 : 1 | 4.1 : 1 |
| 4 | 0.062 | 21.1° | 20 : 1 | 5.2 : 1 |
| 6 | 0.073 | 18.2° | 24 : 1 | 5.9 : 1 |
| 8 | 0.079 | 16.9° | 27 : 1 | 6.5 : 1 |
| 12 | 0.086 | 15.7° | 32 : 1 | 7.3 : 1 |
| 16 | 0.090 | 15.2° | 36 : 1 | 7.8 : 1 |

*Straight wings of NACA 2412, 2 blocks deep, 1.54 kpg on each square meter, near sea level. "Here" counts Sable's drag, but no fuselage.*

The lift slope of a straight wing can be estimated from the section's own slope a∞, both per radian:

**a = a∞ / ( √(1 + k²) + k ), with k = a∞ / (π A)**

The mod works out every strip of the wing instead and gets 4 to 7 percent less than this estimate, as the table shows.

## Span efficiency

A wing makes its lift for the least drag when the lift fades toward the tips along half an ellipse. The **span efficiency** e says how close it comes: 1 is ideal. Most outlines reach 0.95 or more, so don't chase the last percent.

## Taper

The **taper** is the tip's chord over the root's.

| Taper | Span efficiency | Greatest CL | Stall starts |
|---|---|---|---|
| 1 | 0.98 | 1.47 | at the root |
| 0.75 | 1.00 | 1.55 | at 29 % |
| **0.5** | 1.00 | 1.58 | at 49 % |
| 0.25 | 1.00 | 1.54 | at 71 % |
| 0.1 | 0.96 | 1.38 | at 88 %: the tips |

*Span 16 blocks, area 32 m².*

Half the root's chord at the tip gives almost everything there is to gain. Pointed tips are worse, and they drop a wing in a stall.

## Twist

A wing whose tips are turned nose down has **washout**. The tips then work less hard, and the stall starts further in. With a taper of 0.5, 4 degrees of washout move the start of the stall from 49 to 35 percent of the half span. The glide stays the same.

## Sweep

A swept wing lifts a little less at each angle, and its stall moves toward the tips. On Earth sweep is for speeds near that of sound. There is no sound barrier here, so sweep a wing for its looks, or for a craft without a tail. Such a craft needs washout together with the sweep: the tips then lie behind the weight and lift less than the middle, and that holds the nose up as a tail would. With sweep alone it dives.

| Sweep | Lift per degree | Span efficiency | Stall starts |
|---|---|---|---|
| 0° | 0.073 | 1.00 | at the root |
| 20° | 0.070 | 0.97 | at 30 % |
| 35° | 0.064 | 0.94 | at 43 % |
| 45° | 0.057 | 0.91 | at 51 % |

*Aspect ratio 6, no taper.*

## The fuselage gap

Two wing halves with a fuselage between them count as one wing if the gap is 3 blocks or less. The diagram draws the bridge as pale strips. A wider gap makes two short wings, with two more tips to pay for.
