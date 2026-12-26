---
navigation:
  title: Gliding
  parent: physics/index.md
  position: 60
---

# Gliding

A glider has no thrust. It flies slightly downhill, and its weight pulls it along. In a steady glide at the angle γ (gamma) below level:

**L = W cos γ**

**D = W sin γ**

Here D is all the drag, with that of the [body](drag.md) and Sable's. Dividing the two gives the **glide ratio**, how far the craft goes for each block of height it loses:

**L/D = 1 / tan γ**

A ratio of 5 : 1 from 100 blocks up takes you 500 blocks.

## The speed polar

Every speed has its own rate of sinking. Drawn as a curve, it is the most useful picture a glider pilot has.

![The first glider's speed polar](polar.png)

*Sinking by airspeed for the first glider near sea level, and for its wings alone, without the drag of its fuselage and Sable's.*

- On the left the curve ends at the **stall speed**.
- The highest point is the **minimum sink**. Fly at this speed to stay up longest.
- A line from the corner that just touches the curve meets it at the **best glide**. Fly at this speed to get furthest.
- This glider has both almost at the stall, so keep a little above it.

A star beside "Best glide" on the diagram means that it lies right at the stall. A lighter or larger wing glides flatter then.

## Wing loading

The weight carried by each square meter is the **wing loading**. It moves the whole curve. A wing of 13 × 2 blocks with NACA 2412, without a fuselage:

| kpg/m² | Stalls at | Best glide | At | Least sink |
|---|---|---|---|---|
| 0.5 | 6.1 m/s | 8.4 : 1 | 8.0 m/s | 0.8 m/s |
| 1.0 | 8.7 m/s | 6.9 : 1 | 10.3 m/s | 1.3 m/s |
| 1.5 | 10.6 m/s | 6.1 : 1 | 11.8 m/s | 1.7 m/s |
| 3.0 | 15.0 m/s | 4.9 : 1 | 15.3 m/s | 3.0 m/s |
| 5.0 | 19.4 m/s | 4.2 : 1 | 19.1 m/s | 4.5 m/s |
| 10 | 27.4 m/s | 3.2 : 1 | 26.8 m/s | 7.9 m/s |

In the last two rows the best glide lies right at the stall, and its speed is even a little below the stall speed. That is no mistake. The stall speed is the one for level flight. In a steep glide the wing carries less than the whole weight, so it stalls a little slower. Fly such a craft a little faster than its best glide.

On Earth a heavier glider flies faster at the same ratio. Here it glides worse too, because [Sable's drag](drag.md) grows with speed. Without that drag, each of these would glide 24.5 : 1.

A fuselage takes its share too, and most of it from a light craft. With the first glider's, 1.2 m² of body drag, the first of these wings glides 6.2 : 1 and the last one 2.9 : 1.

So build light. Stone weighs 2 kpg a block, planks 0.5 and wool 0.25. An aero panel weighs 0.125 whatever you cover it with.

## Hands off

A craft that is balanced finds one speed by itself and stays there. The diagram shows it under the drawing on the Wing tab: "Hands off: 15.0 m/s, sinks 3.5 m/s". Beside it, "Now" shows how the craft flies at this moment, with the wind taken out. After a minute of straight flight the two should agree within a few percent.

What sets that speed is the subject of [Balance](balance.md).

## With an engine

In level flight the thrust must equal the drag. The glide tells you how much that is:

**thrust = weight × sinking / speed**

The first glider weighs 440 pN and sinks 3.5 m/s at 15 m/s, so it needs 440 × 3.5 / 15 = 103 pN. With more thrust it climbs, by (thrust − 103) × speed / weight: 150 pN give 1.6 m/s. The speed stays nearly the same, because the tail sets it. To fly faster, set the tail less nose down, or give the elevators a little down.

Create Aeronautics' propellers give the thrust. Let it pull in line with the center of mass. Above it, it turns the nose down, and below it, up. The diagram counts the engine's weight, but not its thrust.
