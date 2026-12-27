---
navigation:
  title: Flight Instruments
  parent: parts/index.md
  position: 57
  icon: create_controlling:control_panel
---

# Flight Instruments

Eleven dials that tell you how your craft flies, by day, at night and in a cloud. They are parts for the consoles of Control Panels, so they go on any console, beside its levers, switches and lamps, in any order you like.

![Six instruments on a console](instruments.png)

*The six that nearly every airplane has. Airspeed, attitude and height above; turn and slip, heading and climb below.*

## Put them on a console

1. Place a Control Console where you see it from the seat.
2. Sneak and click it with an empty hand. The Console Designer opens.
3. Pick an instrument from the list of parts and put it on the console. In survival each costs one of Create's speedometers.

For a cockpit with a front and side panels in one block, use [cockpit plates](cockpit_plate.md) as consoles.

They need no power. The tilt indicator and the engine gauge are linked once with a [control wire](control_wire.md), as told below. Look at a dial, and its reading stands in words under the crosshair.

## What they show

| Instrument | It answers |
|---|---|
| Airspeed Indicator | Am I too slow? In meters a second. At the red bar the wing stalls. Stay in the green arc, and well inside it when you turn or land |
| Lift Gauge | How near is the wing to its stall? |
| Attitude Indicator | Which way is up? Sky and ground tilt behind the small airplane, which stands for yours. The marks at the rim show the bank. One line is 10 degrees of pitch, and longer lines are steeper. Beyond about 25 degrees the horizon waits at the rim |
| Altimeter | How high am I? The number is the height (Y) in blocks. The hand goes round once in 100 blocks |
| Height over Ground | How far down is it from here? In blocks |
| Turn and Slip Indicator | How fast do I turn? With the needle on the long mark beside the middle one a full circle takes 30 seconds (12 with a full scale of 90). Is the turn clean? Then the ball is in the middle |
| Heading Indicator | Which way does my nose point? North is 0, east 90, south 180, west 270 |
| Vertical Speed Indicator | Do I climb or sink? Zero is at the left, up is up. In meters a second |
| Hover Indicator | Which way do I drift over the ground? For [hovering](../start/vertical_flight.md) and landing on a spot |
| Tilt Indicator | How far are my engines turned up? 0 pushes ahead, 90 straight up |
| Engine Gauge | How fast does this propeller turn? In turns a minute (rpm), with a red line where you want one |

**Step on the ball.** If it lies to the right, push the right pedal; if it lies to the left, the left one.

How to use them together, to hold a height, turn to a heading and land: [Flying by instruments](../start/flying_by_instruments.md).

## Keep clear of the stall

![Airspeed, lift gauge and height over ground](stall_dials.png)

*Above, the airspeed with its bar and arc, and the lift gauge. Below, the height over ground, and a lamp on the gauge's signal.*

**The red bar** on the airspeed indicator is the [stall speed](../physics/stall.md) of your craft, worked out from its wing and its weight. Load the craft and the bar moves up; let a servo hold landing flaps down and it moves down. The green arc begins a fifth above it.

The bar is for straight flight. A turn, a pull on the stick or a gust asks more of the wing, and then it stalls at a higher speed. **The lift gauge** knows about all of that. It shows how much of the lift that your wing can give is in use, so low is good:

- **Green:** all is well. Straight flight at the start of the green arc uses 70 percent.
- **Yellow:** don't pull or push any harder.
- **Red:** the stall is near. In straight flight the red starts a tenth above the stall speed.
- **The mark at 100:** the wing stalls. Ease the stick, and after a pull let the nose drop.

### A stall bell

The lift gauge sends a redstone signal when its hand is in the red. To hear it:

1. Open the designer, pick the lift gauge and set its frequency, as you would for a switch.
2. Place a Redstone Link on your craft, set the same frequency and make it a receiver.
3. Put a bell beside the link. A bell weighs 1 kpg: on a light craft put it near the nose and look at the diagram again, or take a lamp on the panel in its place, which weighs nothing.

The bell strikes once when the hand goes into the red, and once a second for as long as the wing is stalled. In between the signal is steady at 15. It ends when the hand is well back in the yellow. A lamp on the same frequency shows it too.

## Height over ground

This dial measures from the lowest part of the craft, wheels included, straight down to the first thing below: ground, water or a treetop. It shows 0 when you stand. The first ten blocks take half of the scale, as you need them most when you land.

