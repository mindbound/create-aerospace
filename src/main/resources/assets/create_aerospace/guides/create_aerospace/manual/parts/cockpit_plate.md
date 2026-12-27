---
navigation:
  title: Cockpit Plate
  parent: parts/index.md
  position: 56
  icon: create_aerospace:cockpit_plate
item_ids:
  - create_aerospace:cockpit_plate
---

# Cockpit Plate

A thin console, two pixels thick. Up to four of them share one block, each on another of its sides. So the floor, the front and the side panels of a cockpit fit round your knees.

![A cockpit of plates, three blocks wide](cockpit_plates.png)

*Eight plates in three blocks. The outer blocks hold a floor, a front and a side.*

Each plate is a console of Control Panels. It takes the same parts, also [dials](instruments.md) and [stick and pedals](console_controls.md), and it has a Console Designer of its own: sneak and click that plate with an empty hand. For the usual cockpits there are ready-made [blueprints](cockpit_blueprints.md).

## Build a cockpit

1. Look the way the craft will fly, and put the first plate on the floor.
2. With the next plate in hand, aim at the first one, near the edge where the next should stand. A yellow outline shows where it goes. Click.
3. Do the same at the other edges.
4. To go on into the next block, aim at the thin rim of a plate. The outline shows the plate beside it. Plates in one plane join up, so a front panel can be as wide as you like.

![A yellow outline shows where the next plate goes](plate_outline.png)

*The crosshair is near the right edge of the floor, so the next plate goes there.*

One click puts on one plate, whatever part of the console is under the crosshair. If there is no outline, no plate can go there: that side has one, the block has four, or a part or someone is in the way.

The outline shows too when you aim at a block beside the plates. If that block does something itself, as a lever, a chest or a seat does, sneak as you click.

**Leave room at the edges.** Where two plates meet, one covers a strip of the other, two pixels wide. If a part lies in that strip, you get the message "A part is in the way". Move the part in the designer first. If it is on the plate in your hand, put that one down by itself and move it there. The designer doesn't warn you: a part you put in the strip later is partly hidden.

## Take plates off

Sneak and click a plate with a wrench. You get that one back with all its parts, and the others stay. If you break the block, every plate drops with its parts.

## Which way is ahead

Compasses and horizons have to know where the nose is. The first plate of a block settles it for all the others:

- On the floor or the ceiling, ahead is where you looked when you put it there.
- On a wall, ahead is into the wall.

So begin with the floor or the front panel, and the dials on the side panels are right too. If you began with a side panel, the whole block has ahead on the wrong side, and so have the plates you went on to from there. Take them off and begin with the floor or the front. The setting "Nose" of the [instruments](instruments.md) stays at ahead.

## Light at night

The **Panel Light** is a part like the others, picked in the designer. It lights the whole cockpit, not only itself: the block gives as much light as the brightest Panel Light on its plates, at a full signal as much as glowstone.

![The same cockpit at night, without and with a Panel Light](panel_light.png)

*One light under the middle dials, off and on.*

- Give it a frequency, and the same one to a switch, a lever or a knob. A lever or a knob dims it.
- With **Invert** in the designer it is on without any signal, and a signal puts it out.

On a console of Control Panels, or while it rides on a contraption of Create, it shines but lights nothing around it. If you want to see only the dials in the dark, use a glow ink sac on [them](instruments.md) instead.

## Worth knowing

- Plates are solid. You can stand on them, water doesn't wash them away, and [hooks](wire_hook.md) and [servos](servo.md) hold on their backs.
- They stand in the wind like any block. Under a closed [cover](airframe_cover.md) that costs nothing.
- A block weighs 0.25 kpg, with one plate or with four.
- They are always flat. A wrench doesn't tilt them, nor does the designer.
- Display Links write on all plates of a block. The cables of Drive-By-Sable reach only the parts on the first one. Give the others a Redstone Link's frequency.
- Computers find plates only with the mod Gadgets & Gizmos: [Values for computers](../reference/computers.md). Without it put a Redstone Link beside the computer and give the part its frequency.
- On a moving contraption of Create all plates come along and their switches work, but only the first one is solid.
- If such a contraption turns over, as a drawbridge does, each plate ends up on the side it was turned to. There it lies as a new plate would, so what was at its top may be at its bottom.
- Create's schematics print the plates without their parts, as they do other consoles.
