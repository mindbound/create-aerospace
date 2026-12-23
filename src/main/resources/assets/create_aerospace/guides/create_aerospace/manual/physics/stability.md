---
navigation:
  title: Turning and rolling
  parent: physics/index.md
  position: 80
---

# Turning and rolling

Balance keeps the nose at the right height. Two more things keep the craft straight and level: a fin and dihedral. Both work through the **sideslip**, the angle at which the air comes from one side.

## The fin

A fin behind the centre of mass turns the nose into the air, as a weathervane does. When the air comes from the right, it pushes the fin to the left, and the nose goes right.

![A fin in sideslip](yaw.png)

*From above: the air comes from the right, and the fin turns the nose into it.*

The row "Yaw in sideslip" gives this as a coefficient per degree. **It must be above 0.** The fin's area times its distance from the centre of mass is what counts:

**fin volume = (fin area × distance) / (wing area × span)**

The first glider has a fin volume of about 0.05. Real aircraft have about 0.02 to 0.09.

The row itself is another, much smaller number. The first glider has 0.0019 there, and 0.0015 to 0.01 is common here. Real light aircraft have about 0.001, since their fuselages work against the fin. Here a fuselage does nothing.

If it is red, add a panel to the fin, or put the fin further back.

## Dihedral

**Dihedral** is the upward tilt of the wing halves. When the craft banks, it slips toward the low side. The air then meets the low wing at a larger angle than the high one, so the low wing lifts more and rises.

![Dihedral in sideslip](dihedral.png)

*From behind: the craft slips to the right, and the right wing gets the larger angle of attack.*

The row "Roll in sideslip" on the Span tab gives this per degree. **Here below 0 is stable.** Light aircraft have −0.001 to −0.002, and a straight wing gets there with 4 to 8 degrees:

| Dihedral | 0° | 2° | 4° | 6° | 8° | 10° |
|---|---|---|---|---|---|---|
| Roll in sideslip | 0 | −0.0005 | −0.0009 | −0.0014 | −0.0019 | −0.0024 |

Up to 10 degrees it costs almost no lift. The first glider has 6 degrees. A bank of 15 degrees halves in about 4 seconds and is nearly gone after half a minute.

Without dihedral nothing levels the wings. Sooner or later one drops, the nose follows it down, and the craft goes into a **spiral**: a banked turn of 15 to 30 degrees that it doesn't leave by itself. It flies faster there and sinks up to twice as fast.

A fin above the centre of mass helps a little too, though the row doesn't count it. On real aircraft a wing on top of the fuselage and a swept wing help as well. Here they do nothing, so use dihedral. Too much dihedral with too small a fin makes a craft rock from side to side while it flies on.

## In short

| Row | Stable when | Comes from |
|---|---|---|
| Static margin | above 0 | tail, weight forward |
| Yaw in sideslip | above 0 | fin |
| Roll in sideslip | below 0 | dihedral |

The diagram shows each of them in red when it is wrong. One case stays black: a flat wing has a roll in sideslip of 0, and nothing levels it.
