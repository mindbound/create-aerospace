package io.github.mindbound.createaerospace.aeropanel;

import java.util.Objects;

/**
 * Everything an aero panel's block entity keeps of its shape: the design (written by fixed test shapes now and by
 * the wing diagram later) and the hand edits as offsets on top of it. Hand edits change only the offsets and the
 * diagram only the design, so each survives the other. What the panel shows is the sum ({@link #shape}). Immutable.
 */
public final class AeroPanelData {

    /** A flat 2-pixel plate with no hand edits. */
    public static final AeroPanelData DEFAULT = new AeroPanelData(AeroPanelLayer.heightsOf(AeroPanelShape.DEFAULT), AeroPanelLayer.ZERO);

    private final AeroPanelLayer design;
    private final AeroPanelLayer offset;
    private final AeroPanelShape shape;

    public AeroPanelData(AeroPanelLayer design, AeroPanelLayer offset) {
        this.design = Objects.requireNonNull(design);
        this.offset = Objects.requireNonNull(offset);
        this.shape = AeroPanelShape.resolve(design, offset);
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

    public AeroPanelData withDesign(AeroPanelLayer design) {
        return new AeroPanelData(design, offset);
    }

    public AeroPanelData withOffset(AeroPanelLayer offset) {
        return new AeroPanelData(design, offset);
    }

    public boolean hasHandEdits() {
        return !offset.isZero();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AeroPanelData other && design.equals(other.design) && offset.equals(other.offset);
    }

    @Override
    public int hashCode() {
        return 31 * design.hashCode() + offset.hashCode();
    }

    @Override
    public String toString() {
        return "AeroPanelData[design " + design + ", offset " + offset + "]";
    }
}
