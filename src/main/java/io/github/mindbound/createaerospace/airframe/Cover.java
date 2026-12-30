package io.github.mindbound.createaerospace.airframe;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.Tags;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * What a cover makes of a frame: the skin on each of its two sides, half a bay long, or as long as the body's end there. Both frames of a bay have their own half of it, so
 * each knows all it draws.
 *
 * @param one the side its v axis points to
 */
public record Cover(Skin one, Skin other) {

    public static final Cover CANVAS = new Cover(Skin.CANVAS, Skin.CANVAS);

    /** The pieces of a skin that have a material of their own; right is where the frame's u axis points. The cap closes an end: it sleeps in a bay. */
    public enum Place {
        TOP, BOTTOM, UPPER_LEFT, UPPER_RIGHT, LOWER_LEFT, LOWER_RIGHT, LEFT, RIGHT, LEFT_LOW, RIGHT_LOW, CAP;

        public Place mirrored() {
            return switch (this) {
                case TOP, BOTTOM, CAP -> this;
                case UPPER_LEFT -> UPPER_RIGHT;
                case UPPER_RIGHT -> UPPER_LEFT;
                case LOWER_LEFT -> LOWER_RIGHT;
                case LOWER_RIGHT -> LOWER_LEFT;
                case LEFT -> RIGHT;
                case RIGHT -> LEFT;
                case LEFT_LOW -> RIGHT_LOW;
                case RIGHT_LOW -> LEFT_LOW;
            };
        }
    }

    /** By the strip between the points k and k + 1 of an outline ({@link Outline#points}). */
    private static final Place[] STRIPS = {Place.UPPER_LEFT, Place.UPPER_LEFT, Place.TOP, Place.UPPER_RIGHT, Place.UPPER_RIGHT, Place.RIGHT, Place.RIGHT_LOW,
            Place.LOWER_RIGHT, Place.LOWER_RIGHT, Place.BOTTOM, Place.LOWER_LEFT, Place.LOWER_LEFT, Place.LEFT_LOW, Place.LEFT};
    /** Less than this many pixels is too narrow to be a panel by itself. */
    private static final int NARROW = 8;

    /** The panel that strip k of a skin between two outlines belongs to; whichever of the two comes first. */
    public static Place at(int strip, Outline a, Outline b) {
        Place p = STRIPS[strip];
        boolean upper = p == Place.UPPER_LEFT || p == Place.UPPER_RIGHT, lower = p == Place.LOWER_LEFT || p == Place.LOWER_RIGHT;
        if ((upper && isSteepSide(true, a, b) || lower && isSteepSide(false, a, b)) && (strip == 0 || strip == 4 || strip == 7 || strip == 11)) {
            p = switch (p) {
                case UPPER_LEFT -> Place.LEFT;
                case UPPER_RIGHT -> Place.RIGHT;
                case LOWER_RIGHT -> Place.RIGHT_LOW;
                default -> Place.LEFT_LOW;
            };
        }
        return shown(p, a, b);
    }

    /** The panel that shows in a panel's place: a corner too narrow for one goes with top or bottom, and a side all over or under its sill has one half only. */
    public static Place shown(Place p, Outline a, Outline b) {
        return switch (p) {
            case UPPER_LEFT, UPPER_RIGHT -> isNarrow(true, a, b) ? Place.TOP : p;
            case LOWER_LEFT, LOWER_RIGHT -> isNarrow(false, a, b) ? Place.BOTTOM : p;
            case LEFT, RIGHT -> hasHalf(true, a, b) ? p : p == Place.LEFT ? Place.LEFT_LOW : Place.RIGHT_LOW;
            case LEFT_LOW, RIGHT_LOW -> hasHalf(false, a, b) || !hasHalf(true, a, b) ? p : p == Place.LEFT_LOW ? Place.LEFT : Place.RIGHT;
            default -> p;
        };
    }

    // whether a side has an upper or a lower half of its own
    private static boolean hasHalf(boolean upper, Outline a, Outline b) {
        return isSteepSide(true, a, b) || isSteepSide(false, a, b) ? isSteepSide(upper, a, b) : a.half(upper) > 0 || b.half(upper) > 0;
    }

    private static boolean isNarrow(boolean upper, Outline a, Outline b) {
        Outline.Grip corner = upper ? Outline.Grip.UPPER : Outline.Grip.LOWER;
        return Math.max(a.of(corner), b.of(corner)) < NARROW;
    }

    // a round body has next to no straight side: the steep flat of its corner is one
    private static boolean isSteepSide(boolean upper, Outline a, Outline b) {
        return !isNarrow(upper, a, b) && Math.max(a.side(), b.side()) < NARROW;
    }

