---
navigation:
  title: Control Wire
  parent: parts/index.md
  position: 90
  icon: create_aerospace:control_wire
item_ids:
  - create_aerospace:control_wire
---

# Control Wire

Carries the pull of a [control stick, pedals](control_stick.md) or a [servo](servo.md) to a flap, or from one flap to the next. Between two [spools](spool.md) it carries rotation.

It also links a tilt indicator or an engine gauge to the block it is to read: click the block, then [the dial](instruments.md).

## Laying one

1. Click a servo, a stick, pedals, a flap with a [wire bearing](wire_bearing.md), or a spool.
2. Click [hooks](wire_hook.md) on the way, if you want any.
3. Click the other end.

One item makes one wire, however long it is. From one part to the next it can go 32 blocks. Sneak and click to take back the last part you clicked.

Both ends must be on the same craft, or both on the ground.

## Plain and crossed

A wire has two strands, a red one and a blue one. **Lay a wire again between the same two ends, and its strands cross.** The flap then goes the other way. Do it once more and it is plain again. You need a control wire in your hand for this, but it isn't used up.

| Wire | Pull to the red side | Pull to the blue side |
|---|---|---|
| servo to a wing or tail flap, plain | trailing edge **up** | trailing edge down |
| servo to a fin's flap, plain | trailing edge **left** | trailing edge right |
| flap to flap, plain | both go the same way | both go the same way |
| flap to flap, crossed | they go opposite ways | they go opposite ways |

A wire from a stick or pedals is plain when the craft does what you steer, wherever the flap is. Crossed, it does the opposite.

![A plain and a crossed wire](crossed.png)

*Plain on the left, crossed on the right.*

## More than one pull

A flap can hang on several servos, and on the stick and the pedals too. Their pulls are added, and the sum stops at 15. So one flap can do two jobs:

- **Elevons**: the flaps of a wing without a tail, for both roll and pitch. Lay two wires from the stick to each of them, one for roll and one for pitch.
- **Flaperons**: ailerons that also go down together for slow flight. Wire them to the stick for roll, and a servo plain to both. Its blue side lowers them.
- **Trim**: a servo on the elevators that [holds](servo.md) its place. It sets the speed the craft flies by itself, and the stick works from there.

What one of them holds, the other no longer has: with flaperons all the way down, only half of the roll is left.

One servo can also move a whole row of flaps. Wire it to the first, and lay wires on from flap to flap.

## Seeing them

Hold any wire part and all wires show through walls. A wire from a servo, a stick or pedals has a red and a blue strand. A wire from flap to flap or from spool to spool is light gray. A hidden wire is dashed.

Hold a [Rigging Tool](rigging_tool.md) with one of its sectors for wires chosen, and each network has a color of its own instead.

An **orange** wire pulls and turns nothing, and without another one its flap goes to neutral. Choose **One wire** on the tool's wheel and point at it to read why:

- **It is cut**: a part on its way is gone. Lay the wire again between the same ends to mend it. You need a wire in your hand, but it isn't used up.
- **It ends on no whole flap**: the flap lacks a panel, or there is none. So put the missing panels back and draw that flap again on the diagram. Laying the wire again doesn't help.

To hide wires or to take them off, choose what you want on the wheel. Then point at a wire within reach until it lights up, and click. This works through walls and wings:

| On the wheel | A click |
|---|---|
| One wire | hides the wire, or shows it again |
| Whole network | hides all wires that one servo, the pedals, or one direction of a stick pulls, with the hooks, servos and bearings that only they use, or brings them back as they were |
| Take off | takes it off. You get the item back |
