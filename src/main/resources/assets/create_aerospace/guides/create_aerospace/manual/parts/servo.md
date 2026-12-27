---
navigation:
  title: Servo
  parent: parts/index.md
  position: 60
  icon: create_aerospace:servo
item_ids:
  - create_aerospace:servo
---

# Servo

Turns redstone into a pull on the [control wires](control_wire.md) that run to it. It needs no rotation and no power.

## Placing

It goes on any solid face: floor, wall or ceiling. One servo fits on a face, beside [hooks](wire_hook.md). To steer by hand you don't need one: take the [control stick](control_stick.md). On a floor its arm points the way you look. On a wall it points up. A click with a wrench turns it by 90 degrees.

![The servo from above](servo.png)

*The servo from above. With its arm pointing away from you, red is on the right and blue on the left.*

## Red and blue

**Pull = redstone into the red side − redstone into the blue side**

| Red | Blue | Pull |
|---|---|---|
| 15 | 0 | 15 |
| 0 | 15 | −15 |
| 9 | 3 | 6 |
| 15 | 15 | 0 |

A computer can add a pull of its own to that: [Values for computers](../reference/computers.md).

The pull goes from −15 to 15, and each step turns the flap by a fifteenth of the way to its stop. A lever gives the full pull. An analog lever or a comparator gives the steps between.

**Only these two sides count.** Redstone from above, from below, from the front, from behind or through the block it stands on does nothing. This lets you put servos close together.

Look at it with goggles to see both signals and the pull. They also tell you if a signal comes in at a side that isn't read.

## Centering and holding

A servo works in one of two ways. **Click it with both hands empty** to change it. A brass wheel under its arm shows that it holds.

![A servo that centers and one that holds](servo_modes.png)

*Centering on the left, holding on the right.*

| | Centering | Holding |
|---|---|---|
| A signal | pulls at once, as hard as it is strong | moves the pull slowly, for as long as it lasts |
| Without one | the pull goes back to 0 | the pull stays where it is |
| Good for | levers and other controls you steer with | trim, landing flaps |

A new servo centers.

At a full signal a holding servo moves by one step of the 15 a second, so it takes 15 seconds from the middle to the stop. A weaker signal moves it more slowly: 5 of 15 takes three times as long.

A press of a stone button is about one step, and a press of a wooden one is a step and a half. Keep the use key down on the button and it goes on, about 20 seconds from the middle to the stop.

It keeps its place when you assemble the craft, take it apart, print it from a schematic or leave the world. Goggles show it to a tenth of a step. To put it back in the middle, click the servo twice.

How to trim a craft with one is in [Steering it](../start/steering.md).

## On the ground

The arm swings on the ground too, so you can test the redstone before you assemble the craft. The flaps follow once it is a craft.

Any number of wires can run to one servo, and it never gets too weak for the air.
