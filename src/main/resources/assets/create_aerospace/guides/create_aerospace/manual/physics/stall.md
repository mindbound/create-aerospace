---
navigation:
  title: Stall
  parent: physics/index.md
  position: 30
---

# Stall

Past a certain angle of attack the air no longer follows the upper surface. It breaks away, the lift falls and the drag shoots up. The wing has **stalled**.

![Lift and drag up to 90 degrees](stall.png)

*Lift and drag of NACA 0012 far past the stall.*

With this section the lift falls by two thirds between 18 and 25 degrees, while the drag grows about ten times. At 45 degrees the wing is just a plate held into the wind.

A stall depends on the angle, not on the speed. But slow flight needs a large angle, so for each craft there is a slowest speed it can fly at, the **stall speed**:

**Vs = √( 2 W / (ρ S CLmax) )**

CLmax is the row "Max lift (CL)" on the diagram.

*Example: the first glider weighs 40 kpg, so W = 40 × 11 = 440 pN. With 26 m² of wing and a CLmax of about 1.66, near sea level Vs = √( 880 / (0.2 × 26 × 1.66) ) = 10.1 m/s.*

In a turn the wing must carry more than the weight. Banked 45 degrees it carries 1.4 times as much, and the stall speed rises by a fifth. Banked 60 degrees it carries twice the weight, and the stall speed rises by 41 percent. So fly at 1.3 to 1.5 times the stall speed. Then a turn or a gust doesn't stall the wing at once.

## Where it starts

A wing seldom stalls everywhere at once. Stalled near the fuselage first, it sinks gently and the ailerons still work. Stalled at one tip first, it drops that wing. An elliptic wing without twist works about equally hard along its whole span, so it gives little warning, and its tips go first.

![Lift along the span at the stall](stall_span.png)

*How hard each part of the wing works when the first part stalls, for three wings of the same area. The top line is what the section can give.*

The mod cuts every wing into **strips**, 8 for each block of span, and works out the air on each one. It counts the wing as stalled when the first strip reaches the most its section can give. The diagram shows that place as a red strip, and as "Stall starts" in percent from the root. Keep it away from the tips:

- Taper less. Half the root's chord at the tip is about right.
- Turn the tips 2 to 4 degrees nose down. This is called **washout**, and it costs almost nothing.

## Seeing it come

Two [instruments](../parts/instruments.md) help. The airspeed indicator has a red bar at the stall speed of your craft. The lift gauge shows how much of its lift the wing is using, in turns too, and it can ring a bell. Without them, watch for these signs: the nose is high, the speed falls, and the craft sinks although you pull.

## Getting out of it

Let the nose drop. The angle of attack falls, the speed grows and the wing lifts again. Pulling up holds it in the stall. How that goes in flight, by the dials: [Flying by instruments](../start/flying_by_instruments.md).
