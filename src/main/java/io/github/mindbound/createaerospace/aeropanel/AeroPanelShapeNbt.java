package io.github.mindbound.createaerospace.aeropanel;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import javax.annotation.Nullable;
import java.nio.ByteBuffer;

/**
 * The saved form of an aero panel's shape data, versioned: a compound "AeroPanel" with "Version" and "Grid" (9).
 * <ul>
 *   <li>Version 3, written only for a panel that is part of a flap: as version 2, and "Hinge" ({@link AeroPanelHinge}, 4 or 12 whole numbers).</li>
 *   <li>Version 2: "Design" and "Offset" ({@link AeroPanelData}), each a compound with "Upper" and "Lower" (81
 *       values in grid index order) and "EdgeU" and "EdgeV" (18 values, {@link AeroPanelLayer} has the layout).
 *       Parts that are all zero are left out: "Offset" for a panel with no hand edits, "EdgeU" and "EdgeV" with no
 *       in-plane offsets; a missing part reads as zeros.</li>
 *   <li>Version 1 (the spike): "Upper" and "Lower" only; read as the design, with no offsets.</li>
 * </ul>
 * Values are byte arrays of big-endian signed 16-bit numbers, value / 8192 blocks. Data this version can't read (a
 * newer Version, a different grid, wrong lengths) is kept as it is and written back unchanged, so an older Aerospace
 * never destroys a newer save. The grid's orientation is in the block state ({@link AeroPanelFrame}), so kept data
 * turns with its block too.
 */
public final class AeroPanelShapeNbt {

    public static final String TAG = "AeroPanel";
    public static final int VERSION = 3, WITHOUT_HINGE = 2;

    private AeroPanelShapeNbt() {}

    /** Shape data read from a block entity tag, and the raw compound when it couldn't be read. */
    public record Read(AeroPanelData data, @Nullable CompoundTag kept) {
        public AeroPanelShape shape() {
            return data.shape();
        }
    }

    /** Reads the shape data from a block entity tag; a missing compound means the default. */
    public static Read read(CompoundTag tag) {
        if (!tag.contains(TAG, Tag.TAG_COMPOUND)) {
            return new Read(AeroPanelData.DEFAULT, null);
        }
        CompoundTag data = tag.getCompound(TAG);
        if (data.getInt("Grid") == AeroPanelShape.GRID) {
            int version = data.getInt("Version");
            if ((version == VERSION || version == WITHOUT_HINGE) && data.contains("Design", Tag.TAG_COMPOUND)) {
                AeroPanelLayer design = readLayer(data.getCompound("Design"));
                AeroPanelLayer offset = data.contains("Offset", Tag.TAG_COMPOUND) ? readLayer(data.getCompound("Offset")) : AeroPanelLayer.ZERO;
                AeroPanelHinge hinge = version == VERSION ? AeroPanelHinge.decode(data.getIntArray("Hinge")) : null;
                if (design != null && offset != null && (hinge != null || version == WITHOUT_HINGE)) {
                    return new Read(new AeroPanelData(design, offset).withHinge(hinge), null);
                }
            } else if (version == 1) {
                short[] upper = decode(data.getByteArray("Upper"), AeroPanelShape.POINTS);
                short[] lower = decode(data.getByteArray("Lower"), AeroPanelShape.POINTS);
                if (upper != null && lower != null) {
                    short[] noEdges = new short[AeroPanelLayer.EDGE];
                    return new Read(new AeroPanelData(AeroPanelLayer.fromRaw(upper, lower, noEdges, noEdges), AeroPanelLayer.ZERO), null);
                }
            }
        }
        return new Read(AeroPanelData.DEFAULT, data.copy());
    }

    /** Writes the shape data into a block entity tag, or the kept compound unchanged if there is one. */
    public static void write(CompoundTag tag, AeroPanelData data, @Nullable CompoundTag kept) {
        tag.put(TAG, kept != null ? kept.copy() : encode(data));
    }

    public static CompoundTag encode(AeroPanelData data) {
        CompoundTag out = new CompoundTag();
        out.putInt("Version", data.hinge() == null ? WITHOUT_HINGE : VERSION);
        out.putInt("Grid", AeroPanelShape.GRID);
        out.put("Design", encodeLayer(data.design()));
        if (!data.offset().isZero()) {
            out.put("Offset", encodeLayer(data.offset()));
        }
        if (data.hinge() != null) {
            out.putIntArray("Hinge", data.hinge().encode());
        }
        return out;
    }

    private static CompoundTag encodeLayer(AeroPanelLayer layer) {
        CompoundTag out = new CompoundTag();
        out.putByteArray("Upper", encode(layer.rawUpper()));
        out.putByteArray("Lower", encode(layer.rawLower()));
        short[] edgeU = layer.rawEdgeU();
        short[] edgeV = layer.rawEdgeV();
        if (!isZero(edgeU)) {
            out.putByteArray("EdgeU", encode(edgeU));
        }
        if (!isZero(edgeV)) {
            out.putByteArray("EdgeV", encode(edgeV));
        }
        return out;
    }

    private static boolean isZero(short[] values) {
        for (short value : values) {
            if (value != 0) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    private static AeroPanelLayer readLayer(CompoundTag tag) {
        short[] upper = decode(tag.getByteArray("Upper"), AeroPanelShape.POINTS);
        short[] lower = decode(tag.getByteArray("Lower"), AeroPanelShape.POINTS);
        short[] edgeU = tag.contains("EdgeU") ? decode(tag.getByteArray("EdgeU"), AeroPanelLayer.EDGE) : new short[AeroPanelLayer.EDGE];
        short[] edgeV = tag.contains("EdgeV") ? decode(tag.getByteArray("EdgeV"), AeroPanelLayer.EDGE) : new short[AeroPanelLayer.EDGE];
        return upper == null || lower == null || edgeU == null || edgeV == null ? null : AeroPanelLayer.fromRaw(upper, lower, edgeU, edgeV);
    }

    private static byte[] encode(short[] values) {
        ByteBuffer buffer = ByteBuffer.allocate(2 * values.length); // big-endian
        buffer.asShortBuffer().put(values);
        return buffer.array();
    }

    @Nullable
    private static short[] decode(byte[] bytes, int count) {
        if (bytes.length != 2 * count) {
            return null;
        }
        short[] values = new short[count];
        ByteBuffer.wrap(bytes).asShortBuffer().get(values);
        return values;
    }
}
