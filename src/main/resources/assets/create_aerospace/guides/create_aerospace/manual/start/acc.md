---
navigation:
  title: The ACC in the cockpit
  parent: start/index.md
  position: 26
  icon: create_aerospace:cockpit_plate
---

# The ACC in the cockpit

The mod Gadgets & Gizmos has a block that computes, the **Advanced Control Computer**, or ACC. In its editor you join small boxes, called nodes, with wires: one reads the craft, others work something out, the last ones write to a panel or send redstone. It needs no power and weighs next to nothing.

This page builds two things with it on [the light plane](light_plane.md): a text on the panel, and a **wing leveler**. That one holds the wings level while you have your hands elsewhere. Both were flown with version 2.2.4 of the mod.

![The computer's text on the panel, in a turn and after the leveler brought the wings back](acc.png)

*Left: a turn. Right: after the leveler brought the wings back.*

## What you need

| Part | On the light plane |
|---|---|
| Advanced Control Computer | on the 7th block, right behind the seat |
| Gimbal Sensor | on the 8th block. It feels how far the craft leans |
| [Servo](../parts/servo.md) | on the 11th block |
| 2 Redstone Links | on the 10th and the 12th block, before and behind the servo |
| Display Link | on top of the computer, but only once the plane is assembled |
| **Board** and **Rocker** | parts of Control Panels, on the front and the left plate |

Together they weigh 2 kpg, most of it behind the wing. That's why the plane gets a stronger engine and another angle of the tail with them.

## Put them in

1. **Take the plane apart.** Land on flat ground. Put a Physics Assembler on the 13th block, pull its lever, and break the assembler. The skin and the Honey Glue stay.
2. **Open the skin.** It hides the row. Stand on the row near the tail, take a wrench in your **off hand** and keep the other hand empty. Then sneak and click the **top** of the skin ahead of you: it opens from end to end. Put the wrench away.
3. Set the motor to **200** rpm. On the diagram click the tail, go to the Chord tab, click **+** twice for an incidence of **5** degrees, and click **Apply**.
4. Put the computer and the sensor on the row.
5. Put the **servo** on. Click it with a wrench until its red side is toward the nose. Leave it centering.
6. Put the two **links** before and behind it. Click each with a wrench, so that it receives.
7. Lay a [control wire](../parts/control_wire.md) from the servo to each aileron. Lay the one to the left aileron twice, so that it is crossed. The wires from the stick stay as they are: the pulls of both add up.

![The open body with the parts on its row](acc_parts.png)

*The open body, seen from the tail.*

## On the panel

1. Sneak and click the left plate with an empty hand, and put a **Rocker** beside the engine's switch, on the side of the seat. On the other side it hides the airspeed. Turn **Invert** on for it: now it sends while it is off.
2. Open the front plate the same way. Remove the three lower dials, drag the upper three down by 6 pixels, and put a **Board** above them, one pixel from the left edge. You lose turn and slip, heading and vertical speed.
3. Give the Rocker and the two links a frequency each, three different ones, and none of them the one of the engine. For the Rocker click one of its two squares and **drag** the items from your inventory onto them.

**Choose frequencies that no other craft has.** The computer's links reach any distance, so a copy of your plane obeys them too.

## Assemble it

1. Put the assembler on the 13th block again, assemble the plane and break the assembler. The Honey Glue must reach over the computer and the sensor too, or they stay behind. The diagram now says about 14.5 kpg, a static margin of +7 % and 8.7 m/s hands off.
2. Only now take a **Display Link**, click the front plate with it, and then the top of the computer.

**After each later assembly** break the Display Link and put it on again, as it has lost its panel. And if the nose points another way than the last time, go through both tables of directions on this page again. With the old settings the leveler can lean the plane over instead of leveling it.

## The editor

Sneak and click the computer with both hands empty. The first time choose **Blank**.

- **Add a node:** find it in the list on the left and click it. It lands in the middle. Drag it aside before you add the next one.
- **Join two nodes:** drag from a port on the right side of a node to a port on the left side of another. An input holds one wire, a new one takes the place of the old one. If you let go beside the port, a list of nodes opens: Escape closes it.
- **White ports** tell *when* something happens, the colored ones carry *values*.
- **Set a value:** click its row on the node, type, press Enter.
- **Set a frequency:** have the two items in your inventory. Click one of the two squares on the node. A box opens: click an item, then **A** or **B**. You keep the item. The order counts: **A** is the square that a link calls Frequency #1, **B** is #2.
- **Save**, at the top left, before you close the editor. Closed without that, your changes are gone, and nothing warns you.

**Read the sensor.** Both graphs begin with this:

1. Add **Get Data** and click its row **Target**. A window opens.
2. Click the small tab with the grass block. It shows your craft, and it is there only while the craft is assembled.
3. The skin of the plane hides the sensor. Click **Filters** and turn on **Sensors**: now only the Gimbal Sensor is left. Click **Filters** again to close the list.
4. Click any side of the sensor, then the small tick at the bottom right.
5. On the node, click the line **> Gimbal Sensor**. It opens, and you see the ports.

Which port is the lean depends on the way the nose pointed when you **assembled** the craft:

| Nose to the | Lean | A positive number means |
|---|---|---|
| north | Angle Z | the right wing is low |
| east | Angle X | the right wing is low |
| south | Angle Z | the left wing is low |
| west | Angle X | the left wing is low |

## A text on the panel

| From | To |
|---|---|
| Get Data: the lean | Convert Angle: Angle |
| Convert Angle: Angle | Round: Value |
| Round: Value | Join Text: B |
| Join Text: Value | Make List: Value 1 |
| Make List: List | Display Link Output: Lines |
| On Interval: white | Display Link Output: white |

Type `Roll ` with a space into **A** of Join Text. The text is drawn anew once a second.

**A second line, for the height:** add another Round and another Join Text. **Y** of Get Data goes to the Round, the Round to **B** of the Join Text, and `Alt ` into its **A**. Then click **Add Input** on Make List and join the text to the new input.

Any number that the computer knows can go there, such as the fuel in a tank: add another Get Data and pick that block.

## The wing leveler

| From | To |
|---|---|
| Get Data: the lean | Convert Angle: Angle |
| Convert Angle: Angle | PID Controller: Actual |
| Redstone Link Input: Active | PID Controller: Reset |
| PID Controller: Value | Clamp: Value |
| Clamp: Value | On Value Change: Value |
| Clamp: Value | first Redstone Link Output: Value |
| Clamp: Value | -x: Value |
| -x: Value | second Redstone Link Output: Value |
| On Value Change: white | first Redstone Link Output: white |
| first Redstone Link Output: white | second Redstone Link Output: white |

1. PID Controller: **P** 0.5, the other numbers stay 0. So each two degrees of lean give one step of the servo.
2. Clamp: **Min** −5, **Max** 5. The leveler uses only 5 of the servo's 15 steps, and you can always overpower it.
3. Give the Redstone Link Input the frequency of the Rocker, and the two outputs those of the links beside the servo:

| Nose at assembly | The first output goes to | The second to |
|---|---|---|
| north or east | the servo's red side | the blue side |
| south or west | the servo's blue side | the red side |

**Try it on the ground:** type 20 into **Target** of the PID Controller, save, and switch the leveler on. Now it wants to lean the plane to the side that is low in the first table. The aileron on that side goes up a little, the other one down. If it is the other way round, switch the leveler off, exchange the two frequencies, save, and switch it on again. At the end switch it off, type 0 into Target and save.

**Save only while the leveler is off.** A Save puts both outputs back to 0, and they send again only when the number changes.

## In flight

Close the skin first, with the same click that opened it: open panels cost drag. Then climb to 60 blocks. Lean the plane by 25 degrees, center the stick and switch the leveler on. After two and a half seconds the lean is 7 degrees, after six seconds it is 1, and there it stays. The plane sinks by 6 blocks meanwhile, then it climbs again by itself. Without the leveler it goes on turning.

What it doesn't do:

- **It doesn't bring back your heading.** With the last degree of lean the nose even wanders on, by some 40 degrees a minute.
- **It doesn't hold the height or the nose.** You can always push harder than the leveler: four seconds of full stick lean the plane by 48 degrees. Let go then, and the wings are level again after three seconds, but the nose has dropped to 34 degrees below the horizon by then. With nobody at the stick the plane hit the ground 38 blocks lower. So pull, as told in [Flying by instruments](flying_by_instruments.md).

## If nothing happens

- **You closed the editor without Save.**
- **No white wire** goes into the output, or none goes on from the first output to the second.
- **Clamp stands at 0 and 0**, as every new one does.
- **The two items of a frequency are the other way round.**
- **X** or **Z** is wired in place of **Angle X** or **Angle Z**. Those are the block's place in the world.
- **The text doesn't come:** a text alone doesn't fit into **Lines**, it needs Make List. Or the Display Link was put on before the craft was assembled.
- **The computer took your keys:** a plain click on it does that. Click it once more.