## Hover, tilt and engine

![Hover indicator, tilt indicator and engine gauge](hover_dials.png)

*Above, the hover indicator and the engine gauge with its red line. Below, two tilt indicators, one for each engine.*

**The hover indicator** looks down on your craft from above. The craft is in the middle, up is ahead, and the dot shows where it drifts to. With the dot in the middle you stand still. The inner ring is 2 m/s, the outer one 5 m/s. Beyond that the steps get smaller, up to 20 m/s at the rim. To stop, push the craft away from the dot.

It shows the way over the ground, so wind counts. If the craft turns on the spot, the dot stays in the middle. On a craft that stands on its tail, up on the dial is the side that its belly faces.

**The tilt indicator** reads a Swivel Bearing that faces left or right and holds an engine: 0 when the engine pushes ahead, 90 when it pushes straight up. The two engines of a pair read alike. It takes the engine as pointing ahead when the bearing took hold of it. If yours pointed up then, set **Built pointing** to up.

**The engine gauge** shows how fast a block of Create turns. Set the **red line** in the designer to a speed that you want to stay under. It is only a mark, it stops nothing.

### Link a dial to a block

1. Take a [control wire](control_wire.md) in your hand and click the block: a propeller, a propeller bearing, a shaft or a motor for the engine gauge, a Swivel Bearing for the tilt indicator.
2. Click the dial.

The wire isn't used up, and nothing stays to be seen. Under the crosshair the dial says which block it reads and where that is, such as "Shaft, 2 left, 1 above". To link it to another block, do the same again. Sneak and click with the wire to forget the first click.

- Block and dial must be on the same craft. An engine that a Swivel Bearing holds is a craft of its own: the bearing itself can be linked, the engine can't.
- **Link the propeller itself.** A motor shows its own speed, also when the clutch or the throttle behind it stops the propeller. Clutches, gearshifts, speed controllers and Analog Transmissions have two speeds and can't be linked.
- The link goes along when the craft is assembled, flies, lands or is copied. If you put the console somewhere else or turn it, link its dials anew.

## Settings

Pick a dial in the designer to change it:

- **Size:** small or large. Large dials have more marks and numbers.
- **Face:** black or cream.
- **Full scale:** the value at the end of the scale, on airspeed, turn, climb and engine.
- **Built pointing**, on the tilt indicator, and **Red line**, on the engine gauge: see above.
- **Nose:** where the nose of the craft is, seen by someone who reads the dial. Usually that is ahead. Change it on a console along a side wall, or one that you read looking backward. Leave it at ahead on [cockpit plates](cockpit_plate.md): they know it from the first plate of their block.

A console that lies on the floor is read from its low edge, one on the ceiling with your head back.

## At night

Click a dial with a **glow ink sac**: its face and hands shine in the dark, as the writing on a sign does. An ink sac takes the glow off again.

## Airspeed and height

The airspeed indicator measures how hard the air presses on the nose, as a real one does. So it shows the speed through the air, not over the ground. With 5 m/s of wind on the nose a parked craft reads 5.

High up the air is thinner and presses less. The dial then shows less than you fly: 7 % less at a height of 100, 24 % less at 200. That is what you want, as the wing feels the same thinner air: **a craft stalls at the same reading at every height.** The speeds on a [wing design diagram](wing_diagram.md) are true speeds for the height the craft is at.

## Worth knowing

- All players aboard see the same.
- On a craft that is parked, or a console that stands on the ground, the dials still show height, heading, wind and engines.
- On a moving contraption of Create they have nothing to go by, and show a red flag, "OFF".
- The lift gauge rests at 0 while the craft stands, and below half the stall speed. On the take-off run it comes up before the craft lifts off.
- The lift gauge shows OFF, and the airspeed indicator has no red bar, until the craft is assembled and has a level wing. The bar is also missing while the stall speed lies beyond the dial's full scale. The height over ground shows OFF where there is no ground below.
- It watches the main wing, as the diagram does. It doesn't notice a tail that stalls first, or a wing that hangs on a bearing.
- The bar counts the weight of the craft and its flaps. What hangs on swivel bearings isn't in it, as on the diagram. The lift gauge isn't fooled by that.
- The height over ground doesn't see other crafts. Over the deck of a carrier it shows the height over the water.
- It knows the wheels of Create: Offroad. With the wheels of other mods it may show a little height when you stand.
- The speed indicators of other mods may read the speed over the ground.
