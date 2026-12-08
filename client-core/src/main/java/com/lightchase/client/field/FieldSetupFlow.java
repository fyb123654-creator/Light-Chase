package com.lightchase.client.field;

/**
 * What the field setup screen should be doing, decided from two facts the room already carries.
 *
 * <p>Only the host draws the floor; everybody else waits for it. Writing that down as a value
 * instead of an {@code if} in the page means the waiting guest cannot accidentally be given the
 * editor, and a test can say so.
 */
public final class FieldSetupFlow {

    public enum Stage {
        /** The host draws the boundary, walls and doors. */
        DRAW_FLOOR,
        /** A guest with no floor yet: nothing to do but watch the host work. */
        WAITING_FOR_HOST,
        /** The floor is accepted, so the round can be started. */
        READY
    }

    private FieldSetupFlow() {
    }

    /**
     * @param host            true when this player owns the floor for this round
     * @param floorSubmitted  true when the room already carries an accepted floor
     */
    public static Stage stage(boolean host, boolean floorSubmitted) {
        if (floorSubmitted) {
            return Stage.READY;
        }
        return host ? Stage.DRAW_FLOOR : Stage.WAITING_FOR_HOST;
    }

    /** One line for the footer, in the same voice as the rest of the game. */
    public static String status(Stage stage) {
        switch (stage) {
            case DRAW_FLOOR:
                return "DRAW THE FLOOR, THEN SUBMIT";
            case WAITING_FOR_HOST:
                return "WAITING FOR THE HOST TO SUBMIT THE FLOOR";
            case READY:
                return "FLOOR ACCEPTED";
            default:
                return "";
        }
    }

    /** True when the host may hand the floor to the server. */
    public static boolean canSubmit(Stage stage, String firstProblem) {
        return stage == Stage.DRAW_FLOOR && firstProblem == null;
    }
}
