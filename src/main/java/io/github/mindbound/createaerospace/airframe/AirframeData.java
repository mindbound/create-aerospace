package io.github.mindbound.createaerospace.airframe;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;


/**
 * What a frame knows by itself, all of it chosen by a player but a hoop nobody has pulled yet. What it draws depends on the next frames too: those are looked up
 * ({@link AirframeRow}), never kept.
 *
 * @param set   a player has pulled it, or it has been part of a craft; until then its hoop goes by what stands around the row
 * @param one   where the body ends past this frame, on the side its v axis points to; null: never pulled
 * @param other the same on the other side. Both sleep while there is another frame on that side
 * @param cover its skin; null: bare
 * @param place where the hoop was pulled to along its v axis, in pixels from the middle of its cell; it goes as far as there is room ({@link Look#plane}). Null: it stands by itself, there or, where the
 *              body ends, at the outer face of the cell
 */
public record AirframeData(Outline hoop, boolean set, @Nullable End one, @Nullable End other, @Nullable Cover cover, @Nullable Integer place) {

    public static final AirframeData DEFAULT = new AirframeData(Outline.ROW, false, null, null);
    private static final String TAG = "Airframe";
    private static final int VERSION = 3; // the first had no covers and no sills; the second is still written for a hoop that stands by itself
    /** So far from the middle of its cell a hoop goes at most. */
    public static final int FARTHEST = 24;

    public AirframeData(Outline hoop, boolean set, @Nullable End one, @Nullable End other) {
        this(hoop, set, one, other, null, null);
    }

    /** The body's last piece: so many pixels past the hoop to an outline of its own. Length 0: there is none now, but its outline is kept. */
    public record End(int length, Outline outline) {
        public static final int LONGEST = 48;
    }

    /** What of a frame is pulled. */
    public enum Part { HOOP, ONE, OTHER }

    public static Part part(boolean one) {
        return one ? Part.ONE : Part.OTHER;
    }

    /** The end on that side if there is one now. */
    public @Nullable End end(boolean one) {
        End e = one ? this.one : other;
        return e == null || e.length == 0 ? null : e;
    }

    /** The outline of a part; null: that end isn't there. */
    public @Nullable Outline outline(Part part) {
        return part == Part.HOOP ? hoop : end(part == Part.ONE) instanceof End e ? e.outline : null;
    }

    /** A number of a part; an end that isn't there has the length 0 and nothing else. Where a hoop stands {@link Look} tells. */
    public int of(Part part, Outline.Grip grip) {
        End e = part == Part.HOOP ? null : end(part == Part.ONE);
        return part == Part.HOOP ? hoop.of(grip) : e == null ? 0 : grip == Outline.Grip.LENGTH ? e.length : e.outline.of(grip);
    }

    /** With a number of a part pulled to a value, as far as it goes; {@code start}: the outline an end begins with. The same object: that part has no such number, or it is there already. */
    AirframeData pulled(Part part, Outline.Grip grip, int value, Outline start) {
        if (part == Part.HOOP) {
            Outline to = hoop.with(grip, value, true);
            return to.equals(hoop) ? this : new AirframeData(to, set || grip != Outline.Grip.SILL, one, other, cover, place); // a sill says nothing about the size, nor does where it stands or an end
        }
        End was = part == Part.ONE ? one : other, now;
        if (grip == Outline.Grip.LENGTH) {
            int to = Mth.clamp(value, 0, End.LONGEST);
            if (to == (was == null ? 0 : was.length)) {
                return this; // pulled in further than it goes: no end has come or gone
            }
            now = new End(to, was == null ? start : was.outline);
        } else if (end(part == Part.ONE) == null) {
            return this;
        } else {
            now = new End(was.length, was.outline.with(grip, value, false));
        }
        return new AirframeData(hoop, set, part == Part.ONE ? now : one, part == Part.OTHER ? now : other, cover, place);
    }

    /** Whether nobody has pulled it since it was {@code then}, whatever has become of its cover; a hoop that goes by what stands around may have changed by itself, but for its sill. */
    public boolean isAsLeft(AirframeData then) {
        return Objects.equals(end(true), then.end(true)) && Objects.equals(end(false), then.end(false)) && hoop.sill() == then.hoop.sill() && Objects.equals(place, then.place) && (then.set ? set && hoop.equals(then.hoop) : !set || hoop.equals(then.hoop));
    }

    public AirframeData withHoop(Outline to, boolean set) {
        return new AirframeData(to, set, one, other, cover, place);
    }

    public AirframeData withCover(@Nullable Cover to) {
        return new AirframeData(hoop, set, one, other, to, place);
    }

    AirframeData withEnds(@Nullable End one, @Nullable End other) {
        return new AirframeData(hoop, set, one, other, cover, place);
    }

    AirframeData withPlace(@Nullable Integer to) {
        return new AirframeData(hoop, set, one, other, cover, to);
    }

    // ---- saved -------------------------------------------------------------------------------------------------------

    /** Data read from a tag, and the tag itself if a newer Aerospace wrote it: then it is written back as it was. */
    public record Read(AirframeData data, @Nullable CompoundTag kept) {}

    static Read read(CompoundTag in) {
        if (!in.contains(TAG, Tag.TAG_COMPOUND)) {
            return new Read(DEFAULT, null);
        }
        CompoundTag t = in.getCompound(TAG);
        int version = t.getInt("Version");
        Outline hoop = version >= 1 && version <= VERSION ? Outline.load(t.getIntArray("Hoop"), true) : null;
        Cover cover = t.contains("Cover") ? Cover.load(t.getCompound("Cover")) : null;
        Integer place = t.contains("Place") ? t.getInt("Place") : null;
        if (hoop == null || place != null && Math.abs((long) place) > FARTHEST || isOdd(t, "One") || isOdd(t, "Other") || t.contains("Cover") && cover == null) {
            return new Read(DEFAULT, t.copy());
        }
        return new Read(new AirframeData(hoop, t.getBoolean("Set"), end(t, "One"), end(t, "Other"), cover, place), null);
    }

    private static boolean isOdd(CompoundTag t, String side) {
        return t.contains(side) && end(t, side) == null;
    }

    private static @Nullable End end(CompoundTag t, String side) {
        CompoundTag e = t.getCompound(side);
        Outline o = Outline.load(e.getIntArray("Outline"), false);
        int length = e.getInt("Length");
        return o == null || length < 0 || length > End.LONGEST ? null : new End(length, o);
    }

    static void write(CompoundTag out, AirframeData data, @Nullable CompoundTag kept) {
        out.put(TAG, kept != null ? kept.copy() : data.save());
    }

    private CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putInt("Version", place == null ? 2 : VERSION);
        t.putIntArray("Hoop", hoop.save());
        t.putBoolean("Set", set);
        if (place != null) {
            t.putInt("Place", place);
        }
        put(t, "One", one);
        put(t, "Other", other);
        if (cover != null) {
            t.put("Cover", cover.save());
        }
        return t;
    }

    private static void put(CompoundTag t, String side, @Nullable End end) {
        if (end != null) {
            CompoundTag e = new CompoundTag();
            e.putInt("Length", end.length);
            e.putIntArray("Outline", end.outline.save());
            t.put(side, e);
        }
    }
}
