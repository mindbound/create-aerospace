---
navigation:
  title: Values for computers
  parent: reference/index.md
  position: 45
---

# Values for computers

With the mod Gadgets & Gizmos installed, its **Advanced Control Computer** reads and moves some of our blocks by itself, without redstone or links. How to build something with it is told in [The ACC in the cockpit](../start/acc.md). This page lists every value.

In the computer's editor you find them on a **Get Data** or **Set Data** node once you have picked the block as its target and opened the line with its name. There `flight_roll` is called *Flight Roll*, and they stand in no order. In a script each one is a function: `flight_roll` is read with `getFlightRoll()`, `flight_valid` with `isFlightValid()`, and `command` is set with `setCommand(0.2)`.

## A cockpit plate

Any [cockpit plate](../parts/cockpit_plate.md) of the craft tells how it flies. It needs no dials for that. Ahead is where the block's first dial takes the nose to be, or else where the plate looks.

| Value | In | What it says |
|---|---|---|
| `flight_heading` | degrees | 0 is north, 90 east |
| `flight_pitch` | degrees | nose up is positive |
| `flight_roll` | degrees | right wing down is positive |
| `flight_turn` | degrees per second | to the right is positive |
| `flight_airspeed` | m/s | through the air, as the airspeed dial shows it |
| `flight_climb` | m/s | up is positive |
| `flight_altitude` | blocks | the plate's height in the world |
| `flight_height_over_ground` | blocks | from the lowest part of the craft down |
| `flight_drift_ahead` | m/s | over the ground, of the craft's middle. Back is negative |
| `flight_drift_right` | m/s | the same to the right. Left is negative |
| `flight_lift_share` | 0 to 1 | how much of its lift the wing uses. 1 is the stall |
| `flight_stall_speed` | m/s | with the flaps at rest or trimmed |
| `flight_valid` | yes or no | whether the plate is on a craft |
| `flight_height_valid` | yes or no | whether there is a height over ground |
| `readings` | table | all numbers above in one, without `flight_` in their names |

**What can't be read is 0 in a graph.** Over the void the height over ground is 0, just as on the ground: ask `flight_height_valid` first. Without a wing, and for a moment after the first question, lift share and stall speed are 0 as well.

Near the stall go by the lift share. The stall speed doesn't know of flaps that a lever, a pilot or a computer puts out.

## The parts on a plate

Parts of Control Panels that send or show something are there too, those on all plates of the block. A part's value is called `console_`, then its **name**, then the side its plate is on: `floor`, `front`, `left`, `right`, `back` or `ceiling`. A Rocker with the name *Leveler* on the left plate is `console_leveler_left`.

- A switch or a lever gives 0 to 15. The input of some nodes is yes or no: put a **Compare** in between, which asks whether the number is 0.
- A lamp or a gauge can be set, from 0 to 15, and stays so until it is set to 0. Give it no frequency, or the panel sends the value on it.
- The lines of a Board are `console_line_1_front`, `console_line_2_front` and so on. Set them to a text.
- **Name your parts first,** each name once. A part without one has a long number in its place, and a new name cuts the wires to it.
- The parts of one plate are listed a second time without the side. That is the plate that was put down first, and it changes when that one is taken off: use the names with a side.

## Stick and pedals

On a plate, or standing alone. What they give is where the pilot has moved them.

| Value | In | What it says |
|---|---|---|
| `stick_right`, `stick_back` | −1 to 1 | left and forward are negative |
| `pedals_right` | −1 to 1 | the right pedal ahead is positive |
| `stick_held`, `pedals_held` | yes or no | whether someone has them |

Among the parts of a plate there may also be a value with `control_stick` or `rudder_pedals` in its long name. It is always 0.

## A servo

| Value | In | What it does |
|---|---|---|
| `command` | −1 to 1 | sets a pull that is **added** to all other pulls. 1 is the 15 of a full signal |
| `pull` | −1 to 1 | reads what the servo pulls now, all together |
| `trim` | −1 to 1 | reads where a [holding servo](../parts/servo.md) stands |

**A command lasts two seconds.** Then the servo lets go of it by itself, so a craft whose computer is gone isn't left with a flap out. Give it anew at least once a second, also when it hasn't changed. In a graph that is **On Interval**, with a period of 8 to 20 ticks, and not On Value Change.

**Which way is positive?** Over a plain wire a positive command pulls a wing's flap up and a fin's to the left, over a crossed one the other way. Lay the wires like this:

| Flap | Wires | A positive command |
|---|---|---|
| Ailerons | the right one plain, the left one crossed | leans the craft to the right |
| Elevators behind the wing | plain | brings the nose up |
| Rudder behind the wing | crossed | turns the nose to the right |

Then the numbers fit together: a craft that leans to the right has a positive roll, and a pilot who moves the stick to the right gives a positive `stick_right`.

In a **mirrored** copy of a craft turn the sign of the command around for ailerons and rudder, but not for elevators. Plates are printed bare: put their parts on again, with the same names and on the same sides.

## A script

The computer has a node for programs in the language Lua. This one levels the wings and writes the roll on the panel. Its node needs two Get Data nodes in the same graph, one with the plate and one with the servo as target. It starts by itself once the graph is saved.

It counts on a Rocker named *Leveler* on the left plate and a Board on the front one. Without them it stops with an error: put them on, then save the graph again.

`local cockpit = peripheral.find("create_aerospace:cockpit_plate")`\
`local servo = peripheral.find("create_aerospace:fittings")`\
`while true do`\
`  local now = cockpit.getReadings()`\
`  local roll = now.roll or 0`\
`  local command = 0`\
`  if cockpit.getConsoleLevelerLeft() > 0 then`\
`    command = math.max(-0.33, math.min(0.33, -0.033 * roll))`\
`  end`\
`  servo.setCommand(command)`\
`  cockpit.setConsoleLine1Front(string.format("Roll %.0f", roll))`\
`  sleep(0.2)`\
`end`

- `getReadings()` gets everything in one call. Each call takes a tick.
- What can't be read is `nil`, so `now.height_over_ground or 0` is safer than the bare value.
- A stick that stands alone and a servo are of the same kind to `find`. Name the one you mean with `peripheral.wrap`.
- A computer of CC: Tweaked beside a plate or a servo can call the same functions, as long as Gadgets & Gizmos is there too.

## Good to know

- **Leave the wires of the stick on.** Without its computer a craft that only the computer steers can't be steered at all. With them on the pulls add up.
- **A copy of a craft** may go on moving the servos of the first one. Pick plate and servo anew in it before you save its graph.
- If several computers command one servo, the last one counts.
