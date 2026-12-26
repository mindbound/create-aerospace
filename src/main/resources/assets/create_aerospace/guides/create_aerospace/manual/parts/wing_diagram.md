---
navigation:
  title: Wing Design Diagram
  parent: parts/index.md
  position: 30
  icon: create_aerospace:wing_diagram
item_ids:
  - create_aerospace:wing_diagram
---

# Wing Design Diagram

A sheet that hangs on a block and does three things: it reads a craft's figures, it lays a designed shape onto the panels, and it sets the flaps.

## Hanging it

Use it on any side of a block, floors and ceilings too. Click it to open it, and hit it to take it down. It keeps its designs as an item.

- **On the ground** it sees the panels within 16 blocks to each side and 8 up or down.
- **On a craft** it sees all of them, up to 1024.

Hang it on the fuselage, not on a flap: a flap with a sheet on it can't turn. A sheet left on the craft also remembers which way the craft flies.

A sheet hung on a panel shows that panel's wing. Anywhere else it shows the **main wing**, which is the level wing with the most panels.

## The six tabs

| Tab | What for |
|---|---|
| Wing | the figures, the flight direction, and picking a wing, tail or fin |
| [Planform](designing.md) | the outline from above |
| [Span](designing.md) | dihedral and twist |
| [Chord](designing.md) | the section |
| [NACA](designing.md) | ready-made sections |
| [Flaps](flaps.md) | parts that turn |

Ctrl+Tab goes to the next tab. Nearly everything on the screen has a tooltip.

## The Wing tab

**Flight direction** turns the way the craft flies by 90 degrees. Check the arrow before you read anything else.

**Side view** shows the craft from its left side, where the fins are. **Top view** goes back.

**Click a surface** to work on it. Click again if another one lies behind it. The sheet keeps a design for each surface.

| In the drawing | Means |
|---|---|
| blue | the surface you work on |
| gray | the craft's other surfaces |
| pale outline | panels left out of the figures |
| pale strips between two halves | a gap the wing bridges |
| red strip | where the stall starts |
| green dashed line | the neutral point |
| red cross | the center of mass |
| dashed outline | the design on the sheet |

## The figures

What each row means, and what to do with it, is on the page [Every figure](../reference/figures.md). The most important ones turn red when the craft is unstable.

The weight, the body drag, the stall speed and the glide need an assembled craft. The wing's own figures work on the ground too.

Two lines under the drawing tell how the craft flies:

- **Hands off** is the glide it settles into when nobody steers, with the trim as it is now.
- **Now** is how it flies at this moment, through the air.

## Two kinds of undo

This one trips everybody once.

- The **Undo** button takes back your last change to the **panels**: an Apply, a flap, or a point moved by hand. It also takes back the pull of a [hoop](airframe.md). The design stays on the sheet.
- **Ctrl+Z** on the Planform, Span, Chord and NACA tabs takes back your last change to the **design**. The panels stay.

On the Flaps tab both do the same: they take back a change to the panels.

## Moving and copying

A sheet goes along with its craft and with Create's schematics. A Create bearing leaves it behind, and it drops.
