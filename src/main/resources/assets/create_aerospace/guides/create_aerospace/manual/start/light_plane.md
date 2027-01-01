---
navigation:
  title: A light plane
  parent: start/index.md
  position: 22
  icon: create_aerospace:airframe
---

# A light plane

An aircraft with an engine that takes off from flat ground. It has the glider's wing, tail and fin, but its body is a row of [airframes and spacers](../parts/airframe.md) in place of stone, with a skin of canvas round it: it weighs 12.9 kpg, a third of the glider. The pilot sits under a canopy, behind a panel with six [instruments](../parts/instruments.md).

Build [the glider](first_glider.md) and [steer it](steering.md) first. This page only tells what is different.

![The light plane from above and from the left](light_plane.png)

*The light plane from above and from the left. One square is one block. The plate on the left side of the cockpit is left out, or you wouldn't see the stick.*

## What you need

| Part | Blocks | Where |
|---|---|---|
| Body | 12 spacers, 4 airframes | one row, one block above the ground |
| Legs | 2 fences | under the 6th and the 14th block |
| Engine | a creative motor, a clutch with a Redstone Link, a wooden propeller | at the nose |
| Wing, tail, fin | 32 aero panels | as on the glider |
| Cockpit | 3 [cockpit plates](../parts/cockpit_plate.md), a seat | on the 5th and the 6th block |
| On the plates | the [blueprints](../parts/cockpit_blueprints.md) Stick and Pedals, Six Flight Instruments and Engine Controls | on the floor, ahead, on the left |
| Skin | 4 airframe covers, a block of glass | on the airframes; the glass is for the canopy |
| Tools | a [Rigging Tool](../parts/rigging_tool.md), Create's wrench | the first for hoops and skin, the other one for link and propeller |

The numbers count from the nose. The propeller is the first block, and the tail stands beside the 15th and last.

## Build it

1. Put the two fences on the ground, with 7 blocks free between them. They make room for the propeller. Put a spacer on each, and join them with spacers to a row. It has 12 blocks: two go ahead of the front fence, one goes behind the rear one.
2. Put the wing beside the 6th and 7th blocks, the tail beside the last one and the fin on top of that. All three are like the glider's. The ground is a block lower here, so the first panel of each half wants a helper block below its cell.
3. **The engine.** Stand ahead of the nose, look at the row and put the **creative motor** on its front. Its shaft must point to you. Set it to 160 rpm, on the lower row of its box. Put the **clutch** on the motor and a **Redstone Link** on top of the clutch. Click the link with a wrench, so that it receives.
4. **The cockpit.** Stand on the row, look to the nose and put the plates on the 5th block: on the floor, ahead and on the left. Sneak and click each with its blueprint.
5. Sneak and click the left plate with an empty hand, and give the **switch** a frequency. Give the link on the clutch the same one. The lever beside the switch does nothing here, as a clutch knows only on and off. On the front plate set the airspeed indicator's **full scale** to 20.
6. Now put the **propeller** on the clutch. The switch is down, so it must stand still. If it turns, switch and link have different frequencies. Click its front with a wrench: that reverses it. As you placed it, it would push the plane backward.
7. Put the seat on the 6th block and the diagram on the 9th.
8. Click the side of the 4th, 6th, 12th and 15th block with an airframe. Stand beside the row while you do.

## Shape it

As on the glider, but with these angles. They tilt wing and tail against the body, so that the plane lifts off while its body is level:

| | Section | On the Chord tab | On the Span tab |
|---|---|---|---|
| Wing | 2412 | incidence **4** degrees: **+** 8 times | the tip's dihedral 6 degrees |
| Tail | 0012 | incidence **4** degrees: **+** 8 times | |
| Fin | 0012 | | |

The hoops shape the body, and the body has [drag](../physics/drag.md): the slimmer it is, the better. Click an airframe with the [Rigging Tool](../parts/rigging_tool.md), which pulls points unless you choose something else, and make them as in the picture:

