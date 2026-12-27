---
navigation:
  title: Vertical flight
  parent: start/index.md
  position: 24
  icon: aeronautics:gyroscopic_propeller_bearing
---

# Vertical flight

A craft that hovers needs no wing and no runway: its propellers carry it. This page shows a small lifter that you fly and land by its dials: the [hover indicator, the engine gauge](../parts/instruments.md) and two you know from planes.

![The lifter](lifter.png)

*The lifter, and its console seen from the seat in a hover.*

## What it takes to hover

The propellers must push up with 11 pN for each kpg of the craft. The Contraption Diagram, an item of Create: Simulated, shows what a craft weighs.

| Propeller | Turns a minute it needs to hover, near sea level |
|---|---|
| Wooden propeller | 11 for each kpg. At 256 rpm it carries 23 kpg |
| Gyroscopic Propeller Bearing, 4 sails | 7 for each kpg |
| the same with 5 sails | 5 for each kpg |
| the same with 8 sails | 2.4 for each kpg |

**Each speed has its height.** Higher up the air is thinner and the propeller pushes less, so the craft rises until it is just carried, and stays there. One percent more rpm is about 2.5 blocks more height. So you don't balance the throttle to hold a height: set it once and wait half a minute.

The rotor should sit on a **Gyroscopic Propeller Bearing**. It leans against every tilt and so keeps the craft level. Build the rest so that it balances under the rotor. If the heavy side is a block off, the craft hangs askew and slides that way.

## The lifter

![The lifter from above, floor by floor](lifter_plan.png)

It weighs about 24 kpg. The planks are its deck.

1. Put the seat and the cockpit block on the deck. The block has [plates](../parts/cockpit_plate.md) on the floor, in front and on the right.
2. **The rotor.** A creative motor points up into an Analog Transmission, and that turns a cogwheel beside it. The bearing stands on the cogwheel and carries five sails. Set the motor to 140 rpm.
3. **Two small propellers** push the craft over the ground, one behind and one on the right. Each has its own creative motor at 32 rpm and a Directional Gearshift between the two, with a Redstone Link on each side. Look level when you put the gearshift, not down at it: its two marked sides must face the links.
4. **The console.** Sneak and click each plate with its [blueprint](../parts/cockpit_blueprints.md) from our creative tab: Stick and Pedals on the floor, Hover Instruments in front, Engine Controls at the side.
5. **The links.** Give the stick's four ways a frequency each, as told on [Stick and Pedals on a Console](../parts/console_controls.md), and the switch and the lever one together. Set links 1 to 5 to receive them: forward, back, left, right and the engine.
6. Click the bearing with a [control wire](../parts/control_wire.md), then the engine gauge. In the designer set its red line to 128.
7. Switch and lever are still down, so the rotor stands. Now try each one alone: with only the switch up it must still stand, and with only the lever up, too. If it turns, the one that is down has another frequency than link 5. Put both down again.
8. Join everything with Honey Glue, from the deck to the sails and out to both propellers. Put the Physics Assembler on a free corner of the deck, assemble the craft and break the assembler: it weighs 1 kpg.

If the craft goes the wrong way, click the front half of that propeller with a wrench. If the rotor pushes down, change the direction in the box on the side of its bearing.

**These speeds are for ground near sea level**, at about y 63. For each 2.5 blocks that your ground lies higher, set the rotor's motor 1 percent faster: 162 rpm at y 100. In a superflat world, at y −60, 92 rpm will do. There the air is the same up to y −38, so the lifter finds its height only some 25 blocks up.

## Fly it

1. Sit down, click the switch up, and push the lever all the way up. The craft lifts off and climbs. Click the [stick](../parts/control_stick.md) to take it. From now on hold **Left Shift** to use lever and switch.
2. At 8 blocks pull the lever down by one step, to 123 rpm. The craft goes on a little, sinks back and stays at about 9 blocks by itself. That takes half a minute.
3. Push the stick forward for a moment, then click the **left mouse button**: it goes back to the middle. The dot on the hover indicator has moved up: you drift ahead. Nothing stops you but a little drag.
4. **To stop, push away from the dot**, and center the stick again when the dot is nearly in the middle.
5. To land, stop over the spot first. Then pull the lever down by **one more step**. The craft sinks at two to three blocks a second. With two steps it would come down hard.
6. Once down, click the switch down.

The lifter turns a little to one side when a small propeller pushes past its middle. That does no harm: the dial's up is always ahead of your seat.

In wind it drifts with the air. A light one of 1.5 m/s takes a push now and then. For more, turn the small motors up.

## Engines that tilt

Engines on both sides that point up for a hover and ahead for a cruise sit on two Swivel Bearings.

- **One** line of shafts runs from bearing to bearing, with a cogwheel into the cog of each and one more in its middle. Above it a slow creative motor turns a Directional Gearshift in front of it, and that a cogwheel on the middle one. At 2 rpm an engine turns 12 degrees a second.
- Put a Redstone Link on each side of the gearshift, and two Push Buttons on the console: one for up, one for ahead. When you let go, the engines run on for some 7 degrees and stay there.
- Link a [tilt indicator](../parts/instruments.md) to each bearing. They must read alike.
- Keep every other signal away from the bearings. With redstone beside it, a Swivel Bearing lets go of its engine, and it swings freely.

A craft that changes from the one to the other needs wings that carry it before the engines are all the way ahead: watch the airspeed and its red bar.

## With Create: Flight Control

That mod's **Creative Flight Control Computer** holds a craft where it is, without any propeller, and our console can tell it where to go:

1. Click the computer with an empty hand and set **Master Switch Default** to ON.
2. Link a Flight Control Redstone Proxy to it with the mod's Tool Gun.
3. Click the proxy with an empty hand and give the stick's four frequencies to the four velocities along the ground. Give that of a T-Handle Lever, without Invert, to the velocity upward.
4. Push the lever up to climb. Pull it back, and the craft stays at that height. The stick sets the drift itself: center it, and the craft stops. The hover indicator shows it.

If ahead and back or left and right are mixed up, swap the frequencies: the computer goes by the way the craft was built.
