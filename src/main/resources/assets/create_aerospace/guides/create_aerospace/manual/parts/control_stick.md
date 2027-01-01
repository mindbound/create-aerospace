---
navigation:
  title: Control Stick and Rudder Pedals
  parent: parts/index.md
  position: 55
  icon: create_aerospace:control_stick
item_ids:
  - create_aerospace:control_stick
  - create_aerospace:rudder_pedals
---

# Control Stick and Rudder Pedals

With these you steer from the seat, with the mouse and two keys. They pull the [control wires](control_wire.md) themselves: no servo, no redstone, no power.

## Placing

Both go on a floor, and they point the way you look. A block has room for one of each. **Put the pedals down first**, at the far edge of the block, then the stick behind them. The seat goes on the next block.

![The stick and the pedals from above](control_stick.png)

*The stick and the pedals from above.*

A click with a wrench turns one of them by 90 degrees. Sneak and click with the wrench to take it off.

## Wiring

| Click | It is for | Lay a wire to |
|---|---|---|
| the rear half of the stick's foot | roll | each aileron |
| the front half of the stick's foot | pitch | the elevators |
| the pedals | yaw | the rudder |

A message tells you which one you have clicked.

**Lay each wire once.** It finds out by itself which way its flap must go:

- Lean the stick to the right, and the flaps on the right go up, those on the left down.
- Pull it back, and the rear edge of a tail goes up. That of a canard goes down.
- Push the right pedal, and a fin at the tail turns its rear edge to the right. Of a V-tail the right half goes down and the left one up.

Right and left count from the stick. Ahead and behind count from the middle of all level panels, so lay the wires when the wing and the tail are up. If a flap still goes the wrong way, lay its wire once more: that crosses it.

If you turn the stick or put it on again, its wires find out anew. A crossed one stays crossed when you turn it.

A flap can hang on the stick and on a [servo](servo.md) at the same time. Their pulls add up. That is how you [trim](../start/steering.md) a craft you fly by hand.

## Flying with them

Click the stick or the pedals, with no wrench, no Rigging Tool and no part for the wires in your hands. If the others stand within 3 blocks, you get both.

| Do this | And |
|---|---|
| move the mouse to a side | the stick leans there: roll |
| pull the mouse toward you | the stick comes back: nose up |
| push the mouse away | the stick goes forward: nose down |
| press the keys for left and right (A and D) | you push the left or the right pedal |
| click the left mouse button | the stick goes to the middle |
| hold Left Shift | you look around and can press buttons. The stick stays where it is |
| click the right mouse button | you let go, and both go to the middle |

The stick stays where the mouse leaves it. The pedals come back by themselves.

**See the dials while you fly.** Hold Left Shift, look down at them and let go: the view stays tilted like that, up to 25 degrees. Look straight ahead with Left Shift to undo it. If you looked farther down or to a side, the view swings back to where it was.

A small display beside the hotbar shows both. A line in it turns green when the stick is in the middle that way. The first tenth of the way still counts as the middle, so you find it easily.

Pulling back is always nose up, whatever "Invert Mouse" says in your options. You can choose another key for looking around in the game's controls, under "Look Around (while flying)".

While you have the controls, Left Shift doesn't get you off the seat. Let go of them first.

## Worth knowing

- When you open the chat or a chest, the stick goes to the middle and the pedals come back. A paused game changes nothing.
- One player has the controls at a time. They go to the middle if that player leaves, dies or gets too far away.
- The stick has no steps. A servo has 15 each way.
- They work on the ground too, but the flaps move only on an assembled craft.
- To see how fast, how high and which way you fly, put [flight instruments](instruments.md) on a console before the seat.
- Both come as parts of a console too, with Redstone Links: see [Stick and Pedals on a Console](console_controls.md).
- Other mods have good controls as well: see [Controls from other mods](../start/other_controls.md).
