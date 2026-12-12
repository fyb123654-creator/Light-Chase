package com.lightchase.client;

import com.badlogic.gdx.math.Rectangle;
import com.lightchase.client.field.HoldBar;

import java.util.Objects;

/** Hit regions and visual state for the survey board. Coordinates are in the ExtendViewport. */
final class FieldSetupControls {
    enum Action {
        START("Start"), REDRAW("Redraw"), FINISH("Finish"), CANCEL("Cancel"),
        ADD_WALL("Add wall"), SAVE_WALL("Save wall"), DISCARD("Discard"),
        BOUNDARY("Boundary"), WALLS("Walls"), DELETE("Delete"),
        CONFIRM("Confirm"), UNREADY("Cancel");

        final String label;

        Action(String label) {
            this.label = label;
        }

        boolean tap() {
            return this == CONFIRM || this == UNREADY || this == WALLS || this == BOUNDARY;
        }
    }

    /** A replacement may change its mind halfway through. Only swap at zero opacity. */
    static final class Fade<T> {
        private T shown;
        private float amount;

        T shown() { return shown; }
        float alpha() { return UiAnim.smooth(amount); }

        void tick(T wanted, float dt) {
            if (!Objects.equals(wanted, shown)) {
                amount = Math.max(0f, amount - dt / 0.14f);
                if (amount == 0f) shown = wanted;
            } else if (shown != null) {
                amount = Math.min(1f, amount + dt / 0.22f);
            }
        }
    }

    static final class Key {
        final Rectangle bounds = new Rectangle();
        final Fade<Action> face = new Fade<>();
        private Action target;
        float press;
        float fill;
        float enabled;
        private boolean available;

        void show(Action action, boolean usable) {
            target = action;
            available = usable;
        }

        boolean covers(float x, float y) {
            return (target != null || face.shown() != null) && bounds.contains(x, y);
        }

        boolean live() {
            return available && target != null && target == face.shown() && face.alpha() >= 0.2f;
        }

        void tick(float dt, boolean pressed, float progress) {
            face.tick(target, dt);
            press = move(press, pressed, dt / (pressed ? 0.10f : 0.19f));
            if (target == face.shown()) enabled = move(enabled, available, dt / 0.18f);
            // The visual meter winds down even if the logical hold fired or was cancelled.
            fill += Math.max(-dt / 0.23f, Math.min(dt / 0.09f, progress - fill));
        }
    }

    static float move(float amount, boolean on, float step) {
        return UiAnim.clamp01(amount + (on ? step : -step));
    }

    final Key left = new Key();
    final Key right = new Key();
    final Key confirm = new Key();
    final Rectangle leave = new Rectangle();
    private final HoldBar hold = new HoldBar(900);
    private Key captured;
    private Action atPress;
    private boolean down;
    private float flash;

    private float confirmSlide;

    void slideConfirm(float offset) {
        confirmSlide = offset;
    }

    void layout(float width, float height) {
        left.bounds.set(40, height - 184, 240, 90);
        right.bounds.set(width - 280, height - 184, 240, 90);
        confirm.bounds.set(width - 278 + confirmSlide, 32, 238, 82);
        leave.set(width - 228, height - 74, 188, 64);
    }

    Key hit(float x, float y) {
        if (left.covers(x, y)) return left;
        if (right.covers(x, y)) return right;
        if (confirm.covers(x, y)) return confirm;
        return null;
    }

    void cancel(boolean pointerDown) {
        down = pointerDown;
        captured = null;
        hold.reset();
    }

    /** Capture on touch-down, including a tap completed entirely between two rendered frames. */
    Action begin(float x, float y) {
        if (down) return null;
        down = true;
        Key key = hit(x, y);
        if (key == null || !key.live()) return null;
        captured = key;
        atPress = key.target;
        if (atPress.tap()) {
            flash = 0.10f;
            return atPress;
        }
        return null;
    }

    Action update(float x, float y, boolean touching, boolean multiple, float dt) {
        Action action = null;
        if (multiple || !touching) {
            cancel(touching || multiple);
        } else if (!down) {
            action = begin(x, y);
        }
        if (captured != null && (hit(x, y) != captured || !captured.live()
                || captured.target != atPress)) cancel(true);

        if (captured != null && !atPress.tap()) {
            hold.press(Math.round(dt * 1000f));
            if (hold.consumeFired()) {
                action = atPress;
                flash = 0.10f;
                cancel(true);   // do not arm the action replacing this one until lift
            }
        }
        tick(left, dt);
        tick(right, dt);
        tick(confirm, dt);
        flash = Math.max(0f, flash - dt);
        return action;
    }

    private void tick(Key key, float dt) {
        boolean fired = flash > 0f && key.face.shown() == atPress;
        key.tick(dt, key == captured || fired, fired && !atPress.tap() ? 1f
                : key == captured ? hold.progress01() : 0f);
    }
}
