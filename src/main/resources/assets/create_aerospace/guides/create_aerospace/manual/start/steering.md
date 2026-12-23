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

It is easiest to do all this while the glider stands on the ground, before it is a craft. If it is one already, put a Physics Assembler on it and pull the lever to take it apart.

## Set the flaps

Open the diagram and go to the **Flaps** tab. This tab works on the wing as it stands, and at once. There is no Apply. The page [Flaps](../parts/flaps.md) explains all of it.

1. **Ailerons.** The diagram still shows the surface you picked last. On the Wing tab click the main wing. If you see the craft from its side, press **Top view** first. Back on the Flaps tab, draw a frame over the outer three panels of the wing's rear row. The other half gets the same flap.
2. **Its angles.** A new flap goes 20 degrees down and 20 up. The button beside **−** and **+** says which of the two they change, at first **Down**. Press **−** five times, until the line below the drawing reads 15 degrees down. Click the button once, so that it says **Up**, and press **−** five times again. The button stays at what you chose last, so look at it before you go on.
3. **Elevators.** On the Wing tab click the tail. Back on the Flaps tab, draw a frame over one half of it. Nothing stands in front of these panels, so the whole tail turns. Set 8 degrees both ways.
4. **Rudder.** On the Wing tab press **Side view** and click the fin. Back on the Flaps tab, draw a frame over the whole fin. Its two angles are called **Left** and **Right**. Set both to 15 degrees.

A dark bar now marks each aileron's hinge. The tail and the fin turn as a whole and have no bar.

## Wire them

1. Put a [wire bearing](../parts/wire_bearing.md) on every flap. One is enough for a flap.
2. Put three [servos](../parts/servo.md) on top of the fuselage, one block each, as in the picture below. Look toward the nose while you place them, so that their arms point ahead. The **red side** is then on the right.
3. Put a plank on each side of the fuselage beside every servo, and a lever on each plank. One lever then stands at the servo's red side and one at its blue side.
4. Put a Create seat on top of the 10th block from the nose. From there you reach all six levers in flight.
5. Join the planks and the seat to the craft with Honey Glue, or they stay behind when you assemble it.
6. Lay the [control wire](../parts/control_wire.md). Click the servo, click a [hook](../parts/wire_hook.md) if you need a corner, click the flap.

| Wire | Lay it | Red lever does |
|---|---|---|
| Roll servo to the right aileron | once: plain | right aileron up |
| Roll servo to the left aileron | twice: crossed | left aileron down: the craft rolls right |
| Pitch servo to one elevator | once: plain | nose up |
| That elevator to the other one | once: plain | both go together |
| Yaw servo to the fin | once: plain | nose left |

![The wiring from above](wiring.png)

*The five wires from above, nose at the top.*

Flaps move only on an assembled craft. Assemble it, pull each lever and watch. If a flap goes the wrong way, lay its wire once more between the same two ends: that crosses it.

## Fly it

The new parts weigh a few kpg, so look at "Hands off" on the diagram once more. Then sit down on the seat and launch the craft as before. It was assembled anew, so its nose may point another way than last time. Look toward the nose, press F3 and change the numbers of the push to match.

Short pulls are enough. Half a second of ailerons banks this glider 12 degrees. One second of elevators lifts the nose by 11 degrees. A second and a half of rudder turns it by 13.

A lever gives full pull at once. An analog lever or a comparator gives any of the 15 steps between.

To turn, bank with the ailerons and hold the turn with a little up elevator. A turning wing carries more than the craft's weight, so it [stalls](../physics/stall.md) at a higher speed than in straight flight.

## Trim it

With every lever off, the glider settles at the one speed its tail is set for. With one more servo you choose that speed in flight, and keep your hands free.

1. Put a fourth servo on the free block between the pitch and the yaw servo, its arm toward the nose like the others.
2. Put a plank on each side beside it, and a **stone button** on each plank. Glue the planks to the craft.
3. Lay a wire from this servo to the elevator that the pitch servo pulls, once: plain. The two pulls add up, so the levers work as before.
4. Click the servo with **both hands empty**. A brass wheel appears under its arm. Now it [holds](../parts/servo.md): the elevators stay where a button leaves them.

The red button is nose up and slower, the blue one is nose down and faster. A press turns the elevators by half a degree:

| Presses | Hands off | Sinks |
|---|---|---|
| 4 red | 11.3 m/s | 1.9 m/s |
| 3 red | 11.8 m/s | 2.0 m/s |
| 2 red | 12.4 m/s | 2.1 m/s |
| 1 red | 13.0 m/s | 2.2 m/s |
| none | 13.8 m/s | 2.4 m/s |
| 1 blue | 14.8 m/s | 2.6 m/s |
| 2 blue | 16.1 m/s | 2.9 m/s |
| 3 blue | 17.8 m/s | 3.4 m/s |

This is the glider with all its servos, levers and planks, near sea level. With them it is a little slower than the bare one, as more of its weight lies behind.

The speed doesn't change at once. The glider swings toward it for a while, as after the launch.

"Hands off" on the diagram counts what the servo holds. Look at it before you launch, or you fly with the trim you left there last time.

These numbers are for elevators that turn 8 degrees. A press moves them by a fixed part of that, so with stops of 20 degrees each press does more than twice as much. If your own craft is too jumpy to trim, lower the stops or use a weaker signal.

Let a button come out before you assemble the craft or take it apart. One that is pressed in that moment stays in for good, and the trim runs to its stop. Break it and put it back.
