---
navigation:
  title: A light plane
  parent: start/index.md
  position: 22
  icon: create_aerospace:airframe
---

# A light plane

An aircraft with an engine that takes off from flat ground. It has the glider's wing, tail and fin, but its body is a row of [airframes and spacers](../parts/airframe.md) in place of stone, with a skin of canvas round it: it weighs 12.4 kpg, less than a third of the glider.

Build [the glider](first_glider.md) and [steer it](steering.md) first. This page only tells what is different.

![The light plane from above and from the left](light_plane.png)

*The light plane from above and from the left. One square is one block.*

## What you need

| Part | Blocks | Where |
|---|---|---|
| Body | 12 spacers, 4 airframes | one row, one block above the ground |
| Legs | 2 fences | under the 6th and the 14th block |
| Engine | a creative motor, a clutch with a lever, a wooden propeller | at the nose |
| Wing, tail, fin | 32 aero panels | as on the glider |
| Cockpit | a seat, a stick, pedals | on the row, behind the engine |
| Skin | 4 airframe covers | on the airframes |

The numbers count from the nose. The propeller is the first block, and the tail stands beside the 15th and last.

## Build it

1. Put the two fences on the ground, with 7 blocks free between them. They make room for the propeller. Put a spacer on each, and join them with spacers to a row. It has 12 blocks: two go ahead of the front fence, one goes behind the rear one.
2. Put the wing beside the 6th and 7th blocks, the tail beside the last one and the fin on top of that. All three are like the glider's. The ground is a block lower here, so the first panel of each half wants a helper block below its cell.
3. Now the engine. Stand ahead of the nose, look at the row and put the **creative motor** on its front. Its shaft must point to you. Then put the **clutch** on the motor, a **lever** on top of the clutch, and pull it: the clutch lets go of the propeller, and the plane stays where it is. Put the **propeller** on the clutch.
4. Set the motor to 160 rpm, on the lower row of its box, and click the front of the propeller with a wrench. That reverses it: as you placed it, it would push the plane backward.
5. Put a seat on the 5th block and the diagram on the 9th.
6. Click the side of the 4th, 6th, 12th and 15th block with an airframe. Stand beside the row while you do.

## Shape it

As on the glider, but with these angles. They tilt wing and tail against the body, so that the plane lifts off while its body is level:

| | Section | On the Chord tab | On the Span tab |
|---|---|---|---|
| Wing | 2412 | incidence **4** degrees: **+** 8 times | the tip's dihedral 6 degrees |
| Tail | 0012 | incidence **4** degrees: **+** 8 times | |
| Fin | 0012 | | |

The hoops only show how the body looks. Click an airframe with a wrench and pull them as you like. In the picture the top of the second one is 2.5 blocks above the row, so that the body closes over your head when you sit in it. The top of the first one is at 0.75, just over the stick, and its end goes 2 blocks forward, round the engine. The last one is small.

## Steer it

Set the same flaps and lay the same wires as on the page [Steering it](steering.md). Pedals and stick stand on the 4th block, ahead of the seat.

## Make it a craft

Join everything with Honey Glue, from the propeller to the tail and down to the fences. Put the Physics Assembler on the 11th block, assemble the plane and break the assembler.

## Cover it

1. Click the row with the four [covers](../parts/airframe_cover.md) in your hand. The skin closes all round, also over the seat.
2. Take a wrench in your **off hand** and nothing in the other one. Click the upper half of the side between the 4th and the 6th block, on the left and on the right. That is the way in.
3. Put the wrench away and sit down. Take it in your off hand again, look up ahead of you and click the top. Now the cockpit is open, and you see where you fly.
4. Put the wrench away, or your next clicks open and close panels, and don't reach the lever and the stick.

If you would rather have a canopy, click the same panels with glass in your main hand.

Look at the diagram before you fly. It lies on the 9th block, under the skin, but without the wrench your click goes through:

| Figure | About |
|---|---|
| Weight | 12.4 kpg |
| Static margin | +13 % |
| Stall speed | 5.6 m/s |
| Hands off | 7.6 m/s |

If the diagram says that the plane is **too tail-heavy**, something is missing at the nose. A body this light balances only because its engine is ahead. The line also says how much weight at the nose would do.

## Fly it

You need about 50 blocks of flat ground ahead of the nose.

1. Sit down, look at the lever, and pull it. The propeller turns, and the plane begins to slide.
2. Click the stick.
3. After about 30 blocks, at 12 m/s, it lifts off by itself. Then it climbs at 2 to 3 m/s with your hands off the stick.
4. Level the wings again after each turn. Once this plane leans, it goes on leaning a little further every second.

A lever at the clutch is a simple throttle: pull it in flight, and the plane glides.

## With another engine

Any engine will do, at the nose or elsewhere with a pair of [spools](../parts/spool.md). What counts is the speed of the propeller:

- A wooden propeller pushes with as many units as it makes turns a minute, 160 here, while the craft stands still.
- The faster the craft, the less it pushes. At a tenth of its turns, in m/s, it pushes no more: 16 m/s here. So a faster plane needs a faster propeller.
- It takes 4 SU for each turn a minute: 640 SU here.
- Which way it pushes depends on the way it turns. If the plane runs backward, click the front of the propeller with a wrench.

If you put more weight on the plane, it flies faster and needs more turns. Look at **Hands off** on the diagram: the propeller should make at least 20 turns a minute for each m/s of it.
