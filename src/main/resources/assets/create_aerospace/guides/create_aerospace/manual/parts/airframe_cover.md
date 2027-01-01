---
navigation:
  title: Airframe Cover
  parent: parts/index.md
  position: 6
  icon: create_aerospace:airframe_cover
item_ids:
  - create_aerospace:airframe_cover
---

# Airframe Cover

Closes the hoops of a body with a skin, and lets the air flow past it. It takes one cover for each [airframe](airframe.md). At first the skin is plain canvas, [solid](solid_skin.md) and closed all round. Then you decide for each panel of it what it looks like, and where the body is open.

## Put it on

Click the row of the body with the covers in your hand. Every airframe gets one, the nearest first. If you sneak, only the nearest one does.

A cover reaches from its airframe halfway to the next one, on both sides. So the skin between two airframes is whole only when both have their cover. Where the body ends, the cover also closes that end.

A cover that you add later goes on with the skin that is there already. On a body that has all its covers, a click closes the holes in its skin and costs nothing.

## Paint it and open it

Take a [Rigging Tool](rigging_tool.md). In your main hand, its wheel has a sector for each of these things. The quicker way is to hold the **tool in your off hand** and look at the body. The panel under the crosshair lights up, and your main hand decides what a click does:

| In your main hand | Click | Sneak and click |
|---|---|---|
| nothing | opens the panel, or closes it again | the same panel between all airframes of the body |
| a block | the panel looks like this block | all panels of the body that looked like this one |
| an airframe cover | the panel is plain canvas again | all panels of the body that looked like this one |

You keep the block. Everything that the click will change lights up. If it is the wrong panel, press Ctrl+Z while you look at the body: the undo is the same as for [hoops](airframe.md).

- **Glass** makes a window. Stained glass does too.
- An **open panel** is a cockpit, a door or a hatch. An open one remembers what it was made of.
- A window or an opening is as long as the space between its two hoops. Put an airframe where it should end, and pull its hoop to the exact place.

**Take the tool out of your off hand** when you are done, or your next clicks change panels.

## Which panels there are

![A body seen from the front, with its ten panels](panels.png)

*A body seen from the front, with its ten panels.*

Between two airframes the skin has ten panels: the top, the bottom, the four corners, and an upper and a lower half on each side. An end has the same ten, and a flat one that closes it.

- The two halves of a side meet at the **sill**, a little above the floor. Set the Rigging Tool to **Pull points**, click the airframe and [pull](airframe.md) the pink point beside its hoop to move the sill.
- A corner that is less than half a block round has no panel of its own. It belongs to the top or the bottom.
- On a very round body there is no straight side. There the steep part of the corners is the side.

## Take it off

Sneak and click the airframe with a wrench. You get the cover back, but not what you painted on it. The next click picks up the airframe itself.

You can't see the row under a closed skin. While you hold a wrench in your main hand, you can click it through the skin, and its airframes and the block you aim at show through.

## Good to know

- A light skin weighs 0.02 kpg for each square block, whatever it looks like: about 0.3 kpg for each block of the length of a cabin 3.5 blocks wide and 4 high. A solid one weighs 0.085 kpg for each block of the hull, some four times as much.
- The skin takes most of the [drag](../physics/drag.md) off a body, if every airframe has its cover, the ends are pulled small and nothing slopes too steeply. Openings cost some of that again, glass doesn't.
- Any block that fills its whole space will do, except for some, such as chests and furnaces, that have something inside. A panel always shows a side of the block, never its top.
- You can do all this on a craft too, and in flight once you let go of the stick.
- A schematic with a covered body needs the covers as well.
