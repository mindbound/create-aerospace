package io.github.mindbound.createaerospace.aeropanel;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import javax.annotation.Nullable;
import java.nio.ByteBuffer;

/**
 * The saved form of an aero panel's shape, versioned from the start: a compound "AeroPanel" with "Version" (1),
 * "Grid" (9), and "Upper" and "Lower", byte arrays of 81 big-endian signed 16-bit values in grid index order,
 * height = value / 8192. Data this version can't read (a newer Version, a different grid) is kept as it is and
 * written back unchanged, so an older Aerospace never destroys a newer save. The grid's orientation is in the block
 * state ({@link AeroPanelFrame}), so kept data turns with its block too.
 */
public final class AeroPanelShapeNbt {

    public static final String TAG = "AeroPanel";
    public static final int VERSION = 1;

    private AeroPanelShapeNbt() {}

    /** A shape read from a block entity tag, and the raw compound when it couldn't be read. */
    public record Read(AeroPanelShape shape, @Nullable CompoundTag kept) {}

    /** Reads the shape from a block entity tag; a missing compound means the default shape. */
    public static Read read(CompoundTag tag) {
        if (!tag.contains(TAG, Tag.TAG_COMPOUND)) {
            return new Read(AeroPanelShape.DEFAULT, null);
        }
        CompoundTag data = tag.getCompound(TAG);
        if (data.getInt("Version") == VERSION && data.getInt("Grid") == AeroPanelShape.GRID) {
            byte[] upper = data.getByteArray("Upper");
            byte[] lower = data.getByteArray("Lower");
            if (upper.length == 2 * AeroPanelShape.POINTS && lower.length == 2 * AeroPanelShape.POINTS) {
                return new Read(AeroPanelShape.fromRaw(decode(upper), decode(lower)), null);
            }
        }
        return new Read(AeroPanelShape.DEFAULT, data.copy());
    }

    /** Writes the shape into a block entity tag, or the kept compound unchanged if there is one. */
    public static void write(CompoundTag tag, AeroPanelShape shape, @Nullable CompoundTag kept) {
        tag.put(TAG, kept != null ? kept.copy() : encode(shape));
    }

    public static CompoundTag encode(AeroPanelShape shape) {
        CompoundTag data = new CompoundTag();
        data.putInt("Version", VERSION);
        data.putInt("Grid", AeroPanelShape.GRID);
        data.putByteArray("Upper", encode(shape.rawUpper()));
        data.putByteArray("Lower", encode(shape.rawLower()));
        return data;
    }

    private static byte[] encode(short[] values) {
        ByteBuffer buffer = ByteBuffer.allocate(2 * values.length); // big-endian
        buffer.asShortBuffer().put(values);
        return buffer.array();
    }

    private static short[] decode(byte[] bytes) {
        short[] values = new short[bytes.length / 2];
        ByteBuffer.wrap(bytes).asShortBuffer().get(values);
        return values;
    }
}
