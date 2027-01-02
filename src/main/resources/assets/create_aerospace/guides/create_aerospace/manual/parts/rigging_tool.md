---
navigation:
  title: Rigging Tool
  parent: parts/index.md
  position: 95
  icon: create_aerospace:rigging_tool
item_ids:
  - create_aerospace:rigging_tool
---

# Rigging Tool

One tool for shapes, skins and wires: it pulls wing panels and hoops, opens and paints a body's skin, and hides wires and other parts or takes wires off.

## The wheel

Hold **Tab** with the tool in your main hand. Point at a sector of the wheel and let go. That is what a click with the tool does from then on. The display beside the hotbar shows it. You can change the key in the controls, under "Create: Aerospace".

The sectors have short names, such as Solid for **Solid or light**. The middle of the wheel shows the full name of the one you point at.

| Sector | A click |
|---|---|
| Pull points | on a [wing panel](shaping.md) or a [body](airframe.md) shows its points, to pull them |
| Round a hoop | on a body makes the corners of the nearest hoop as round as they go |
| Open or close | opens or closes one panel of a [skin](airframe_cover.md) |
| Every bay | opens or closes the same panel between all airframes of the body |
| Paint | copies the block in your other hand onto a panel |
| Solid or light | switches the [whole skin](solid_skin.md) of a body |
| One wire | hides a [wire](control_wire.md), or shows it again |
| Whole network | does that with all wires of a network, and with their parts |
| One part | hides a hook, a servo or any other part near a body, or shows it again |
| Take off | takes off a wire, a bearing, a hook, a servo, or a stick or pedals that stand alone. Those on a console come off in the [designer](console_controls.md) |

What a click will change lights up first. Only a wing panel and a body without a skin don't: click them to see their points. Where the tool finds nothing for it, the click goes on to the block there, a door or a chest for example. Redstone Links, filters and deployers don't get it, or the tool would end up in them. With **One part** all of these light up near a body, and the click hides them.

With a sector for wires chosen, your clicks go through a solid skin, to what is inside. With the others they are for the skin: with **Pull points** a click on it shows the points of its body.

While you have the stick or the pedals in hand, the tool does nothing and the wheel doesn't open. Let go of them first. You can't break blocks with the tool. To pick up an airframe, a cover, a panel or a spool, take Create's wrench.

## Switches beside the wheel

They stay on until you click them again.

| Switch | What it does |
|---|---|
| One surface | pulls only the side of a wing panel that faces you |
| In the plane | pulls a point on a panel's edge within the plane |
| Whole pixels | pulls by whole pixels, hoops by quarters of a block |
| All hoops alike | pulls or rounds every hoop of the body that has the same size there |
| Thick pieces | how the solid skin looks that you looked at when you opened the wheel. Gray if there was none, or a light one |
| Show all wires | shows every wire, and where parts are hidden, whatever you have in hand |

Three of them have a key, too, which does the same while you hold it: X in the plane, C whole pixels, and X again for all hoops.

**Undo** and **Redo** are there as well, or press Ctrl+Z and Ctrl+Y. They take back shapes, paint and what you opened. They don't take back a switch between solid and light or between thin and thick, nor anything you do to wires. While a sector for wires is chosen, they do nothing.

The third button, **Values**, opens the numbers of a hoop. It is gray if you looked at no body when you opened the wheel. If a sector for wires was chosen, it changes to **Pull points**.

## Values

For exact numbers, look at a [body](airframe.md), hold Tab and click **Values** beside the wheel. A panel opens at the side of the screen with the numbers of the nearest hoop, in blocks. In the world, a blue line shows which hoop it is.

Click a number and type another one, or turn the mouse wheel over it. What you type shows at once, and it counts as soon as you press Enter or go on to something else. It goes to the nearest sixteenth of a block, the width to the nearest eighth: 1.7 becomes 1.75. With Shift, or with the switch **Whole pixels** on, the mouse wheel goes in quarters of a block. A number stops where the hoop can go no further. To look around, drag with the right mouse button.

| Number | What it is |
|---|---|
| Width | from side to side |
| Top, Bottom | how far the hoop reaches above and below the row |
| Upper corners, Lower corners | how round they are |
| Sill | how high above the row a side of the skin parts into two panels. Only a hoop with a cover has one |
| Place in the row | how far the hoop stands from the middle of its airframe: to your right, or with a minus to your left |
| Length | of an end, beyond its hoop. With 0 there is none |

The arrows at the top lead to the next hoop on either side, and past the last one to the **end** of the body, as far as you can reach. Right and left are as you saw the body when you opened the panel. If you look along the body, away from you counts as right, and in an upright row up does.

At the bottom are undo, redo and the switch **All hoops alike**. The last button is **Fit by itself**: the hoop becomes as large as what stands in it asks for, with the corners of a new one. On the ground it then goes on growing with what you build, and the button stays lit, until you change its size or its corners. While the skin there has holes from a blast, the hoop keeps its size: close them first.

A solid skin follows about half a second after your last change. What hung where it moves away drops, and undo doesn't bring that back.

To close the panel, click beside it or press Esc. Esc forgets a number that you were still typing.

## In your off hand

There the tool is for a skin only, whatever you chose on the wheel. With a block in your main hand, a click paints the panel you look at. With an empty main hand it opens or closes the panel. Sneak and click, and it does so to all panels like this one, or to this panel in every bay.

This is handy while you build: you keep your blocks in the main hand. Put the tool away when you are done, or your next clicks change panels.

## Networks

A **network** is what one source pulls: a servo, the pedals, or one direction of a stick, with every wire that goes on from flap to flap. Spools joined to each other are a network, too.

With a sector for wires chosen, all wires show through walls, each network in a color of its own. Hidden wires are dashed. An orange wire is cut, or ends on no flap.

**Whole network** puts all of its wires away, with the hooks, servos and bearings that no other network needs. The next click brings them back as they were: a wire that you had hidden by itself stays hidden.

A hidden hook or servo still works, and it is still there for your clicks. All of them show as soon as you choose a sector for wires, or take a wire, a hook or a servo in your hand.

## Other mods' parts

**One part** also hides what Create, other mods and the game itself bring: links, levers, shafts, engines, tanks, seats, or planks that come through a slim skin. It has to be within 8 blocks of an [airframe](airframe.md), which keeps it in mind. Panels, skin, airframes, spacers, consoles, sticks and pedals are never hidden.

What belongs together goes together: both halves of a door, a whole tank or belt, and a hose or a rope with both of its ends on the same craft.

While **One part** is chosen, a dashed box stands where each part is hidden, and you see it through walls. Point at the middle of the box and click to bring the part back. If another part stands in front, that one lights up instead: point from another side.

A hidden part is out of sight and nothing else. It works, you bump into it, and it makes its smoke and its noise. Your clicks still meet it, so reach what is behind it from another side.

Parts stay hidden when the craft is assembled or taken apart, and in a schematic of it. In a printed copy a box also stands where such a part is still missing, until you put one there by hand. Break a part, and the next one you put there shows.
