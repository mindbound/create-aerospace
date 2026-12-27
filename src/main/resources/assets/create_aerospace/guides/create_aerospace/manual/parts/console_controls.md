---
navigation:
  title: Stick and Pedals on a Console
  parent: parts/index.md
  position: 58
  icon: create_aerospace:control_stick
---

# Stick and Pedals on a Console

The [control stick and the rudder pedals](control_stick.md) also come as parts for a console. So one block before the seat holds pedals, stick, dials and levers.

![A cockpit in one block, seen from above the seat](console_controls.png)

*One block with a floor, a front and a side plate. The stick is lower than the one that stands alone, so it hides no dial.*

You fly with them in the same way. This page tells what is different.

## Put them on

1. Look the way the craft will fly and put a [cockpit plate](cockpit_plate.md) on the floor. A Control Console on the floor will do as well, but not a cabinet.
2. Sneak and click it with the blueprint [Stick and Pedals](cockpit_blueprints.md), and you are done. Or do it with an empty hand: the Console Designer opens.
3. Put the **Rudder Pedals** two pixels from the far edge, so that a front plate still fits, and the **Control Stick** behind them.

In survival each costs one of the item with this name. They point where the plate points. They work only on a floor, and a block has one stick and one set of pedals.

Leave the lowest part of the front plate free, or the pedals hide what is there.

## By wire

Lay [control wires](control_wire.md) as from the stick that stands alone. The rear half of the foot is for roll, the front half for pitch, the pedals are for yaw. Click the foot, not the stick itself. Wires pull without steps, and nobody else can steer your craft over them.

## By Redstone Link

Stick and pedals also send on frequencies, one for each way you can move them. You set them in the designer.

| Part | Its frequencies |
|---|---|
| Control Stick | left and right, back and forward. **Links shown** goes from one pair to the other |
| Rudder Pedals | left and right |

The signal is 1 to 15, by how far you move them. Nothing is sent while nobody has them in hand. With links to [servos](servo.md) you reach flaps where no wire can go, such as those of another craft. The servos' sides are the same as with [other mods' controls](../start/other_controls.md).

Lay a wire **or** send a link to a flap, not both: their pulls add up.

## Levers and switches in flight

Hold Left Shift, aim at a lever and use it. The stick stays where it is, also while you drag the lever. Then let go of Left Shift: the view goes back, or stays tilted, [as after a look at the dials](control_stick.md).

These work well beside a stick. Each needs a Redstone Link with the same frequency, set to receive.

| For | On the console | Put the Redstone Link |
|---|---|---|
| Throttle | T-Handle Lever, with **Invert** on | on an Analog Transmission. The engine is on its shaft, the propeller on its cogwheel. Lever forward is full speed, lever back stops the propeller |
| Engine on and off | Toggle Switch, with **Invert** on | on a clutch between engine and propeller |
| Landing flaps | T-Handle Lever | on the side of a centering servo that turns both flaps down |
| Trim | two Push Buttons | one on each side of a holding servo |
| Wheel brake | T-Handle Lever, or a switch for all or nothing | on top of the Wheel Mount |
| Nose wheel | the pedals' left and right | one before the Wheel Mount and one behind it. If the wheel turns the wrong way, swap them |

An Analog Transmission without a signal runs at full speed. So if you break the throttle's console in flight, the propeller goes on.

## Worth knowing

- A copy of your craft has the same frequencies. If both are near, each stick steers both. Give the copy others, or use wires.
- Create's schematics print consoles without their parts. Put the stick and the pedals on again. Wires to them are printed, and they pull again.
- If you turn a console with a stick, or break it and put it down again, its wires find out anew which way their flaps go. A crossed one is plain then: lay it once more to cross it.
- On the consoles of Control Panels you may have to aim at the foot of the stick to take it. On a cockpit plate the whole stick will do.
- Cables of Drive-By-Sable read nothing from stick and pedals. Computers do so on a cockpit plate only, with the mod Gadgets & Gizmos: [Values for computers](../reference/computers.md).
- While the console rides on a moving contraption of Create, they do nothing.
