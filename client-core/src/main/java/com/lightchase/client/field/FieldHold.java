package com.lightchase.client.field;

import com.lightchase.contracts.field.FieldBlock;
import com.lightchase.contracts.field.FieldInteraction;
import com.lightchase.contracts.field.FieldTarget;

/**
 * What the single hold button of a field match should say and how full it is.
 *
 * <p>It reads only what the server sent: the active target while accumulating, the candidate when
 * one is available, and the block reason otherwise. It never decides that a delivery succeeded -
 * that arrives as a new snapshot.
 */
public final class FieldHold {

    private FieldHold() {
    }

    /** The word on the button, or an empty string when there is nothing to hold. */
    public static String label(FieldInteraction interaction) {
        if (interaction == null) {
            return "";
        }
        FieldTarget target = interaction.active() != null ? interaction.active() : interaction.candidate();
        if (target != null) {
            return word(target);
        }
        FieldBlock block = interaction.blockedReason();
        return block == null || block == FieldBlock.NONE ? "" : block.name();
    }

    /** 0..1 of the hold, straight from the server's tick counters. */
    public static double progress01(FieldInteraction interaction) {
        if (interaction == null || interaction.requiredTicks() <= 0) {
            return 0;
        }
        double v = interaction.progressTicks() / (double) interaction.requiredTicks();
        return Math.max(0, Math.min(1, v));
    }

    /**
     * True when the button can start something. A flag that requires the finger to be lifted first
     * disables the button even though a target is still shown, which is the only way a player learns
     * they must let go before the next action.
     */
    public static boolean pressable(FieldInteraction interaction) {
        if (interaction == null || interaction.requiresRelease()) {
            return false;
        }
        return interaction.candidate() != null || interaction.active() != null;
    }

    private static String word(FieldTarget target) {
        switch (target.type()) {
            case PICKUP:
                return "PICK UP";
            case DELIVER:
                return "DELIVER";
            case ESCAPE:
                return "ESCAPE";
            default:
                return target.type().name();
        }
    }
}
