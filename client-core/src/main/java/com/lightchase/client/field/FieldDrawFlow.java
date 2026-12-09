package com.lightchase.client.field;

/**
 * Who is allowed to draw what, and which confirmations are still outstanding.
 *
 * <p>The round is built out of two drawing passes - the floor boundary and the walls inside it -
 * and both belong to the same player, the one the server named as the drawer. That is a deliberate
 * practical choice: the two phones have independent ARCore origins, so geometry walked on one phone
 * cannot be placed on a floor walked by the other. The other player is not idle: they watch the live
 * preview and confirm each pass before it becomes the floor, so nobody plays on a map they never
 * saw.
 *
 * <p>Writing the whole thing as a small value machine keeps that rule in one place instead of spread
 * over button handlers.
 */
public final class FieldDrawFlow {

    public enum Stage {
        NONE,
        BOUNDARY_DRAWING,
        BOUNDARY_REVIEW,
        BOUNDARY_CONFIRMING,
        WALL_DRAWING,
        WALL_REVIEW,
        WALL_CONFIRMING,
        READY
    }

    /** What the server tells us happened. */
    public enum Event {
        START,
        /** The walker finished the pass and let go of the trail, so it can be reviewed. */
        DRAWING_FINISHED,
        DRAWER_CONFIRMED,
        OTHER_CONFIRMED,
        RESTART,
        WALL_ADDED
    }

    private FieldDrawFlow() {
    }

    /** The player the server picked walks both passes. */
    public static boolean isDrawer(String drawerId, String me) {
        return drawerId != null && drawerId.equals(me);
    }

    /** True while this player is the one walking, so the page can show the trail controls. */
    public static boolean isDrawing(Stage stage, String drawerId, String me) {
        switch (stage) {
            case BOUNDARY_DRAWING:
            case WALL_DRAWING:
                return isDrawer(drawerId, me);
            default:
                return false;
        }
    }

    /** True while this player may press the hold button for the current pass. */
    public static boolean mayConfirm(Stage stage, String drawerId, String me) {
        switch (stage) {
            case BOUNDARY_REVIEW:
            case WALL_REVIEW:
                return isDrawer(drawerId, me);
            case BOUNDARY_CONFIRMING:
            case WALL_CONFIRMING:
                return drawerId != null && !isDrawer(drawerId, me);
            default:
                return false;
        }
    }

    /** The stage after an event; anything not listed here is refused and the stage stands. */
    public static Stage next(Stage stage, Event event) {
        if (stage == null || event == null) {
            return stage == null ? Stage.NONE : stage;
        }
        switch (event) {
            case START:
                return Stage.BOUNDARY_DRAWING;
            case DRAWING_FINISHED:
                switch (stage) {
                    case BOUNDARY_DRAWING:
                        return Stage.BOUNDARY_REVIEW;
                    case WALL_DRAWING:
                        return Stage.WALL_REVIEW;
                    default:
                        return stage;
                }
            case DRAWER_CONFIRMED:
                switch (stage) {
                    case BOUNDARY_REVIEW:
                        return Stage.BOUNDARY_CONFIRMING;
                    case WALL_REVIEW:
                        return Stage.WALL_CONFIRMING;
                    default:
                        return stage;
                }
            case OTHER_CONFIRMED:
                switch (stage) {
                    case BOUNDARY_CONFIRMING:
                        return Stage.WALL_DRAWING;
                    case WALL_CONFIRMING:
                        return Stage.READY;
                    default:
                        return stage;
                }
            case RESTART:
                switch (stage) {
                    case BOUNDARY_REVIEW:
                    case BOUNDARY_CONFIRMING:
                        return Stage.BOUNDARY_DRAWING;
                    case WALL_REVIEW:
                    case WALL_CONFIRMING:
                        return Stage.WALL_DRAWING;
                    default:
                        return stage;
                }
            case WALL_ADDED:
                return stage == Stage.WALL_DRAWING ? Stage.WALL_REVIEW : stage;
            default:
                return stage;
        }
    }

    /** One line for the footer, saying what is being waited on. */
    public static String status(Stage stage, String drawerId, String me) {
        boolean drawer = isDrawer(drawerId, me);
        switch (stage) {
            case NONE:
                return "WAITING TO START";
            case BOUNDARY_DRAWING:
                return drawer
                        ? "WALK THE BOUNDARY, THEN COME BACK TO THE START"
                        : "THE OTHER PLAYER IS WALKING THE BOUNDARY";
            case BOUNDARY_REVIEW:
                return drawer
                        ? "CONFIRM THE BOUNDARY OR DRAW IT AGAIN"
                        : "BOUNDARY DRAWN, WAITING FOR ITS OWNER";
            case BOUNDARY_CONFIRMING:
                return drawer
                        ? "WAITING FOR THE OTHER PLAYER"
                        : "CONFIRM THE BOUNDARY";
            case WALL_DRAWING:
                return drawer
                        ? "ADD A WALL, OR END THE WALL PASS"
                        : "THE OTHER PLAYER IS DRAWING WALLS";
            case WALL_REVIEW:
                return drawer
                        ? "KEEP THIS WALL OR THROW IT AWAY"
                        : "WALL DRAWN, WAITING FOR ITS OWNER";
            case WALL_CONFIRMING:
                return drawer
                        ? "WAITING FOR THE OTHER PLAYER"
                        : "CONFIRM THE WALLS";
            case READY:
                return "FLOOR ACCEPTED";
            default:
                return "";
        }
    }
}
