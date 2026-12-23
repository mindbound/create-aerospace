package io.github.mindbound.createaerospace.aeropanel;

import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Everything an aero panel's block entity keeps of its shape: the design (written by fixed test shapes now and by
 * the wing diagram later) and the hand edits as offsets on top of it. Hand edits change only the offsets and the
 * diagram only the design, so each survives the other. What the panel shows is the sum ({@link #shape}). And, if it is
 * part of a flap, its {@link AeroPanelHinge}. Immutable.
 */
public final class AeroPanelData {

    /** A flat 2-pixel plate with no hand edits. */
    public static final AeroPanelData DEFAULT = new AeroPanelData(AeroPanelLayer.heightsOf(AeroPanelShape.DEFAULT), AeroPanelLayer.ZERO);

    private final AeroPanelLayer design;
    private final AeroPanelLayer offset;
    private final AeroPanelShape shape;
    private final @Nullable AeroPanelHinge hinge;

    public AeroPanelData(AeroPanelLayer design, AeroPanelLayer offset) {
        this(design, offset, AeroPanelShape.resolve(design, offset), null);
    }

    private AeroPanelData(AeroPanelLayer design, AeroPanelLayer offset, AeroPanelShape shape, @Nullable AeroPanelHinge hinge) {
        this.design = Objects.requireNonNull(design);
        this.offset = Objects.requireNonNull(offset);
        this.shape = shape;
        this.hinge = hinge;
    }

    /** A fixed shape as the design, with no hand edits. */
    public static AeroPanelData ofDesign(AeroPanelShape shape) {
        return new AeroPanelData(AeroPanelLayer.heightsOf(shape), AeroPanelLayer.ZERO);
    }

    public AeroPanelLayer design() {
        return design;
    }

    public AeroPanelLayer offset() {
        return offset;
    }

    /** What the panel shows: design plus offsets, within the limits. */
    public AeroPanelShape shape() {
        return shape;
    }

    /** Its part in a flap, or null. */
    public @Nullable AeroPanelHinge hinge() {
        return hinge;
    }

    public AeroPanelData withDesign(AeroPanelLayer design) {
        return withLayers(design, offset);
    }

    public AeroPanelData withOffset(AeroPanelLayer offset) {
        return withLayers(design, offset);
    }

    public AeroPanelData withLayers(AeroPanelLayer design, AeroPanelLayer offset) {
        return new AeroPanelData(design, offset, AeroPanelShape.resolve(design, offset), hinge);
    }

    public AeroPanelData withHinge(@Nullable AeroPanelHinge hinge) {
        return new AeroPanelData(design, offset, shape, hinge);
    }

    /** Whether the other is the same to the air: all but the hinge. */
    public boolean isShapedAs(AeroPanelData other) {
        return this == other || design.equals(other.design) && offset.equals(other.offset);
    }

    public boolean hasHandEdits() {
        return !offset.isZero();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AeroPanelData other && isShapedAs(other) && Objects.equals(hinge, other.hinge);
    }

    @Override
    public int hashCode() {
        return 31 * design.hashCode() + offset.hashCode();
    }

    @Override
    public String toString() {
        return "AeroPanelData[design " + design + ", offset " + offset + ", hinge " + hinge + "]";
    }
}
