---
navigation:
  title: Aero Panel
  parent: parts/index.md
  position: 10
  icon: create_aerospace:aero_panel
item_ids:
  - create_aerospace:aero_panel
---

# Aero Panel

The block that wings, tails, fins and flaps are made of. It is the only block of this mod that lifts. All others only [drag](../physics/drag.md).

A new panel is a flat plate, 2 pixels thick, in the middle of its cell. The [wing design diagram](wing_diagram.md) gives whole wings their shape. The [Rigging Tool](shaping.md) moves single points.

## Placing

| Click on | You get |
|---|---|
| a floor or a ceiling | a level panel, its leading edge ahead of you as you look |
| a wall | an upright panel, flat along that wall. For a fin, click a side that faces left or right of the flight |
| the side of another panel | one that goes on in the same plane, turned the same way |

A panel placed beside others takes over the shape of their edges, so a shaped wing goes on without a step.

## Material

Click with a block to cover the panel with it. The material changes only the look. Weight and air forces stay the same.

- A panel weighs 0.125 kpg.
- Panels covered with glass show a line where they meet.

## Taking it away

- Sneak and click with a wrench to pick a panel up, with its material.
- Breaking it drops the panel, its material, and a wire bearing with its wires if it had one.

**Either way its shape is lost.** Assembled craft and Create schematics keep the shape.

## Good to know

- You bump into a panel as if it were the flat plate, however thick you shape it.
- Panels on a Create bearing only weigh. They fly on a craft.
- Where the shape has no thickness at all, the air sees a hole.
- A craft can have at most 1024 strips. Each block of span is 8 strips, on every wing, tail and fin.
