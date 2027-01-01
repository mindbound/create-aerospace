---
navigation:
  title: The ACC in the cockpit
  parent: start/index.md
  position: 26
  icon: create_aerospace:cockpit_plate
---

# The ACC in the cockpit

The mod Gadgets & Gizmos has a block that computes, the **Advanced Control Computer**, or ACC. In its editor you join small boxes, called nodes, with wires: one reads the craft, others work something out, the last ones write to a panel or move a servo. It needs no power and weighs next to nothing.

It reads our cockpit plates and moves our servos by itself, without redstone or links between them. This page builds two things with it on [the light plane](light_plane.md): a text on the panel, and a **wing leveler**. That one holds the wings level while you have your hands elsewhere. Both were flown with version 2.2.4 of the mod.

![The computer's text on the panel, in a turn and after the leveler brought the wings back](acc.png)

*Left: a turn. Right: after the leveler brought the wings back.*

## What you need

| Part | On the light plane |
|---|---|
| Advanced Control Computer | on the 7th block, right behind the seat |
| [Servo](../parts/servo.md) | on the 11th block |
| **Board** and **Rocker** | parts of Control Panels, on the front and the left plate |

Together they weigh 0.1 kpg, so the engine and the tail stay as they are.

## Put them in

1. **Take the plane apart.** Land on flat ground. Put a Physics Assembler on the 13th block, pull its lever, and break the assembler. The skin and the Honey Glue stay.
2. **Open the skin.** It hides the row. Stand on the row near the tail, take a [Rigging Tool](../parts/rigging_tool.md) in your **off hand** and keep the other hand empty. Then sneak and click the **top** of the skin ahead of you: it opens from end to end. Put the tool away, and leave the skin open until the graph is done.
3. Put the computer and the servo on the row. Leave the servo centering.
4. Lay a [control wire](../parts/control_wire.md) from the servo to each aileron. Lay the one to the **left** aileron twice, so that it is crossed. Now a pull to the red side leans the plane to the right. The wires from the stick stay as they are: the pulls of both add up.

![The open body with the parts on its row](acc_parts.png)

*The open body, seen from the tail.*

## On the panel

1. Sneak and click the left plate with an empty hand, and put a **Rocker** beside the engine's switch, on the side of the seat. On the other side it hides the airspeed. Type `Leveler` as its **name**. It needs no frequency.
2. Open the front plate the same way. Remove the three lower dials, drag the upper three down by 6 pixels, and put a **Board** above them, one pixel from the left edge. You lose turn and slip, heading and vertical speed.

The computer finds a part by its name. Name it before you go on: a new name later cuts its wires.

## Assemble it

Put the assembler on the 13th block again, assemble the plane and break the assembler. The Honey Glue must reach over the computer and the servo too, or they stay behind.

## The editor

Sneak and click the computer with both hands empty. The first time choose **Blank**.

- **Add a node:** find it in the list on the left and click it. It lands in the middle. Drag it aside before you add the next one.
- **Join two nodes:** drag from a port on the right side of a node to a port on the left side of another. An input holds one wire, a new one takes the place of the old one. If you let go beside the port, a list of nodes opens: Escape closes it.
- **White ports** tell *when* something happens, the colored ones carry *values*.
- **Set a value:** click its row on the node, type, press Enter.
- **Move the view:** drag with the right mouse button. The wheel zooms.
- **Save**, at the top left, before you close the editor. Closed without that, your changes are gone, and nothing warns you.

**Pick a block.** Three of the nodes need one, and picking works only aboard:

1. Click the node's row **Target**. A window opens.
2. Click the small tab with the grass block. It shows your craft, and it is there only while the craft is assembled. Drag to turn it, the wheel zooms.
3. Click the block. The line at the bottom says what you have hit: **Cockpit Plate** or **Wire Fittings**, which is the servo. A wrong one goes away with the red **x** on the right. The plates can be clicked through the glass of the canopy.
4. Click the small tick at the bottom right.
5. On the node, click the line with **>** and the block's name. It opens, and you see the ports, in no order.

## The graph

| Node | Set |
|---|---|
| **Get Data** | Target: the plates |
| **On Interval** | Period 8 |
| **Compare** | nothing: it asks whether A is 0 |
| **PID Controller** | P 0.033 |
| **Clamp** | Min −0.33, Max 0.33 |
| **Set Data** | Target: the servo |
| **Round** | nothing |
| **Join Text** | A: `Roll ` with a space |
| **Set Data**, a second one | Target: the plates |

The leveler:

| From | To |
|---|---|
| Get Data: Flight Roll | PID Controller: Actual |
| Get Data: Console Leveler Left | Compare: A |
| Compare: Value | PID Controller: Reset |
| PID Controller: Value | Clamp: Value |
| Clamp: Value | first Set Data: Command |
| On Interval: white | first Set Data: white |

And the text on the panel:

| From | To |
|---|---|
| Get Data: Flight Roll | Round: Value |
| Round: Value | Join Text: B |
| Join Text: Value | second Set Data: Console Line 1 Front |
| first Set Data: white | second Set Data: white |

So every eight ticks the computer reads the lean and pulls the ailerons against it: two degrees of lean are one step of the servo's 15. Clamp lets it have 5 of them, and you can always overpower it. While the Rocker is off, Compare holds the PID Controller at 0.

**A second line, for the height:** add another Round and another Join Text. **Flight Altitude** of Get Data goes to the Round, the Round to **B** of the Join Text with `Alt ` in its **A**, and its Value to **Console Line 2 Front**. Everything else that the plates tell is listed in [Values for computers](../reference/computers.md).

**Try it on the ground:** type 20 into **Target** of the PID Controller, save, and click the Rocker. Now it wants to lean the plane to the right: the right aileron goes up a little, the left one down. If it is the other way round, the wrong wire is crossed. At the end click the Rocker again, type 0 into Target and save.

## In flight

Close the skin first, with the same click that opened it: open panels cost drag. Then climb to 60 blocks. Lean the plane by 25 degrees, center the stick and switch the leveler on. After three seconds the lean is 4 degrees, after five it is 1, and soon it is 0. The plane sinks by 10 to 15 blocks before it climbs again by itself. Without the leveler it goes on turning.

What it doesn't do:

- **It doesn't bring back your heading.** The plane flies on wherever the nose points once the wings are level.
- **It doesn't hold the height or the nose.** You can always push harder than the leveler: four seconds of full stick lean the plane by 40 degrees. Let go then, and the wings are level again after three seconds, but the nose has dropped to 26 degrees below the horizon by then. With nobody at the stick the plane kept diving, and hit the ground 27 blocks lower. So pull, as told in [Flying by instruments](flying_by_instruments.md).

Switch it off, and the servo lets go at once. If the computer itself is gone, it lets go after two seconds.

The graph has to be made only once. Take the plane apart later and assemble it again, and it goes on working.

## If nothing happens

- **You closed the editor without Save.**
- **No white wire** goes from On Interval to the first Set Data, or none goes on to the second.
- **Clamp stands at 0 and 0**, as every new one does.
- **The Rocker got its name later** than the graph. Look into Get Data: is the wire at *Console Leveler Left* still there?
- **The second line stays empty:** its text goes to *Line 2*, not to *Line 1*.
- **The computer took your keys:** a plain click on it does that. Click it once more.
