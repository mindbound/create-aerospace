---
navigation:
  title: Messages
  parent: reference/index.md
  position: 30
---

# Messages

What the diagram, the airframes, the cockpit plates, the dials and the wires say, and what to do about it.

## On the diagram

| It says | Do this |
|---|---|
| No horizontal wing panels here | hang it closer to the wing, or on the craft |
| A fin needs a wing on the craft | add a level wing. A craft with only fins gets no air force |
| Too large to work out | use less span: all wings, tails and fins together can have about 128 blocks of it. Depth doesn't count. **It gets no lift in flight either** |
| Nearest … panels only | the craft has more than 1024 panels |
| … broadside panels left out | the flight direction is probably wrong: turn it |
| The surface this sheet shows is gone | click a surface on the Wing tab |
| The surface this sheet shows stands across the flight | turn the flight direction, or click another surface |
| No air at this height | come down. In the Overworld the air ends at y 320 |
| Hands off: no steady glide | see [Balance](../physics/balance.md) |
| Too tail-heavy: about … kpg at the nose would do | put that much weight in the nose, on top of what is there, or move heavy things forward |
| Made by a newer Aerospace | update the mod |

## About a design

| It says | Do this |
|---|---|
| … held short | build closer to the outline, clear the block in front, or accept it |
| … outside | remove those panels, or widen the design |
| … cells to fill | place panels there |
| section not laid on … | a thinner section, less angle or less dihedral. If you shaped the panels by hand, press **Clear heights** on the NACA tab. If a panel ahead of them or behind them is red, widen the design over it or remove it |
| … hand-shaped | press **Clear heights** on the NACA tab, unless you want these shapes |
| … with points kept | nothing: these points lie beside panels that can't change |
| No one dihedral runs near all these steps | split the wing on the Planform tab and set each segment by itself |
| No section yet | pick one on the NACA tab, or leave the heights as they are |

## When Apply refuses

| It says | Do this |
|---|---|
| the wing goes on past the diagram's reach | assemble the craft first. Then the sheet sees all of it |
| panels have no room for the section | less angle, a thinner section or a shorter chord |
| panels keep their heights and would stand a step off the rest | extend the design over them, or clear their heights |
| the design is a fin's, and this is a wing | pick the right surface, or start from "As built" |
| too soon after the last one | wait a moment and try again |
| This is the wing as built | change the design first: pick a preset, drag a handle or split a segment |
| This wing is too large for a design | a design reaches 64 blocks from the root. Shape such a wing with the [Rigging Tool](../parts/shaping.md) |
| the section can't be laid on … panels | a thinner section, less angle or less dihedral. Panels outside the design also stop it: remove them or widen the design |
| the craft has more panels than the diagram reaches | a design works on craft with up to 1024 panels |

## About flaps

| It says | Do this |
|---|---|
| every block of a flap must be a panel in one plane, facing the same way | draw a smaller frame, fill the holes, or replace the panels that face the other way |
| these panels face along the flight | check the flight direction |
| a panel of it is missing | mend the wing, remove the flap and draw it again |
| the wing goes on behind it | a flap must reach the trailing edge |
| a wing stands right in front of it | draw it again. It then gets a hinge at its front |
| the craft flies another way than it faces | turn the flight direction back, or draw the flap again |
| held 2.7° up | a servo holds the flap there. Click that servo twice to let it go |
| this one held 2.7° up | the flap on the other side stands elsewhere: a servo turns the two against each other, or only one of them |
| It comes out once this is a craft | assemble the craft |
| It stays in: something hangs on it | take the sheet or painting off the flap |
| It stays in: too heavy for the rest | smaller flaps, or a heavier craft |
| No wire bearing: a signal can't reach it | put a wire bearing on the flap |
| One of the two has no wire bearing | put one on the other half's flap too |
| another flap has a panel there | remove that flap first. To make a flap larger, begin the frame on it |
| a flap has at most 64 panels | draw a smaller frame |
| a craft has at most 16 flaps | remove one first |

## About airframes

