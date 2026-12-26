---
navigation:
  title: Balance
  parent: physics/index.md
  position: 70
---

# Balance

Lift must not only be large enough. It must also act in the right place, or the craft tumbles. Two points along the fuselage decide this.

- The **center of mass** is where the weight acts. The diagram marks it with a red cross once the craft is assembled.
- The **neutral point** is where *extra* lift acts when the angle of attack grows a little, for the wing, the tail and everything else together. The diagram marks it with a green dashed line.

![Center of mass and neutral point](balance.png)

*A gust lifts the nose. The extra lift acts behind the center of mass and pushes the nose back down.*

If the neutral point lies **behind** the center of mass, the craft is stable: raise its nose, and the extra lift behind the weight turns it down again. If it lies ahead, the same push throws the nose up further.

## Static margin

The distance between the two, in percent of the wing's mean chord, is the **static margin**.

| Margin | The craft |
|---|---|
| below 0 (red) | is unstable: nobody can fly it by hand for long |
| 0 to 5 % | is lively and wants constant attention |
| 5 to 15 % | is what most aircraft have |
| more | is steady but needs more elevator |

The first glider has 32 percent and flies itself.

For a wing alone the neutral point lies at a quarter of its chord, so a wing without a tail needs its weight ahead of that. A tail moves the neutral point back. The larger it is and the further behind, the more it does:

**tail volume = (tail area × distance to the wing) / (wing area × wing chord)**

Values from 0.5 to 1 are usual. The first glider has about 1.2, because its stone tail end is heavy and needs it.

The drag of a body changes this too, a little: see [Body drag](drag.md).

To raise the margin, move weight forward, make the tail larger, or put it further back.

A craft with a light body often has too little weight ahead of the wing. If it has no steady glide for that reason, the diagram says about how much weight at the nose would give it one. Put the engine there.

## Trim: which angle it settles at

A stable craft turns until its moment is zero. At what angle that happens, and so at what speed, is a second question. It is the one beginners miss.

A level plain wing with a level plain tail balances where both lift nothing. Such a craft is perfectly stable, and it dives straight down. To make it balance where the wing carries the weight, something must hold the nose up. That is the tail's job. **Set the tail 1 to 3 degrees nose down.** At the same angle of the craft it then lifts less than a level tail, or even pushes down, so the nose settles higher.

![Moment by angle of attack](moment.png)

*The first glider's moment about its center of mass, for three tail angles. Each one settles where its line crosses zero.*

The tail's angle is the glider's speed control:

| Tail | Hands-off speed | Sinks |
|---|---|---|
| 0° | 20.6 m/s | 6.7 m/s |
| −1° | 16.3 m/s | 4.1 m/s |
| **−1.5°** | 15.0 m/s | 3.5 m/s |
| −2° | 14.0 m/s | 3.1 m/s |
| −3° | 12.5 m/s | 2.6 m/s |
| −4° | 11.4 m/s | 2.3 m/s |
| −6° | none: it stalls | |

You can set this angle in the design, as incidence on the Chord tab. Or give the elevators a **neutral** angle on the Flaps tab, with the trailing edge up. That works without a new design.

To change it in flight, let a servo that [holds](../parts/servo.md) pull the elevators as well. That is what pilots call trimming, and [Steering it](../start/steering.md) shows how.

## The slow swing

A craft that isn't at its hands-off speed swings around it. It dives, gains speed, climbs, loses speed, and dives again, each time a little less. This is the **phugoid**. It is slow and harmless. The first glider needs about 25 seconds to calm down.
