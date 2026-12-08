package com.lightchase.client.field;

/**
 * Who is allowed to draw what, and which confirmations are still outstanding.
 *
 * <p>The round is built out of two drawing passes that belong to different players: one walks the
 * boundary, the other walks the walls. Both passes end with a confirmation from the player who did
 * not draw, so neither can hand the other a floor they never looked at. Writing the whole thing as a
 * small value machine keeps that rule in one place instead of spread over button handlers.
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

    /** The boundary belongs to the player the server picked; the walls belong to the other one. */
    public static boolean drawsBoundary(String drawerId, String me) {
        return drawerId != null && drawerId.equals(me);
    }

    public static boolean drawsWalls(String drawerId, String me) {
        return drawerId != null && !drawerId.equals(me);
    }

    /** True while this player is the one walking, so the page can show the trail controls. */
    public static boolean isDrawing(Stage stage, String drawerId, String me) {
        switch (stage) {
            case BOUNDARY_DRAWING:
                return drawsBoundary(drawerId, me);
            case WALL_DRAWING:
                return drawsWalls(drawerId, me);
            default:
                return false;
        }
    }

    /** True while this player may press the hold button for the current pass. */
    public static boolean mayConfirm(Stage stage, String drawerId, String me) {
        switch (stage) {
            case BOUNDARY_REVIEW:
                return drawsBoundary(drawerId, me);
            case BOUNDARY_CONFIRMING:
                return drawsWalls(drawerId, me);
            case WALL_REVIEW:
                return drawsWalls(drawerId, me);
            case WALL_CONFIRMING:
                return drawsBoundary(drawerId, me);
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
        switch (stage) {
            case NONE:
                return "WAITING TO START";
            case BOUNDARY_DRAWING:
                return drawsBoundary(drawerId, me)
                        ? "WALK THE BOUNDARY, THEN COME BACK TO THE START"
                        : "THE OVERLAP PLAYER IS WALKING THE BOUNDARY";
            case BOUNDARY_REVIEW:
                return drawsBoundary(drawerId, me)
                        ? "CONFIRM THE BOUNDARY OR DRAW IT AGAIN"
                        : "BOUNDARY DRAWN, WAITING FOR ITS OWNER";
            case BOUNDARY_CONFIRMING:
                return drawsWalls(drawerId, me)
                        ? "CONFIRM THE BOUNDARY" : "WAITING FOR THE OTHER PLAYER";
            case WALL_DRAWING:
                return drawsWalls(drawerId, me)
                        ? "ADD A WALL, OR END THE WALL PASS"
                        : "THE OTHER PLAYER IS DRAWING WALLS";
            case WALL_REVIEW:
                return drawsWalls(drawerId, me)
                        ? "KEEP THIS WALL OR THROW IT AWAY" : "WALL DRAWN, WAITING FOR ITS OWNER";
            case WALL_CONFIRMING:
                return drawsBoundary(drawerId, me)
                        ? "CONFIRM THE WALLS" : "WAITING FOR THE OTHER PLAYER";
            case READY:
                return "FLOOR ACCEPTED";
            default:
                return "";
        }
    }
}
