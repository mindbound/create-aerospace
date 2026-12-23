---
navigation:
  title: Wing sections
  parent: physics/index.md
  position: 20
---

# Wing sections

Cut a wing along the flight and you see its **section**. Its shape decides how much the wing lifts before it stalls, and how much drag it has.

![The parts of a wing section](section.png)

*NACA 4412, with its parts.*

- The **chord** is the straight line from the leading edge to the trailing edge. All other lengths are given in percent of it.
- The **thickness** is measured square to the chord.
- The **camber line** runs halfway between the upper and the lower surface. Its height over the chord is the **camber**. A section without camber is symmetric.
- The **nose radius** is how round the leading edge is.

## What each one does

**Camber** gives lift at zero angle. Each percent of camber moves the angle of zero lift by about −1 degree. The price is a **moment**, a push that turns the craft instead of moving it. It turns the nose down, and the tail must hold it. A wing usually has 2 to 4 percent. Tails and fins have none, because they must work both ways.

**Thickness** and a **round nose** let the air follow the wing to larger angles. 12 to 15 percent give the most lift. Thinner sections stall early. Thicker ones lose some of the lift again and add drag.

**Blunt edges** cost drag. A plain panel is a slab with two square edges, and on a wing one block deep it has about 15 times the drag of a proper section. This is why laying a section is the first thing to do to any wing.

![Lift curves of four sections](lift_curves.png)

*Lift of a section by its angle of attack: a plain panel, 0012, 2412 and 4412.*

## NACA numbers

The names on the diagram's NACA tab describe the shape. They come from the American research agency that measured these sections in the 1930s.

**Four digits**, such as 2412:

- **2**: the camber is 2 percent of the chord
- **4**: the camber is greatest at 40 percent of the chord
- **12**: the thickness is 12 percent of the chord

**Five digits**, such as 23012:

- **2**: the section is designed for a lift coefficient of 0.3 (the digit times 0.15)
- **30**: the camber is greatest at 15 percent of the chord (half of 30)
- **12**: the thickness is 12 percent

"Reflex 12" isn't a NACA section. Its tail bends up so far that its moment is zero. That suits craft without a tail, but it isn't enough alone. With the weight far enough forward to be stable, such a wing balances only where it lifts nothing, and it dives. Something must also hold the nose up: give the flaps at its rear edge a **neutral** angle of 5 to 10 degrees, with the trailing edge up.

![The library's shapes](library.png)

*Some of the library's shapes.*

## The library

| Section | Zero lift | Greatest cl | Least cd | Stalls at |
|---|---|---|---|---|
| Plain, 1 block deep | 0° | 0.80 | 0.119 | 8° |
| Plain, 2 blocks deep | 0° | 0.80 | 0.059 | 8° |
| 0006 | 0° | 0.91 | 0.0073 | 9.1° |
| 0009 | 0° | 1.39 | 0.0078 | 13.9° |
| 0012 | 0° | 1.66 | 0.0082 | 17.0° |
| 0015 | 0° | 1.66 | 0.0087 | 17.3° |
| 0018 | 0° | 1.53 | 0.0094 | 16.3° |
| 0021 | 0° | 1.48 | 0.0101 | 16.1° |
| 2412 | −2.1° | 1.70 | 0.0082 | 15.3° |
| 2415 | −2.1° | 1.70 | 0.0087 | 15.7° |
| 2418 | −2.1° | 1.57 | 0.0094 | 14.7° |
| 4412 | −4.1° | 1.74 | 0.0082 | 13.7° |
| 4415 | −4.1° | 1.74 | 0.0087 | 14.0° |
| 4418 | −4.1° | 1.61 | 0.0094 | 13.0° |
| 23012 | −1.1° | 1.70 | 0.0082 | 16.3° |
| 23015 | −1.1° | 1.70 | 0.0087 | 16.6° |
| 23018 | −1.1° | 1.57 | 0.0094 | 15.6° |
| Reflex 12 | −0.6° | 1.70 | 0.0082 | 16.8° |

Small letters, cl and cd, stand for a section alone. The figures are for a chord of 2 blocks. A whole wing stalls at a larger angle, as [the next pages](whole_wings.md) show.

**Which one?** 2412 for a wing. 4412 for a slow, heavy craft, with a larger tail. 0012 for tails and fins. Reflex 12 for a craft without a tail, with the flaps at its rear edge set a few degrees up.
