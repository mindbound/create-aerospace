---
navigation:
  title: Flaps
  parent: parts/index.md
  position: 50
  icon: minecraft:iron_trapdoor
---

# Flaps

Panels at a wing's trailing edge can turn on a hinge, and so can a whole tail or fin. You set them on the diagram's **Flaps** tab. This tab works on the wing as it stands, and at once. There is no Apply.

What flaps do to the air is on the page [Control surfaces](../physics/control_surfaces.md). How to move them is on [Control Wire](control_wire.md).

## Setting one

Press on a panel, drag a frame over the ones that shall turn, and let go. The other half of the wing gets the same flap.

| Do | To |
|---|---|
| hold Shift, then draw | make a flap on this side only |
| begin the frame on a flap | make that flap larger or smaller |
| click a flap | pick it |
| click the button beside **−** and **+** | choose which angle they change: **Down**, **Up** or **Neutral**. On a fin: **Left**, **Right** or **Neutral** |
| press **−** or **+** | change it by a degree, with Shift by a tenth |
| hold Ctrl as well | change only this flap, not its twin |
| click **Remove** | make it a fixed part of the wing again |

A new flap turns 20 degrees down and 20 up. 45 is the most.

The **neutral** angle is where the flap stands without a signal. Leave it at 0, or use it to [trim](../physics/balance.md) the craft.

## What can be a flap

- A full rectangle of panels in one plane, all facing the same way, 64 at most.
- It must reach the trailing edge.
- A craft can have 16 flaps.

If wing stands in front of the flap, the hinge is at the flap's front edge, and a dark metal bar shows it. If nothing stands in front, the **whole surface** turns, about a quarter of its chord. It has no bar.

## On the craft

Flaps move only on an assembled craft. On the ground they are part of the wing. A flap comes out by itself a moment after you assemble the craft, and turns at 60 degrees a second.

It stays in if a sheet or a painting hangs on it, or if the craft's flaps together weigh more than the rest of the craft.

You can't shape a flap by hand while it is out. Take the craft apart first.
