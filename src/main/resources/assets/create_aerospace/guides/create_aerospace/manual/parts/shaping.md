---
navigation:
  title: Shaping by hand
  parent: parts/index.md
  position: 20
  icon: create_aerospace:rigging_tool
---

# Shaping by hand

Each panel has 9 × 9 points on its upper and on its lower surface, 2 pixels apart. With the [Rigging Tool](rigging_tool.md) you can move them one by one: for rounded tips, fairings, and shapes the diagram doesn't know. For whole wings the [diagram](designing.md) is faster.

## How to

1. Choose **Pull points** on the tool's wheel and click a panel. Points appear on it and on the panels connected to it, up to 64.
2. Aim at a point. It turns yellow.
3. Hold the right mouse button and look up or down. The point follows, and turns green.
4. Let go.

To leave, click the air or another block, or choose something else on the wheel. Click another panel to go on there. While you shape, your left button doesn't break these panels.

| Key | What it does | When to press it |
|---|---|---|
| none | moves both surfaces together: the thickness stays | |
| X | moves a point on the edge within the plane: the outline | before you start the drag |
| C | snaps to whole pixels | during the drag |
| Ctrl+Z, Ctrl+Y | undo, redo | |

You can change these keys in the controls, under "Create: Aerospace". What X and C do you can also turn on for good, beside the wheel.

To move only the surface that faces you, and make the panel thicker or thinner, turn on **One surface** beside the wheel.

Points on a shared edge move in all the panels that share them, so no gaps open.

## Limits

- A point can go half a block above or below the panel's cell.
- An edge can go half a block in, or almost half a block out, and only into free space.
- A drag stops before the panel would fold over or run into a block.

## Design and hand

A panel keeps two layers: what a design laid, and what you did by hand on top. A new design keeps your hand's work. If you want to be rid of it, press **Clear heights** on the diagram's NACA tab.

Undo goes back 32 steps, and it is shared with the diagram's Apply and with the hoops of [airframes](airframe.md). It is lost when you leave the world.

A flap can't be shaped while the craft is assembled. Take the craft apart first.
