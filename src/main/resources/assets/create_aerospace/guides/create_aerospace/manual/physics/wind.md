---
navigation:
  title: Wind
  parent: physics/index.md
  position: 100
---

# Wind

Wings feel the wind if another mod makes it. With Create: Atmospherics installed they feel its weather. Without such a mod the air stands still.

## A steady wind

A craft flies through the air, and the air itself moves over the ground. A steady wind only carries the craft along. Its airspeed, its sinking and its handling stay the same, and only its way over the ground changes.

- Flying **into** the wind you are slower over the ground, so land into the wind.
- Flying **with** it you get further. A glide of 6 : 1 at 15 m/s with 5 m/s of tailwind becomes 8 : 1 over the ground.
- A wind from the side carries you sideways. Point the nose a little into it.

All speeds on the diagram are speeds through the air.

## Gusts

A sudden change of the wind is something else. A gust from ahead gives the wing more speed and lifts it. A gust from below gives it a larger angle and can stall it. A stable craft swings and calms down again.

Wind is often weaker near the ground. When you sink into the wind to land, you lose airspeed on the way down and drop faster. So keep some speed in reserve near the ground: 1.3 times the stall speed is a good rule, and a little more in strong wind.

## Parked craft

A wing lifts whether the craft moves or the air does. A glider of 40 kpg with 26 m² of wing with a fuselage one block wide stays on the ground up to about 23 m/s of wind from ahead. A larger body is pushed away sooner. On four small wheels it begins to creep at about 8 m/s.

In a storm, tie it down, put it under a roof or take it apart. Under a solid roof the air is still. A roof that belongs to another craft doesn't count.

## With Create: Atmospherics

Create: Atmospherics has a drag of its own that goes by the size of a craft's box and not by its shape. With it a craft's body drags twice, and gliders dive and drift. If your craft do that, set `hullDragCoefficient` to `0.0` in `config/aeronauticswinds-common.toml`.