| It says | Do this |
|---|---|
| No other frame in line with this one | put a second [airframe](../parts/airframe.md) in the row, no more than 8 blocks away and with no air between them. A single one draws only its own hoop |
| The next frame in line is turned another way | take that airframe out and put it in again |
| … no further | the hoop is as large, as small or as round there as it can be, or as far along the row: 1.5 blocks from its own airframe at most, and short of the middle between two of them |
| Step to the side to pull this one | you look along the way the point moves. Look at it from another side |
| Use it on an airframe or a spacer of the body | [covers](../parts/airframe_cover.md) go on the row. Click one of its blocks |
| No airframe in this row yet | put [airframes](../parts/airframe.md) in the row first |
| … frames still need a cover | get that many more covers and click again |
| The holes in this skin are closed | nothing: every airframe has its cover, and the click [mended](../parts/solid_skin.md) the hull. It cost nothing |
| Part of this body isn't loaded: come closer | walk along the body and try again |
| To copy a block onto the skin, hold a Rigging Tool in your off hand | your block went in behind the skin. If you meant to paint, take it out and hold the tool |
| Hold a full block or an Airframe Cover in your other hand to paint with it | with the [Rigging Tool](../parts/rigging_tool.md) in your main hand, the block to paint with belongs in your off hand |
| … can't be hidden: no airframe within 8 blocks | **One part** hides only what is [near a body](../parts/rigging_tool.md) of the same craft. Your click may have worked the block there |
| Only full blocks can cover a panel | use another block. Slabs, stairs, panes and chests won't do |

## About cockpit plates

| It says | Do this |
|---|---|
| A part is in the way, on a plate here or on the one in your hand | open the [designer](../parts/cockpit_plate.md) and move the part two pixels away from that edge. If it is on the plate in your hand, put that one down by itself first |

## About dials that read a block

The [tilt indicator and the engine gauge](../parts/instruments.md). While you link them:

| It says | Do this |
|---|---|
| Now the dial that is to read it | click the dial with the same wire |
| First click a swivel bearing with this wire, then the dial | the dial has nothing to read yet: click the block first |
| First click something that turns with this wire | the same. Thrusters and burners don't turn. At a steam engine click its shaft |
| Its two sides can turn at different speeds | this is a clutch, a gearshift, a speed controller or an Analog Transmission. Click the propeller |
| This dial reads swivel bearings only | click a Swivel Bearing, or take the engine gauge |
| That block is on another craft | what a Swivel Bearing holds is a craft of its own. Click the bearing |
| A wire is begun already | end it, or sneak and click until it is forgotten |

Under the crosshair, when the dial shows OFF:

| It says | Do this |
|---|---|
| Not linked | link it: click the block with a control wire, then the dial |
| The linked block is gone: link another | the dial finds nothing that turns in that place. Put it back, or link the dial anew |
| Nothing to read: this bearing isn't assembled, or what it holds is too far away | turn the bearing's cogwheel a little, or click it with an empty hand |
| This bearing doesn't face left or right of the nose | it reads only bearings on the sides of the craft. If yours is there, correct **Nose** in the designer |
| No reading with a wing straight up or down | the hover indicator needs the craft less steeply banked |

## About stick and pedals on a console

| It says | Do this |
|---|---|
| A stick and pedals work only on a floor plate or a console on the floor, not in a cabinet | take them off in the [designer](../parts/console_controls.md) and put them on a floor plate |
| A block has one stick and one set of pedals: the first ones put there | use the other one, or take that one off |
| A wire holds on the stick's foot: its front half for pitch, its rear half for roll | aim lower, at the foot |

## About wires

| It says | Do this |
|---|---|
| Start at a servo, a stick, pedals, a flap's wire bearing or a spool | a wire can't begin at a hook |
| Roll, Pitch or Yaw: now over hooks, or straight to the flap | go on to the flap that is to do this |
| Wired for roll, pitch or yaw: the flap goes the way you steer | nothing. Lay another wire over the same two ends only if you want the opposite |
| Too far: 32 blocks at most from one to the next | put a hook on the way |
| This wire bearing keeps 8 wires already | go on from another flap's bearing |
| The spool you began at keeps 8 wires already | begin the wire at the other spool |
| A wire from a spool goes to another spool | flaps are pulled by servos, sticks and pedals. A spool only turns another spool |
| No wire bearing on this flap | put one on it |
| This panel is in no flap | draw the flap on the diagram first |
| This flap isn't whole | a panel of it is missing. Mend the wing, remove the flap on the Flaps tab and draw it again |
| The wire begun can't come to this craft | start again at an end on this craft |
| One of these to a block's face | use another face |
| It goes on a floor | a stick and pedals stand on top of a block |
| No room for it there | aim at a free spot of the face. A servo needs two places side by side, a stick two by two, pedals a whole edge of the block |
| The other end goes to a flap's wire bearing | a wire can't join two servos or a servo and a stick. End it on a flap |
| Holding | a signal moves the servo slowly, and it stays there |
| Centering | the servo goes back to the middle without a signal. If it says where it stood, that place is gone |
| Someone else has these controls | wait until they let go |
| Both ends are on the same flap | end the wire on a servo, a stick, pedals or another flap |
| This flap has a wire bearing | one is enough. Lay the wire to that one |
| 16 hooks at most | use fewer hooks. They can be up to 32 blocks apart |
| A wire takes hold of servos, sticks, pedals, hooks, wire bearings and spools | click one of these |
| You can't change this here | this place is protected |
