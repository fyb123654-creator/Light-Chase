package com.lightchase.client;

import com.lightchase.contracts.v2.InteractionType;
import com.lightchase.contracts.v2.EffectType;
import com.lightchase.contracts.v2.EffectView;
import com.lightchase.contracts.v2.InteractionBlock;
import com.lightchase.contracts.v2.InteractionView;
import com.lightchase.contracts.v2.ItemType;

/**
 * Geometry and words for the v2 match controls that are not part of the two sticks: the hold
 * button, the thief drop button, the quit button and the labels derived from the server's
 * interaction block. Pure functions so the UI cannot draw one thing and test another.
 */
final class V2MatchControls {

    static final float ACTION_RADIUS = 58f;
    static final float DROP_RADIUS = 44f;
    static final float ACTION_Y = 152f;
    static final float DROP_GAP = 150f;
    static final float QUIT_W = 120f;
    static final float QUIT_H = 44f;
    static final float QUIT_TOP = 40f;

    private V2MatchControls() {
    }

    static float actionCx(float worldWidth) {
        return worldWidth * 0.5f;
    }

    static float actionCy() {
        return ACTION_Y;
    }

    static float dropCx(float worldWidth) {
        return actionCx(worldWidth) - DROP_GAP;
    }

    static float quitX(float worldWidth) {
        return worldWidth - UiTheme.MARGIN - QUIT_W;
    }

    static boolean inAction(float px, float py, float worldWidth) {
        return distance(px, py, actionCx(worldWidth), actionCy()) <= ACTION_RADIUS;
    }

    static boolean inDrop(float px, float py, float worldWidth) {
        return distance(px, py, dropCx(worldWidth), actionCy()) <= DROP_RADIUS;
    }

    static boolean inQuit(float px, float py, float worldWidth) {
        float top = UiTheme.H - QUIT_TOP - QUIT_H;
        return px >= quitX(worldWidth) && px <= quitX(worldWidth) + QUIT_W
                && py >= top && py <= top + QUIT_H;
    }

    /** Button caption from the server's candidate and blocked reason. */
    static String interactionLabel(InteractionView view, String itemWord) {
        if (view == null) {
            return "";
        }
        if (view.active() != null) {
            return targetLabel(view.active().type(), view.active().targetId(), itemWord);
        }
        if (view.candidate() != null) {
            return targetLabel(view.candidate().type(), view.candidate().targetId(), itemWord);
        }
        return blockedWord(view.blockedReason());
    }

    static String targetLabel(InteractionType type, String targetId, String itemWord) {
        if (type == null) {
            return "";
        }
        switch (type) {
            case PICKUP:
                return "PICK UP " + targetId;
            case DELIVER:
                return "DELIVER " + targetId;
            case ESCAPE:
                return "ESCAPE";
            case PICKUP_ITEM:
                return "TAKE " + (itemWord == null || itemWord.isEmpty() ? targetId : itemWord);
            case PICKUP_CARD:
                return "TAKE CARD";
            case UNLOCK_PORTAL:
                return "UNLOCK " + targetId;
            case ENTER_PORTAL:
                return "ENTER " + targetId;
            default:
                return "";
        }
    }

    static String blockedWord(InteractionBlock block) {
        if (block == null) {
            return "";
        }
        switch (block) {
            case NONE:
                return "";
            case INVISIBLE:
                return "INVISIBLE";
            case MOVING:
                return "STAND STILL";
            case NO_TARGET:
                return "NO TARGET";
            case RELEASE_REQUIRED:
                return "RELEASE";
            case IN_TRANSIT:
                return "IN TRANSIT";
            case INVENTORY_FULL:
                return "SLOTS FULL";
            case CARD_SLOT_FULL:
                return "CARD FULL";
            case CARD_REQUIRED:
                return "CARD REQUIRED";
            case WRONG_CARD:
                return "WRONG CARD";
            case ROLE_FORBIDDEN:
                return "NOT FOR YOU";
            case TARGET_GONE:
                return "TARGET GONE";
            default:
                return "";
        }
    }

    static String itemWord(ItemType type) {
        if (type == null) {
            return "";
        }
        switch (type) {
            case SHIELD:
                return "SHIELD";
            case SPEED_BOOST:
                return "SPEED";
            case LIGHT_BOOST:
                return "LIGHT";
            default:
                return type.name();
        }
    }

    static String itemInitial(ItemType type) {
        if (type == null) {
            return "";
        }
        switch (type) {
            case SHIELD:
                return "S";
            case SPEED_BOOST:
                return "SP";
            case LIGHT_BOOST:
                return "L";
            default:
                return "?";
        }
    }

    /** "SHIELD 4S" style caption; empty once the effect has expired. */
    static String effectLabel(EffectView effect, long tick, int tickRate) {
        if (effect == null || tickRate <= 0) {
            return "";
        }
        long remaining = effect.untilTick() - tick;
        if (remaining <= 0) {
            return "";
        }
        long seconds = (remaining + tickRate - 1L) / tickRate;
        String name;
        switch (effect.type()) {
            case SHIELD:
                name = "SHIELD";
                break;
            case SPEED_BOOST:
                name = "SPEED";
                break;
            case LIGHT_BOOST:
                name = "LIGHT";
                break;
            default:
                name = effect.type() == null ? "" : effect.type().name();
                break;
        }
        return name.isEmpty() ? "" : name + " " + seconds + "S";
    }

    private static double distance(float ax, float ay, float bx, float by) {
        return Math.hypot(ax - bx, ay - by);
    }
}