- The top of the second one is 2.5 blocks above the row, so that the body closes over your head. The seat is right under it.
- The top of the first one is at 0.75. The skin rises from there to the second one and clears the front plate. Its end goes 2 blocks forward, round the engine. It starts as large as the hoop: pull it in to a tip one block wide and high.
- The last one is small, and its end goes 1.5 blocks back to a tip half a block wide and high.

## Steer it

Set the same flaps and lay the same wires as on the page [Steering it](steering.md). They begin at the stick and the pedals on the floor plate, which work [like those that stand alone](../parts/console_controls.md).

## Make it a craft

Join everything with Honey Glue, from the propeller to the tail and down to the fences. Put the Physics Assembler on the 11th block, assemble the plane and break the assembler.

## Cover it

1. Click the row with the four [covers](../parts/airframe_cover.md) in your hand. The skin closes all round, also over the seat.
2. Take the Rigging Tool, hold **Tab**, point at **Solid or light** and let go. Click the skin. Now it is [light](../parts/solid_skin.md): a solid one is too heavy for this engine.
3. Move the tool to your **off hand** and take glass in your main hand. Click the upper half of the side between the 4th and the 6th block, on the left and on the right.
4. Put the tool away and sit down. Take it in your off hand again, look up ahead of you and click the top with the glass. Now you sit under a canopy and see where you fly.
5. Put the tool away, or your next clicks change panels, and don't reach the switch and the stick.

Clicked with an empty hand, the same panels would open. But with an open cockpit the body drag is 4.6 m² in place of 2.0. With this engine the plane then runs along the ground at 8 m/s and never gets off it.

Look at the diagram before you fly. It lies on the 9th block, under the skin, but without the tool your click goes through:

| Figure | About |
|---|---|
| Weight | 12.9 kpg |
| Static margin | +18 % |
| Stall speed | 5.7 m/s |
| Body drag | 2.0 m² |
| Hands off | 8.4 m/s |

If the diagram says that the plane is **too tail-heavy**, something is missing at the nose. A body this light balances only because its engine is ahead. The line also says how much weight at the nose would do.

## Fly it

You need about 60 blocks of flat ground ahead of the nose, and nothing high beyond it: the plane climbs slowly at first. 100 blocks from the start it is 3 blocks up, after 200 blocks 18.

1. Sit down and look at the altimeter. This number is the height of your runway: remember it.
2. Click the switch. It goes up, the propeller turns, and the plane begins to slide.
3. Click the stick.
4. After about 45 blocks, at about 11 m/s, it lifts off by itself. Leave the stick alone: the nose rises slowly to about 15 degrees, the speed settles at 8 m/s, and the plane climbs at nearly 2 m/s.
5. Level the wings again after each turn. Once this plane leans, it goes on leaning a little further.

**To come down, lower the nose first.** Push the stick until the nose is on the horizon. Then hold Left Shift and click the switch down. Let go of Left Shift and click the left mouse button: the stick goes to the middle. The plane slows down to 6 m/s first, so don't pull and don't turn. After a quarter of a minute it glides at 8 m/s and sinks a little under 2 m/s.

Switched off with the nose up, it stalls within two seconds and dives: 45 blocks lower it was still going down.

How to hold a height, turn to a heading and land with the help of the dials is told on [Flying by instruments](flying_by_instruments.md). To let go of the stick for longer, build a [wing leveler](acc.md).

## With another engine

Any engine will do, at the nose or elsewhere with a pair of [spools](../parts/spool.md). What counts is the speed of the propeller:

- A wooden propeller pushes with as many units as it makes turns a minute, 160 here, while the craft stands still.
- The faster the craft, the less it pushes. At a tenth of its turns, in m/s, it pushes no more: 16 m/s here. So a faster plane needs a faster propeller.
- It takes 4 SU for each turn a minute: 640 SU here.
- Which way it pushes depends on the way it turns. If the plane runs backward, click the front of the propeller with a wrench.

If you put more weight on the plane, it flies faster and needs more turns. Look at **Hands off** on the diagram: with 30 turns a minute for each m/s of it most planes take off. This one gets by with 19, because it is light and its body slim.