    public static boolean isGlass(@Nullable Block material) {
        return material != null && material.defaultBlockState().is(Tags.Blocks.GLASS_BLOCKS);
    }

    /** @param material the block whose side it shows, null: canvas; an open panel keeps it for when it is closed */
    public record Panel(@Nullable Block material, boolean open) {
        public static final Panel CANVAS = new Panel(null, false);

        Panel of(@Nullable Block material) {
            return new Panel(material, open);
        }

        Panel open(boolean open) {
            return new Panel(material, open);
        }
    }

    /** @param panels one for each {@link Place}, also for those that don't show */
    public record Skin(List<Panel> panels) {
        static final Skin CANVAS = new Skin(Collections.nCopies(Place.values().length, Panel.CANVAS));

        public Panel at(Place p) {
            return panels.get(p.ordinal());
        }

        Skin with(UnaryOperator<Panel> change, Predicate<Place> where) {
            List<Panel> to = new ArrayList<>(panels);
            for (Place p : Place.values()) {
                if (where.test(p)) {
                    to.set(p.ordinal(), change.apply(at(p)));
                }
            }
            return new Skin(List.copyOf(to));
        }

        /** Each panel that is still as {@code from} has it made what {@code to} has there. */
        Skin repainted(Skin from, Skin to) {
            return new Skin(Arrays.stream(Place.values()).map(p -> at(p).equals(from.at(p)) ? to.at(p) : at(p)).toList());
        }

        /** The same materials, with nothing open. */
        Skin closed() {
            return with(p -> p.open(false), p -> true);
        }

        /** With left and right changed over, for a frame that sees them so. */
        Skin mirrored(boolean yes) {
            return yes ? new Skin(Arrays.stream(Place.values()).map(p -> at(p.mirrored())).toList()) : this;
        }
    }

    public Skin side(boolean one) {
        return one ? this.one : other;
    }

    Cover with(boolean one, Skin skin) {
        return one ? new Cover(skin, other) : new Cover(this.one, skin);
    }

    /** With every panel changed, also those that don't show. */
    Cover painted(UnaryOperator<Panel> change) {
        return new Cover(one.with(change, p -> true), other.with(change, p -> true));
    }

    /** A click's change undone, or done again: each panel that is still as {@code from} has it made what {@code to} has there; what was painted since stays. */
    public Cover repainted(Cover from, Cover to) {
        return new Cover(one.repainted(from.one, to.one), other.repainted(from.other, to.other));
    }

    // ---- saved -------------------------------------------------------------------------------------------------------

    private static final int OPEN = 64;

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        List<Block> blocks = new ArrayList<>();
        t.putByteArray("One", save(one, blocks));
        t.putByteArray("Other", save(other, blocks));
        ListTag all = new ListTag();
        blocks.forEach(b -> all.add(StringTag.valueOf(BuiltInRegistries.BLOCK.getKey(b).toString())));
        t.put("Blocks", all);
        return t;
    }

    private static byte[] save(Skin skin, List<Block> blocks) {
        byte[] out = new byte[skin.panels.size()];
        for (int k = 0; k < out.length; k++) {
            Panel p = skin.panels.get(k);
            if (p.material != null && !blocks.contains(p.material)) {
                blocks.add(p.material);
            }
            out[k] = (byte) (blocks.indexOf(p.material) + 1 + (p.open ? OPEN : 0)); // canvas is in no list: 0
        }
        return out;
    }

    /** Null: not one of ours. */
    static @Nullable Cover load(CompoundTag t) {
        List<Block> blocks = new ArrayList<>();
        for (Tag id : t.getList("Blocks", Tag.TAG_STRING)) {
            Block b = ResourceLocation.tryParse(id.getAsString()) instanceof ResourceLocation at ? BuiltInRegistries.BLOCK.get(at) : Blocks.AIR;
            blocks.add(b == Blocks.AIR ? null : b); // one that is gone: canvas
        }
        Skin one = load(t.getByteArray("One"), blocks), other = load(t.getByteArray("Other"), blocks);
        return one == null || other == null ? null : new Cover(one, other);
    }

    private static @Nullable Skin load(byte[] in, List<Block> blocks) {
        if (in.length != Place.values().length) {
            return null;
        }
        List<Panel> out = new ArrayList<>();
        for (byte b : in) {
            int n = (b & ~OPEN) - 1;
            if (n < -1 || n >= blocks.size()) {
                return null;
            }
            out.add(new Panel(n < 0 ? null : blocks.get(n), (b & OPEN) != 0));
        }
        return new Skin(List.copyOf(out));
    }
}
