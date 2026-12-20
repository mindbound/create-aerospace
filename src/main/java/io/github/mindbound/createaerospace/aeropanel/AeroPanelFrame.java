package io.github.mindbound.createaerospace.aeropanel;

import com.copycatsplus.copycats.foundation.copycat.model.assembly.AssemblyTransform;
import com.simibubi.create.content.contraptions.StructureTransform;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/**
 * Where an aero panel's grid lies for each FACING: the in-plane axes u (grid index i) and v (index j), the model's
 * assembly transform, and how a structure transform (schematic, contraption) moves the grid. The model, the block
 * entity and the game tests all use this one table.
 *
 * <p>The model is written once for a panel facing UP, with u along +x and v along +z; {@link #assembly} turns that
 * frame into the others. So for every FACING, u x FACING = v, and the frames are rotations of each other.
 */
public final class AeroPanelFrame {

    private AeroPanelFrame() {}

    /** The direction grid index i increases in. */
    public static Direction u(Direction facing) {
        return switch (facing) {
            case UP, DOWN, NORTH, SOUTH -> Direction.EAST;
            case EAST -> Direction.DOWN;
            case WEST -> Direction.UP;
        };
    }

    /** The direction grid index j increases in. */
    public static Direction v(Direction facing) {
        return switch (facing) {
            case UP, EAST, WEST -> Direction.SOUTH;
            case DOWN -> Direction.NORTH;
            case NORTH -> Direction.UP;
            case SOUTH -> Direction.DOWN;
        };
    }

    /**
     * The Copycats+ assembly transform from the UP-facing model frame to this FACING, matching {@link #u} and
     * {@link #v}.
     */
    public static AssemblyTransform assembly(Direction facing) {
        return switch (facing) {
            case UP -> AssemblyTransform.IDENTITY;
            case DOWN -> t -> t.rotateX(180);
            case NORTH -> t -> t.rotateX(90);
            case SOUTH -> t -> t.rotateX(270);
            case EAST -> t -> t.rotateZ(90);
            case WEST -> t -> t.rotateZ(270);
        };
    }

    /** Block-local position (the cell is 0..1 on each axis) of grid point (i, j) at height h along FACING. */
    public static Vec3 position(Direction facing, double i, double j, double h) {
        double[] p = new double[3];
        add(p, u(facing), i / AeroPanelShape.CELLS);
        add(p, v(facing), j / AeroPanelShape.CELLS);
        add(p, facing, h);
        return new Vec3(p[0], p[1], p[2]);
    }

    /** The inverse of {@link #position}: {i, j, h} of a block-local position. */
    public static double[] gridCoordinates(Direction facing, Vec3 p) {
        return new double[] {
                along(p, u(facing)) * AeroPanelShape.CELLS,
                along(p, v(facing)) * AeroPanelShape.CELLS,
                along(p, facing)};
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

    /** The FACING that {@link #map} takes to {@code newFacing}. */
    public static Direction unmap(StructureTransform transform, Direction newFacing) {
        for (Direction d : Direction.values()) {
            if (map(transform, d) == newFacing) {
                return d;
            }
        }
        throw new IllegalStateException("no direction maps to " + newFacing);
    }

    /**
     * The shape of a panel that faced {@code oldFacing}, after the transform. For 90-degree rotations and mirrors this
     * is an exact permutation of the grid; heights stay as they are because they are measured along the new FACING.
     */
    public static AeroPanelShape transform(AeroPanelShape shape, Direction oldFacing, StructureTransform transform) {
        Direction newFacing = map(transform, oldFacing);
        Direction mappedU = map(transform, u(oldFacing));
        Direction mappedV = map(transform, v(oldFacing));
        Direction newU = u(newFacing);
        Direction newV = v(newFacing);
        int half = AeroPanelShape.CELLS / 2;
        return shape.mapPoints((i, j) -> {
            int[] ab = new int[2];
            place(ab, mappedU, newU, newV, i - half);
            place(ab, mappedV, newU, newV, j - half);
            return AeroPanelShape.index(ab[0] + half, ab[1] + half);
        });
    }

    // Adds an offset along `mapped` (in eighths, from the cell centre) to the new frame's (u, v) coordinates.
    private static void place(int[] ab, Direction mapped, Direction newU, Direction newV, int amount) {
        if (mapped == newU) {
            ab[0] += amount;
        } else if (mapped == newU.getOpposite()) {
            ab[0] -= amount;
        } else if (mapped == newV) {
            ab[1] += amount;
        } else if (mapped == newV.getOpposite()) {
            ab[1] -= amount;
        } else {
            throw new IllegalStateException(mapped + " is not in the plane of " + newU + " and " + newV);
        }
    }
}
