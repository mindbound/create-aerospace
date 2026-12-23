---
navigation:
  title: A first glider
  parent: start/index.md
  position: 10
  icon: create_aerospace:aero_panel
---

# A first glider

This glider has been flown many times while the mod was made. It weighs 40 kpg, glides by itself at about 15 m/s and sinks 2.6 m each second near sea level.

![The glider from above and from the side](first_glider.png)

*The glider from above and from the left. One square is one block.*

## What you need

| Part | Blocks | Where |
|---|---|---|
| Fuselage | 18 stone | one row, along the flight |
| Wing | 24 aero panels | 2 deep, 6 out on each side |
| Tail | 6 aero panels | 1 deep, 3 out on each side |
| Fin | 2 aero panels | 2 high, on the tail end |

You also need a wing design diagram, a wrench, and Create Simulated's Physics Assembler with some Honey Glue. Cover the panels with any block you like: the material changes only how they look.

## Build it

1. Lay the 18 stone in a row. One end is the nose.
2. The wing goes beside the 9th and 10th block from the nose, level with the fuselage. Clicking the fuselage's side would give an upright panel, so click the **top** of the block under the first wing cell instead. That is the ground if the fuselage lies on it. If there is nothing, put a helper block there. **Look toward the nose** while you click. You get a level panel with its leading edge ahead.
3. Click the side of that panel to go on. Each new panel copies the one you click. Start the other half the same way as the first. Then take the helper blocks away.
4. Build the tail the same way, beside the last fuselage block.
5. The fin stands on top of the last fuselage block. Put a helper block to the **left or right** of its place, not ahead of it. The tail is below that spot: sneak while you place the helper, or it becomes the panel's cover. Click the side of the helper that faces the fin's place. Click the top edge of the new panel for the second one. Then take the helper away.
6. Join everything with Honey Glue. Two clicks mark a box, and everything in it is glued. The corners of this box lie in the air: hold Alt to click there. The whole glider must be in the box, with its wing tips, tail and fin, and nothing of the ground.

## Shape it

Words you don't know are in the [Glossary](../reference/glossary.md).

Hang the diagram on top of the 11th block from the nose, right behind the wing, and open it.

Look at the arrow named "flight" first. The diagram draws only the panels, not the fuselage. The big wing must lie ahead of the small tail, on the side the arrow points to. If it doesn't, press **Flight direction** until it does: every figure depends on it.

1. **Wing.** On the NACA tab pick **2412**. On the Span tab click the tip of the wing in the drawing, then press **+** 12 times. The line below the drawing now reads a dihedral of 6 degrees. Press **Apply**.
2. **Tail.** On the Wing tab click the tail. On the NACA tab pick **0012**. On the Chord tab set the incidence to **−1.5** degrees with the **−** button. Press **Apply**.
3. **Fin.** On the Wing tab press **Side view** and click the fin. On the NACA tab pick **0012**. Press **Apply**.

Don't skip this part. The same glider with plain, unshaped panels doesn't glide. It dives straight down.

## Make it a craft

Put the Physics Assembler on top of the 9th fuselage block, over the wing. Hold the right mouse button on it, move the mouse up until its lever is all the way over, and let go. The glider is now a craft.

The assembler came along and weighs 1 kpg, so break it. To take the craft apart later, put one on it again and pull its lever.

## Check it

Open the diagram again. It knows the weight now, and the rest of the figures fill in. On the Wing tab press **Top view** and click the wing first. **Roll in sideslip** is on the Span tab. **Hands off** is under the drawing on the Wing tab.

| Figure | You want | Why |
|---|---|---|
| Static margin | above 0, not red | [Balance](../physics/balance.md) |
| Yaw in sideslip | above 0, not red | [Turning and rolling](../physics/stability.md) |
| Roll in sideslip | below 0 | [Turning and rolling](../physics/stability.md) |
| Hands off | a speed above the stall speed | [Gliding](../physics/gliding.md) |

## Fly it

The glider has no engine. Below about 10 m/s its wings can't carry it, and left alone it settles at about 15 m/s. Pushed along the ground it only slides. So it must be launched high up, along its nose, and then left alone.

In a creative world you can do that by commands. Clear the way ahead, look at the fuselage and enter these four, one after the other. The first stops all crafts, the second pushes this one, the third lifts it by 100 blocks, and the last lets it go:

`/sable paused true`

`/sable physics impulse @v linear x y z local`

`/sable physics translation @v add 0 100 0`

`/sable paused false`

The push is 680 units along the nose, which is 40 kpg at 17 m/s. It goes by the way the nose pointed when you assembled the glider, even if it has turned since. Look toward the nose before you assemble it and press F3. "Towards negative X" means `-680 0 0` in the place of `x y z`, "Towards positive Z" means `0 0 680`, and so on.

It may swing slowly up and down on the way. That is normal. From 100 blocks above the ground it goes roughly 500 blocks in half a minute.

Fly along with it, or put a seat on it and sit down before you launch it. Where the world around it isn't loaded a craft stops in the air. For someone who stands still, that is about 150 blocks away.

Then go on with [Steering it](steering.md).
