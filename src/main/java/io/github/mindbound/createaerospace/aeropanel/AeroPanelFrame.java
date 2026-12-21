package io.github.mindbound.createaerospace.aeropanel;

import com.copycatsplus.copycats.foundation.copycat.model.assembly.AssemblyTransform;
import com.simibubi.create.content.contraptions.StructureTransform;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Where an aero panel's grid lies: the in-plane axes u (grid index i) and v (index j) for a FACING, a roll (quarter
 * turns of the grid about FACING, u toward v) and a mirror flag (u reversed). All three are in the block state, so
 * every way of turning a block (Create's schematics and contraptions, Sable's and Simulated's disassembly, vanilla
 * structure placement) turns the grid with it; the grid data itself stays in these local axes. The model, the
 * block and the game tests all use this one table.
 *
 * <p>The model is written once for a panel facing UP with roll 0, u along +x and v along +z; {@link #assembly} turns
 * that frame into the others.
 */
public final class AeroPanelFrame {

    private AeroPanelFrame() {}

    /** A panel's grid axes: FACING, and the directions grid indices i and j increase in. */
    public record Axes(Direction facing, Direction u, Direction v) {}

    /** The axes at roll 0, not mirrored; right-handed, u x FACING = v. */
    private static Direction baseU(Direction facing) {
        return switch (facing) {
            case UP, DOWN, NORTH, SOUTH -> Direction.EAST;
            case EAST -> Direction.DOWN;
            case WEST -> Direction.UP;
        };
    }

    private static Direction baseV(Direction facing) {
        return switch (facing) {
            case UP, EAST, WEST -> Direction.SOUTH;
            case DOWN -> Direction.NORTH;
            case NORTH -> Direction.UP;
            case SOUTH -> Direction.DOWN;
        };
    }

    public static Axes axes(Direction facing, int roll, boolean mirrored) {
        Direction u = baseU(facing);
        Direction v = baseV(facing);
        for (int k = 0; k < roll; k++) { // a quarter turn takes u to v
            Direction oldU = u;
            u = v;
            v = oldU.getOpposite();
        }
        return new Axes(facing, mirrored ? u.getOpposite() : u, v);
    }

    public static Axes axes(BlockState state) {
        return axes(state.getValue(AeroPanelBlock.FACING), state.getValue(AeroPanelBlock.ROLL), state.getValue(AeroPanelBlock.MIRRORED));
    }

    /** The roll that points u along {@code u} without mirroring, or -1 if {@code u} isn't in the panel's plane. */
    public static int rollFor(Direction facing, Direction u) {
        for (int roll = 0; roll < 4; roll++) {
            if (axes(facing, roll, false).u() == u) {
                return roll;
            }
        }
        return -1;
    }

    /**
     * The Copycats+ assembly transform from the model's frame (UP, roll 0) to the panel's: mirror u, roll about the
     * normal, then turn the normal to FACING; it matches {@link #axes}.
     */
    public static AssemblyTransform assembly(BlockState state) {
        Direction facing = state.getValue(AeroPanelBlock.FACING);
        int roll = state.getValue(AeroPanelBlock.ROLL);
        boolean mirrored = state.getValue(AeroPanelBlock.MIRRORED);
        return t -> {
            t.flipX(mirrored);
            if (roll != 0) {
                t.rotateY(90 * roll); // +x toward +z: u toward v
            }
            switch (facing) {
                case UP -> {}
                case DOWN -> t.rotateX(180);
                case NORTH -> t.rotateX(90);
                case SOUTH -> t.rotateX(270);
                case EAST -> t.rotateZ(90);
                case WEST -> t.rotateZ(270);
            }
        };
    }

    /** Block-local position (the cell is 0..1 on each axis) of grid point (i, j) at height h along FACING. */
    public static Vec3 position(Axes axes, double i, double j, double h) {
        double[] p = new double[3];
        add(p, axes.u(), i / AeroPanelShape.CELLS);
        add(p, axes.v(), j / AeroPanelShape.CELLS);
        add(p, axes.facing(), h);
        return new Vec3(p[0], p[1], p[2]);
    }

    /** The inverse of {@link #position}: {i, j, h} of a block-local position. */
    public static double[] gridCoordinates(Axes axes, Vec3 p) {
        return new double[] {
                along(p, axes.u()) * AeroPanelShape.CELLS,
                along(p, axes.v()) * AeroPanelShape.CELLS,
                along(p, axes.facing())};
    }

    // u, v and FACING lie on three different axes, so each axis gets exactly one term.
    private static void add(double[] p, Direction d, double t) {
        p[d.getAxis().ordinal()] += d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? t : 1 - t;
    }

    private static double along(Vec3 p, Direction d) {
        double c = p.get(d.getAxis());
        return d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? c : 1 - c;
    }

    /** Where a structure transform takes a direction: mirror first, then rotation, as Create does for FACING. */
    public static Direction map(StructureTransform transform, Direction d) {
        d = transform.mirrorFacing(d);
        return transform.rotationAxis == null ? d : transform.rotateFacing(d);
    }

    /**
     * The panel's state after a structure transform: the FACING, roll and mirror flag whose axes are the old axes
     * carried along, so every grid point lands where the transform moves it.
     */
    public static BlockState transform(BlockState state, StructureTransform transform) {
        Axes old = axes(state);
        Direction facing = map(transform, old.facing());
        Direction u = map(transform, old.u());
        Direction v = map(transform, old.v());
        for (boolean mirrored : new boolean[] {false, true}) {
            for (int roll = 0; roll < 4; roll++) {
                Axes candidate = axes(facing, roll, mirrored);
                if (candidate.u() == u && candidate.v() == v) {
                    return state.setValue(AeroPanelBlock.FACING, facing)
                            .setValue(AeroPanelBlock.ROLL, roll)
                            .setValue(AeroPanelBlock.MIRRORED, mirrored);
                }
            }
        }
        throw new IllegalStateException("no panel frame has axes " + facing + ", " + u + ", " + v);
    }
}
