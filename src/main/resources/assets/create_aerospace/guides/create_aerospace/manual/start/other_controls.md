---
navigation:
  title: Controls from other mods
  parent: start/index.md
  position: 25
  icon: create_aerospace:servo
---

# Controls from other mods

The [control stick and the rudder pedals](../parts/control_stick.md) are all you need. But anything that gives redstone can steer through [servos](../parts/servo.md) too. Two controls of other mods were tried with the glider from these pages, and both fly it well.

They have 15 steps each way, which is one degree a step for a flap that turns 15 degrees. A flap can hang on a servo and on the stick at the same time.

A computer can pull the servos too: [The ACC in the cockpit](acc.md).

## The servos

You need one servo for each axis. Put them on the fuselage with their arms toward the nose. Red is then on the right.

| Servo | Its wires | Into the red side | Into the blue side |
|---|---|---|---|
| Roll | right aileron plain, left aileron crossed | right | left |
| Pitch | elevators plain | back | forward |
| Yaw | fin plain | left pedal | right pedal |

## Aeroworks: a desk with a yoke and pedals

1. Put a **Control Desk** in front of the seat.
2. Click its sockets with two **Pedal Modules**, then with a **Yoke Module**.
3. Sneak and click the desk **with both hands empty** to set it up. Give the left pedal the key A for **Press** and the right one the key D. Turn **Latch** off for the yoke's pitch, or it keeps its place when you leave the desk.
4. Bring the signals to the servos, in one of the two ways below.
5. Sit down and click the desk with an empty hand. The mouse moves the yoke, your two keys push the pedals. Hold Left Shift to look around. Escape leaves the desk.

The yoke doesn't find its middle by itself while you fly.

**With cables.** The mod Drive-By-Sable has a **Cable** for this:

1. With the cable in your hand, point at the yoke or a pedal on the desk and click.
2. Turn the mouse wheel until the message names the direction you want.
3. Click the **red or the blue side** of the servo. On its top a cable does nothing.
4. Click the yoke or the pedal again to let go of it.

| Cable from | To |
|---|---|
| Yoke Module: Turn Right | the roll servo's red side |
| Yoke Module: Turn Left | the roll servo's blue side |
| Yoke Module: Pitch Back | the pitch servo's red side |
| Yoke Module: Pitch Forward | the pitch servo's blue side |
| left Pedal Module: Pedal Press | the yaw servo's red side |
| right Pedal Module: Pedal Press | the yaw servo's blue side |

Lay the cables before you assemble the craft. They come along.

**With Redstone Links.** Give each of these six directions a frequency of its own in the desk's settings. Put a plank on each side of the servo and a Redstone Link on it that receives this frequency. Put the three servos one right behind the other, so that their planks stand in line: apart, each pair costs glide by its [drag](../physics/drag.md).

## Gadgets & Gizmos: a joystick

The **Analogue Joystick** is a good stick for roll and pitch. It has no yaw, so it needs pedals beside it. It was flown with those of Aeroworks.

1. Put it in front of the seat. Sneak and click it **with both hands empty** to set it up.
2. Set **Joystick Mode** to **Momentary**, or it stays where you leave it.
3. Give each direction a frequency, and put a Redstone Link that receives it beside the servo. The two slots at the top are for forward, the two at the bottom for back.
4. In flight hold the right mouse button on it and move the mouse. You can't look around meanwhile.

## Two sticks

Only one stick can have the mouse. Let go of ours before you take a yoke or a joystick of another mod, and the other way round.
