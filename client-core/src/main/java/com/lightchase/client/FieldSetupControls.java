package com.lightchase.client;

import com.lightchase.client.field.FieldSlot;
import com.lightchase.client.field.HoldBar;

/** The three on-screen holds. One finger can commit at most one action per press. */
final class FieldSetupControls {
    enum Action {
        START_BOUNDARY("START BOUNDARY"),
        FINISH_BOUNDARY("END DRAWING"),
        REDRAW_BOUNDARY("DRAW AGAIN"),
        START_WALL("ADD A WALL"),
        FINISH_WALL("END WALL"),
        KEEP_WALL("KEEP WALL"),
        DISCARD_WALL("DISCARD WALL"),
        DELETE_WALL("DELETE WALL"),
        DESELECT_WALL("DESELECT"),
        FINISH_WALLS("END WALL PASS"),
        CONFIRM_BOUNDARY("CONFIRM BOUNDARY"),
        CONFIRM_WALLS("CONFIRM WALLS"),
        REDRAW_MAP("REDRAW MAP");

        final String label;

        Action(String label) {
            this.label = label;
        }
    }

    static final int COUNT = 3;
    private final Action[] actions = new Action[COUNT];
    private final FieldSlot[] slots = {new FieldSlot(""), new FieldSlot(""), new FieldSlot("")};
    private final HoldBar[] bars = {new HoldBar(900), new HoldBar(900), new HoldBar(900)};
    private boolean pointerDown;
    private int pressed = -1;

    FieldSetupControls() {
        for (FieldSlot slot : slots) slot.enabled = false;
    }

    void set(Action left, Action middle, Action right) {
        set(0, left);
        set(1, middle);
        set(2, right);
    }

    private void set(int index, Action next) {
        if (actions[index] == next) return;
        actions[index] = next;
        slots[index].want(next == null ? "" : next.label);
        slots[index].enabled = next != null;
        bars[index].reset();
        if (pressed == index) pressed = -1;
    }

    FieldSlot slot(int index) {
        return slots[index];
    }

    float progress(int index) {
        return bars[index].progress01();
    }

    Action update(boolean down, int hit, float dt) {
        long step = Math.round(Math.max(0f, Math.min(dt, 0.05f)) * 1000);
        for (FieldSlot slot : slots) slot.tick(dt);
        if (down && !pointerDown && hit >= 0 && actions[hit] != null
                && actions[hit].label.equals(slots[hit].label())) {
            pressed = hit;
            bars[hit].reset();
        }
        pointerDown = down;
        if (!down || pressed != hit) pressed = -1;
        for (int i = 0; i < COUNT; i++) {
            if (i != pressed) {
                bars[i].release();
                bars[i].settle(step);
            }
        }
        if (pressed < 0) return null;
        HoldBar bar = bars[pressed];
        bar.press(step);
        if (!bar.consumeFired()) return null;
        Action action = actions[pressed];
        pressed = -1;
        return action;
    }

    void cancel(boolean down) {
        pointerDown = down;
        pressed = -1;
        for (HoldBar bar : bars) bar.reset();
    }

    void cancel() {
        cancel(pointerDown);
    }
}
