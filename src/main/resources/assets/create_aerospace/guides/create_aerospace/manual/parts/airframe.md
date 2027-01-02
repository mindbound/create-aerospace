---
navigation:
  title: Airframe and Spacer
  parent: parts/index.md
  position: 5
  icon: create_aerospace:airframe
item_ids:
  - create_aerospace:airframe
  - create_aerospace:airframe_spacer
---

# Airframe and Spacer

A body is built round one straight row of blocks. **Spacers** are light blocks to make this row of, and **airframes** are blocks in it that draw a hoop round the body. Long bars run from each hoop to the next.

The row holds the craft together. The hoops show the shape of the body, and give it that shape: you make each of them as large as the body is there.

## Build one

1. Lay a row of spacers, from the nose to the tail. Other blocks may stand in the row too: an engine, for example. Only air may not.
2. Build what goes inside on top of the row and beside it: a floor, a seat, a stick.
3. Click the **side** of a spacer with an airframe. The two change places, and you get the spacer back. Put one at each end of the body, one at each place where its shape changes, and no two more than 8 blocks apart.
4. Click an airframe with a [Rigging Tool](rigging_tool.md) set to **Pull points** and pull the hoops into shape.
5. Close them with [airframe covers](airframe_cover.md). A body with a skin has far less drag, and its walls are [solid](solid_skin.md).

A new hoop is large enough for what stands there, and it grows when you build something taller. Wings, sails, propellers and thrusters don't count: they stick out of a body. Neither do doors, trapdoors, fence gates, glass panes and iron bars: they stand in an opening of the skin. To have one inside, pull the hoop around it. Once you have changed a hoop's size or its corners it stays as you left it, until you click **Fit by itself** in the [panel with its values](rigging_tool.md). It also stays once it has been on a craft or came from a schematic.

An airframe that you put between two pulled hoops takes the shape that the body has there, or a larger one if something stands in the way.

To put a spacer back in place of an airframe, sneak and click the airframe's side with a spacer.

## Pull a hoop

Choose **Pull points** on the [Rigging Tool](rigging_tool.md)'s wheel and click an airframe, a spacer or the closed skin. Points appear on all hoops of the body. Aim at one, hold the right mouse button and move the mouse.

| Point | What it changes |
|---|---|
| on the sides | the width, the same on both sides |
| at the top, at the bottom | how far the hoop reaches above and below the row |
| on the corners | how round the upper two or the lower two are |
| beside a covered hoop, pink | the sill: where the upper half of a side begins |
| beside the top one, orange | where the hoop stands along the row |
| ahead of the first hoop, behind the last one | how long the end is |

The first and the last airframe can have an **end**, up to 3 blocks long: a nose or a tail beyond the row. Pull it out, and it gets points of its own.

A hoop can **move along the row**, up to 1.5 blocks from the middle of its airframe: to where a windshield begins, for example. By itself it stands in the middle, and in the first and the last airframe at the outer face. It never passes the middle between two airframes: where they stand side by side it moves a third of a block at most. An end begins at its hoop and moves with it.

| Key | What it does | When |
|---|---|---|
| X | pulls every hoop that has the same size at this point, but not along the row | before you start the pull |
| C | goes in quarters of a block | during the pull |
| Ctrl+Z, Ctrl+Y | undo, redo | |

To leave, click the air or choose something else on the wheel. There you can also turn on the first two for good. You can change these keys in the controls, under "Create: Aerospace".

To set a hoop or an end by numbers, open its [values](rigging_tool.md) from the wheel.

You can do this on a craft too, and in flight once you let go of the stick.

## Good to know

- A spacer weighs 0.15 kpg, an airframe 0.2 kpg and a little for its hoop and its end: 0.5 kpg with a hoop 4 blocks wide and 4 high. Stone would be 2 kpg a block. A body this light usually needs its engine in the nose to [balance](../physics/balance.md).
- A hoop can be 7 blocks wide and high.
- Hoops and bars are only drawn, and you can walk through them. A [solid skin](solid_skin.md) stops you. But the air feels the body: without a skin it [drags](../physics/drag.md) as if its hoops were filled with blocks.
- In a slim body with a cover, airframes and spacers aren't drawn where their blocks would come through the skin. They are still there: hold a wrench, or the Rigging Tool set to Pull points, in your main hand and look at the row. Its airframes and the block you aim at show through. Other blocks in the row are drawn, unless you hide them with **One part** on the [Rigging Tool](rigging_tool.md)'s wheel.
- Sneak and click with a wrench to pick up an airframe or a spacer. A covered airframe gives you its cover first. On a craft, change it for the other one instead: without this block the craft falls in two.
- Join the row with Honey Glue before you assemble the craft, like all its other blocks.
- Two airframes join only if they stand the same way. If one is turned, take it out and put it in again: it then follows its neighbor.

[A light plane](../start/light_plane.md) shows it all on an aircraft.
