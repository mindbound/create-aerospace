---
navigation:
  title: Cockpit Blueprints
  parent: parts/index.md
  position: 59
  icon: create_controlling:panel_blueprint
---

# Cockpit Blueprints

Five consoles drawn for you, at the end of our creative tab. Each is a blueprint of Control Panels that already holds a design, and fills one [cockpit plate](cockpit_plate.md) at a time. Its name says which plate.

![Three cockpits filled from blueprints](cockpit_blueprints.png)

*Left: six dials. Middle: the large horizon. Right: the hover instruments. All three have stick and pedals on the floor, the outer ones engine controls at the side.*

| Blueprint | What is on it |
|---|---|
| Six Flight Instruments | above airspeed, attitude and altimeter, below turn and slip, heading and vertical speed, as in most small planes |
| Large Horizon | the same six, with a large attitude indicator and a large heading indicator. It needs the whole width: a side plate would cover its outer dials |
| Hover Instruments | hover indicator and engine gauge, height over ground and vertical speed |
| Stick and Pedals | [stick and pedals](console_controls.md), for the floor only |
| Engine Controls | a switch and a T-Handle Lever, for the left or the right side |

The dials stand high enough that you see them over the pedals. Only the foot of the large heading indicator is behind the stick.

## Fill a cockpit

1. Look the way the craft will fly and put the plates on, first the one on the floor. Leave the seat for later.
2. Stand where the seat will be.
3. **Sneak and click** a plate with its blueprint. "Console design pasted" tells that it worked. Do the same with the others. If a window opens, you missed the plate: close it.
4. Now give the parts their frequencies: sneak and click the plate with an empty hand, and the Console Designer opens. Then lay the [control wires](control_wire.md).
5. Put the seat behind the plates and sit down. Once the propeller is on, [link the engine gauge](instruments.md) to it.

**Pasting replaces all that was on the plate.** If you paste again later, frequencies, settings, paint and the link of a dial are gone. Only control wires stay. To change a single part, use the Console Designer. From the seat you can't paste, as Left Shift gets you off: stand beside it.

If you aim at a lever or a stick of another plate, that plate gets the design. So aim at a bare spot.

## The engine controls

Up is on, down is off, for the switch and for the lever. Both have **Invert** on: down they send the full signal, and that stops the engine. A new one is down.

| Between engine and propeller | The switch | The lever |
|---|---|---|
| a Clutch | the frequency of the Redstone Link on the clutch | none, it does nothing |
| an Analog Transmission | the frequency of the Redstone Link on it | the same one. Up is full speed |

Set the link to receive. With both parts on one frequency the stronger signal counts, so the switch stops the propeller wherever the lever stands.

**Without a frequency they send nothing, and the propeller runs at full speed.** So give them theirs before you put the propeller on, and never paste them in flight.

## Draw your own

Click the air with an empty blueprint, and a window opens in which you draw a design for free. **Save** there keeps it as a file, and **Load** puts it on another blueprint, also in another world.

Click any console with an empty blueprint, without sneaking, to copy it. Then sneak and click another one to paste. That works with all consoles of Control Panels, too. Frequencies and settings are copied along.

In survival an empty blueprint is made from two sheets of paper, lapis lazuli and a brass sheet. Ours have no recipe: copy or load them. To paste, you need the parts themselves: each dial, for example, costs a speedometer.

## Worth knowing

- All five also fill a whole, straight console of Control Panels, Stick and Pedals only one on the floor that is no cabinet. Corner consoles and those of half the depth don't take them.
- The three for the front leave no room for a plate on the ceiling of the same block.
- If you draw something else on one of ours, it keeps its name. Rename it in an anvil.
- JEI shows only one blueprint, the empty one. Ours are in the creative tab.
