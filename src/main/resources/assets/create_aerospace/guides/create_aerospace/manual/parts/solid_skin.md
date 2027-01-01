---
navigation:
  title: Solid Skin
  parent: parts/index.md
  position: 7
  icon: create_aerospace:airframe_cover
---

# Solid Skin

The first [covers](airframe_cover.md) on a body give it a solid skin: a hull of thin blocks that follows its shape. Nobody walks or falls through it, rain and snow stay outside, and things can stand and hang on it. The hull changes by itself whenever you pull a hoop, open a panel or lengthen the row.

## Solid or light

A skin can also be **light**: then it is only drawn. Choose **Solid or light** on the wheel of a [Rigging Tool](rigging_tool.md), look at the body so that it lights up, and click. This has no undo.

A solid skin has two looks: thin sheets on hoops, or thick pieces without hoops. Look at the body, open the wheel and click **Thick pieces** beside it.

Each body has a setting of its own. It works in flight too, once you let go of the stick.

A skin that turns light lets go of whatever hangs on it: lamps, ladders and levers drop. Turned solid again it doesn't put them back.

| | Solid | Light |
|---|---|---|
| Players, mobs, items | stay on their side | go through |
| Rain and snow | stay outside | come in |
| Things on the skin | hold, inside and outside | can't be put there |
| Your clicks | end at the skin | go to what is behind it |
| Weight of a cabin 3.5 blocks wide and high | about 1.1 kpg for each block of its length | about 0.3 kpg |
| [Drag](../physics/drag.md) | the same | the same |

A small aircraft may be too heavy for its engine with a solid skin: give it a light one. A boat, an airship or a large cabin wants a solid one.

A body that got its covers before there were solid skins stays light until you switch it.

## Doors and windows

[Open a panel](airframe_cover.md) and it is open for everybody: for you, for mobs and for rain. Water comes in by it once the craft is assembled, but not while the body is part of the world. Open the upper and the lower half of a side, and you can walk through.

A door, a trapdoor or glass panes can stand in the opening. Click the lowest open place of it with the door. A block in the opening under the door counts as a part of the floor: a hoop that nobody has pulled grows around it, so [pull the hoops](airframe.md) to their size first.

A piston can push a block into an opening and pull it out again, so a sticky piston makes a sliding door. Open the panel first: closed skin stops a piston.

If you bump your head on the way out, pull the top of the hoops up a little.

While you hold a wrench, a cover, an airframe or a spacer in your **main hand**, your clicks go through the skin to the row, the engine and the wires inside. So they do with a [Rigging Tool](rigging_tool.md) set to one of its sectors for wires.

## Put things on it

Click the skin with a block, a lamp, a ladder or a lever, as you would a wall. A short wooden post joins it to a skin that slopes away from it.

What stands where the skin runs, such as a chest in the wall or a wing's root, keeps its place, and the skin closes around it. Take it away and the skin closes there. To put something into the wall of a finished body, open the panel, put it in and close the panel again.

## What it is made of

Each piece of the hull behaves as the block that most of it looks like: its sound, how long it takes to break and with which tool, how well it stands a blast, how slippery it is, and the light it gives. Glowstone panels light the cabin.

Two things don't follow the look. The **weight** is the same for iron and for wool, and a skin of planks doesn't burn.

## In the water

With **Create: Atmospherics** or **Create: Deep Seas** installed, a closed solid hull keeps the water out and floats, if it is light enough for its size. Its bottom, its ends and its sides below the water must be closed, and everything that is open must stay above it. Open the bottom and it fills up and sinks.

Without one of these mods only the blocks themselves float or sink, whether the hull is closed or not.

## Holes, and how to mend them

An explosion, a shell or a drill takes pieces out of the hull. So does a player who breaks one. These holes stay, also when the craft lands or changes. If a chest or planks stood in the skin and are shot out, their place stays open, too. If a block of the row is shot away, the body ends there and stays open.

**To mend a body, click its row with an airframe cover.** All holes close at once, and it costs nothing. If a block of the row is missing, put it back first; an airframe that you put back takes one cover. To close an end that was shot off, click the open end with the Rigging Tool set to **Open or close**, as any [open panel](airframe_cover.md).

## Good to know

- The hull is made anew when the body changes. What hangs on it stays, unless the skin moves away from it.
- In flight the hull can't put a piece where the world is in the way. It comes as soon as there is room.
- If you build a body right on the ground, the ground takes the place of the hull's floor. The hull closes when the craft lifts off.
- In survival nothing drops when you break a piece: it belongs to the cover.
- A schematic brings the hull along. It asks for the covers only.
- What a solid skin can't do is told under [Limits](../reference/limits.md).
