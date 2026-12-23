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

It goes on any solid face: floor, wall or ceiling. One servo fits on a face, beside [hooks](wire_hook.md). On a floor its arm points the way you look. On a wall it points up. A click with a wrench turns it by a quarter.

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

The pull goes from −15 to 15, and each step turns the flap by a fifteenth of the way to its stop. A lever gives the full pull. An analog lever or a comparator gives the steps between.

**Only these two sides count.** Redstone from above, from below, from the front, from behind or through the block it stands on does nothing. This lets you put servos close together.

Look at it with goggles to see both signals and the pull. They also tell you if a signal comes in at a side that isn't read.

The arm swings on the ground too, so you can test the redstone before you assemble the craft. The flaps follow once it is a craft.

Any number of wires can run to one servo, and it never gets too weak for the air.
