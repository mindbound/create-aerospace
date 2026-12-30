package io.github.mindbound.createaerospace.airframe;

import net.minecraft.core.BlockPos;

/**
 * A frame as its body's hull is laid: all its skin, half of each bay to the next ones or an end.
 *
 * @param at where it stands, counted as all of its body's are: from the first one, most often
 */
public record Station(BlockPos at, Look look) {}
