---
navigation:
  title: Steering it
  parent: start/index.md
  position: 20
  icon: create_aerospace:servo
---

# Steering it

Three kinds of flaps steer an aircraft, each about one axis.

| Flap | Where | It makes the craft |
|---|---|---|
| Ailerons | outer rear edge of the wing | roll: one goes up, the other down |
| Elevators | the tail | pitch: nose up or down |
| Rudder | the fin | yaw: nose left or right |

![Which way the flaps go](controls.png)

*Which way the craft goes when a flap moves.*

It is easiest to do all this while the glider stands on the ground, before it is a craft. If it is one already, put a Physics Assembler on it and pull the lever to take it apart. Then break the assembler.

## Set the flaps

Open the diagram and go to the **Flaps** tab. This tab works on the wing as it stands, and at once. There is no Apply. The page [Flaps](../parts/flaps.md) explains all of it.

1. **Ailerons.** The diagram still shows the surface you picked last. On the Wing tab click the main wing. If you see the craft from its side, press **Top view** first. Back on the Flaps tab, draw a frame over the outer three panels of the wing's rear row. The other half gets the same flap.
2. **Its angles.** A new flap goes 20 degrees down and 20 up. The button beside **−** and **+** says which of the two they change, at first **Down**. Press **−** five times, until the line below the drawing reads 15 degrees down. Click the button once, so that it says **Up**, and press **−** five times again. The button stays at what you chose last, so look at it before you go on.
3. **Elevators.** On the Wing tab click the tail. Back on the Flaps tab, draw a frame over one half of it. Nothing stands in front of these panels, so the whole tail turns. Set 8 degrees both ways.
4. **Rudder.** On the Wing tab press **Side view** and click the fin. Back on the Flaps tab, draw a frame over the whole fin. Its two angles are called **Left** and **Right**. Set both to 15 degrees.

A dark bar now marks each aileron's hinge. The tail and the fin turn as a whole and have no bar.

## Wire them

1. Put a [wire bearing](../parts/wire_bearing.md) on every flap. One is enough for a flap.
2. Put a Create seat on top of the 10th block from the nose, and join it to the craft with Honey Glue, or it stays behind when you assemble the craft.
3. Stand behind the seat and look toward the nose. Put the [rudder pedals](../parts/control_stick.md) on top of the 9th block, at its far edge. Then put the control stick on the same block, behind the pedals.
4. Lay the [control wires](../parts/control_wire.md), each of them once. Click the stick or the pedals, click a [hook](../parts/wire_hook.md) if you need a corner, click the flap.

| From | To |
|---|---|
| the rear half of the stick's foot: roll | the right aileron |
| the rear half of the stick's foot: roll | the left aileron |
| the front half of the stick's foot: pitch | one elevator |
| that elevator | the other one, so that both go together |
| the pedals: yaw | the fin |

![The wiring from above](wiring.png)

*The wires from above, nose at the top. The one for trim comes later.*

A message says whether you have clicked roll, pitch or yaw. Each wire finds out by itself which way its flap must go.

Flaps move only on an assembled craft. Put the Physics Assembler on the 7th block this time, as the 9th is taken. Assemble the glider, sit down, click the stick and move the mouse. Look back over your shoulder with Left Shift held: with the stick to the right the right aileron is up, with the stick back the elevators are up. If a flap goes the wrong way, lay its wire once more between the same two ends: that crosses it.

## Fly it

The new parts weigh a few kpg, so look at "Hands off" on the diagram once more. Then sit down on the seat and launch the craft as before. It was assembled anew, so its nose may point another way than last time. Look toward the nose, press F3 and change the numbers of the push to match. Then click the stick.

| Do this | And |
|---|---|
| move the mouse to a side | roll |
| pull the mouse toward you, or push it away | nose up, or down |
| A and D | left and right pedal |
| click the left mouse button | the stick goes to the middle |
| hold Left Shift | look around |
| click the right mouse button | let go |

The stick stays where the mouse leaves it, so bring it back to the middle when the craft is where you want it. The left mouse button does that at once.

Small movements are enough. The stick half to the right for half a second banks this glider by about 6 degrees. Half back for a second lifts the nose by about 6. The right pedal for a second and a half turns the nose to the right by about 8.

To turn, bank with the ailerons and hold the turn with a little up elevator. A turning wing carries more than the craft's weight, so it [stalls](../physics/stall.md) at a higher speed than in straight flight. A [lift gauge](../parts/instruments.md) shows how much of its lift it is using. How to turn to a heading without losing height is told on [Flying by instruments](flying_by_instruments.md).

You can also steer with levers and [servos](../parts/servo.md), or with [controls from other mods](other_controls.md).

## Trim it

With the stick in the middle, the glider settles at the one speed its tail is set for. With a [servo](../parts/servo.md) you choose that speed in flight, and keep your hands free.

1. Put a servo on top of the 8th block, in front of the pedals. Look toward the nose while you do, so that its arm points ahead. Its **red side** is then on the right.
2. Put a plank on each side beside it, and a **stone button** on each plank. Glue the planks to the craft.
3. Lay a wire from this servo to one of the elevators, once: plain. The pulls of servo and stick add up, so the stick works as before.
4. Click the servo with **both hands empty**. A brass wheel appears under its arm. Now it [holds](../parts/servo.md): the elevators stay where a button leaves them.

The red button is nose up and slower, the blue one is nose down and faster. In flight hold Left Shift, look at the button and click it. A press turns the elevators by half a degree:

| Presses | Hands off | Sinks |
|---|---|---|
| 6 red | 11.7 m/s | 3.1 m/s |
| 5 red | 12.2 m/s | 3.3 m/s |
| 4 red | 12.6 m/s | 3.5 m/s |
| 3 red | 13.2 m/s | 3.8 m/s |
| 2 red | 13.8 m/s | 4.2 m/s |
| 1 red | 14.5 m/s | 4.7 m/s |
| none | 15.4 m/s | 5.3 m/s |
| 1 blue | 16.4 m/s | 6.1 m/s |
| 2 blue | 17.6 m/s | 7.3 m/s |
| 3 blue | 19.2 m/s | 9.0 m/s |

This is the glider with all these parts on it, near sea level. It sinks faster than the bare one at the same speed, because the seat and above all the two planks stand in the wind: its [body drag](../physics/drag.md) is 3.4 m² in place of 1.2.

The speed doesn't change at once. The glider swings toward it for a while, as after the launch.

"Hands off" on the diagram counts what the servo holds. Look at it before you launch, or you fly with the trim you left there last time.

These numbers are for elevators that turn 8 degrees. A press moves them by a fixed part of that, so with stops of 20 degrees each press does more than twice as much. If your own craft is too jumpy to trim, lower the stops or use a weaker signal.

Let a button come out before you assemble the craft or take it apart. One that is pressed in that moment stays in for good, and the trim runs to its stop. Break it and put it back.
