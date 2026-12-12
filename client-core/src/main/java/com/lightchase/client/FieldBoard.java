package com.lightchase.client;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Rectangle;
import com.lightchase.client.FieldSetupControls.Action;
import com.lightchase.client.FieldSetupControls.Fade;
import com.lightchase.client.FieldSetupControls.Key;
import com.lightchase.client.field.FieldCanvas;
import com.lightchase.contracts.field.PointMm;

import static com.lightchase.client.FieldSetupControls.move;

/** Full-bleed survey sheet. Geometry and type share the same bottom-up viewport coordinates. */
final class FieldBoard {
    static final Color NIGHT = new Color(.044f, .079f, .132f, 1);
    static final Color PAPER = new Color(.94f, .97f, 1, 1);
    static final Color AMBER = new Color(1, .716f, .265f, 1);
    static final Color CYAN = new Color(.24f, .835f, .971f, 1);
    static final Color GREEN = new Color(.42f, .94f, .659f, 1);
    private static final Color RED = new Color(1, .45f, .405f, 1);
    private static final Color STEEL = new Color(.65f, .76f, .86f, 1);
    private static final Color SEA = new Color(.079f, .162f, .235f, 1);
    private static final String[] STEPS = {"Boundary", "Walls", "Ready"};
    final FieldSetupControls controls = new FieldSetupControls();
    final FieldInk ink = new FieldInk();
    private final Color paint = new Color();
    private final Fade<String> title = new Fade<>();
    private final Fade<String> detail = new Fade<>();
    private final Fade<String> tally = new Fade<>();
    private final Fade<String> invitation = new Fade<>();
    private final float[] active = new float[3];
    private float arrival, intro, leave, time, shift, votes;
    private double level;

    void tick(float dt, int stage, boolean online, boolean empty, int count, String name,
              String message, double scale, PointMm pen, boolean closeable) {
        arrival = move(arrival, true, dt / .38f);
        intro = move(intro, empty, dt / .32f);
        leave = move(leave, online, dt / .24f);
        time += dt;
        shift = move(shift, controls.confirm.face.shown() != null, dt / .27f);
        controls.slideConfirm(270 * (1 - UiAnim.smooth(shift)));
        votes += Math.max(-dt * 5, Math.min(dt * 5, count - votes));
        for (int i = 0; i < 3; i++) active[i] = move(active[i], stage == i, dt / .28f);
        title.tick(name, dt);
        detail.tick(message, dt);
        tally.tick(count + " / 2", dt);
        invitation.tick("Live preview".equals(name) ? "Waiting for the first point"
                : "Finding the floor".equals(name) ? "Point the camera at the floor"
                : "Hold Start to trace the room", dt);
        level = Math.log(65 / (1000 * scale)) / Math.log(2);
        ink.tick(dt, pen, closeable);
    }

    private Color tint(Color base, float a) {
        return paint.set(base).mul(1, 1, 1, a);
    }

    void draw(ShapeRenderer s, FieldCanvas c) {
        float w = c.viewWidth(), h = c.viewHeight(), a = UiAnim.smooth(arrival);
        s.rect(0, 0, w, h, NIGHT, NIGHT, SEA, SEA);
        int low = (int) Math.floor(level);
        float blend = UiAnim.smooth((float) (level - low));
        grid(s, c, Math.scalb(1000d, low), a * (1 - blend));
        grid(s, c, Math.scalb(1000d, low + 1), a * blend);
        ink.draw(s, c);
        if (intro > 0) model(s, w / 2, h / 2 + 36, UiAnim.smooth(intro));
        Color clear = tint(NIGHT, 0);
        s.rect(0, 0, w, 165, NIGHT, NIGHT, clear, clear);
        s.rect(0, h - 146, w, 146, clear, clear, NIGHT, NIGHT);
        s.setColor(tint(STEEL, .25f * a));
        s.rect(40, h - 80, w - 80, 1.5f);
        s.rect(40, 127, w - 80, 1.5f);
        // Stacked survey sheets form the field mark.
        for (int i = 0; i < 3; i++) {
            float y = h - 48 + i * 8;
            s.setColor(tint(AMBER, a * (.45f + i * .275f)));
            s.rectLine(42, y, 60, y - 8, 4);
            s.rectLine(60, y - 8, 78, y, 4);
            if (i == 2) {
                s.rectLine(42, y, 60, y + 8, 4);
                s.rectLine(60, y + 8, 78, y, 4);
            }
        }
        for (int i = 0; i < 3; i++) {
            float x = w / 2 - 243 + 190 * i;
            float y = h - 41;
            float k = UiAnim.smooth(active[i]);
            ShapeKit.ring(s, x, y, 17, 2, tint(STEEL, a * .5f));
            s.setColor(tint(stepColor(i), a * k));
            s.circle(x, y, 18, 36);
            if (i > 0) {
                s.setColor(tint(STEEL, .38f * a));
                float length = i == 2 ? 65 : 20;
                s.rect(x - 27 - length, y, length, 2);
            }
        }
        if (leave > 0) {
            float x = w - 60, y = h - 41;
            s.setColor(tint(STEEL, leave));
            s.rectLine(x - 10, y, x + 10, y, 3);
            s.rectLine(x + 2, y + 8, x + 10, y, 3);
            s.rectLine(x + 2, y - 8, x + 10, y, 3);
        }
        key(s, controls.left);
        key(s, controls.right);
        key(s, controls.confirm);
        float right = tallyRight(w);
        for (int i = 0; i < 2; i++) {
            float x = right - 130 + 26 * i;
            s.setColor(paint.set(STEEL).lerp(GREEN, UiAnim.smooth(votes - i)).mul(1, 1, 1, a));
            s.circle(x, 89, 7, 18);
            ShapeKit.rounded(s, x - 11, 69, 22, 10, 5, paint);
        }
        s.setColor(tint(UiTheme.BG, 1 - a));
        s.rect(0, 0, w, h);
    }

    private float tallyRight(float width) {
        return width - 44 - 270 * UiAnim.smooth(shift);
    }

    private Color stepColor(int i) {
        return i == 0 ? AMBER : i == 1 ? CYAN : GREEN;
    }

    private void grid(ShapeRenderer s, FieldCanvas c, double step, float alpha) {
        if (alpha <= 0) return;
        float w = c.viewWidth(), h = c.viewHeight();
        long x0 = (long) Math.floor(c.xOf(0) / step), y0 = (long) Math.floor(c.yOf(h) / step);
        int cols = (int) Math.ceil(w / (step * c.scale())) + 2;
        int rows = (int) Math.ceil(h / (step * c.scale())) + 2;
        for (int i = 0; i < cols; i++) {
            long ix = x0 + i;
            float x = c.screenX(ix * step);
            s.setColor(tint(STEEL, alpha * (ix % 5 == 0 ? .19f : .078f)));
            s.rect(x, 0, 1.2f, h);
            if (ix % 5 != 0) continue;
            s.setColor(tint(STEEL, alpha * .45f));
            for (int j = 0; j < rows; j++) {
                if ((y0 + j) % 5 != 0) continue;
                float y = h - c.screenY((y0 + j) * step);
                s.rect(x - 5, y, 11, 1.7f);
                s.rect(x, y - 5, 1.7f, 11);
            }
        }
        for (int j = 0; j < rows; j++) {
            long iy = y0 + j;
            s.setColor(tint(STEEL, alpha * (iy % 5 == 0 ? .19f : .078f)));
            s.rect(0, h - c.screenY(iy * step), w, 1.2f);
        }
    }

    // An exploded axonometric plan. Only the idle state owns this screen-space illustration.
    private static final float[] PLAN = {-158, 0, -18, 72, 157, -8, 70, -53, 10, -26, -45, -54};

    private void model(ShapeRenderer s, float cx, float cy, float a) {
        float lift = 36 + 4 * (float) Math.sin(time * 2);
        for (int i = 0; i < PLAN.length; i += 2) {
            int j = (i + 2) % PLAN.length;
            float x = cx + PLAN[i], y = cy + PLAN[i + 1];
            float u = cx + PLAN[j], v = cy + PLAN[j + 1];
            s.setColor(tint(CYAN, a * .35f));
            s.rectLine(x, y - 17, u, v - 17, 2);
            s.rectLine(x, y, u, v, 2);
            s.setColor(tint(AMBER, a * (u < x ? .19f : .075f)));
            s.triangle(x, y, u, v, u, v + lift);
            s.triangle(x, y, x, y + lift, u, v + lift);
            s.setColor(tint(AMBER, .52f * a));
            s.rectLine(x, y, x, y + lift, 2);
            s.setColor(tint(AMBER, a));
            s.rectLine(x, y + lift, u, v + lift, 4);
            s.rect(x - 5, y + lift - 5, 10, 10);
        }
        s.setColor(tint(PAPER, a));
        s.circle(cx, cy + 2, 5, 18);
        s.triangle(cx, cy + 11, cx - 14, cy + 36, cx + 14, cy + 36);
        s.circle(cx, cy + 42, 16, 32);
        s.setColor(tint(NIGHT, a));
        s.circle(cx, cy + 42, 7, 20);
        for (int i = 0; i < 4; i++) {
            int dx = i % 2 == 0 ? -1 : 1, dy = i < 2 ? -1 : 1;
            float x = cx + 200 * dx, y = cy + 17 + dy * 112;
            s.setColor(tint(STEEL, .65f * a));
            s.rectLine(x, y, x - dx * 22, y, 2);
            s.rectLine(x, y, x, y - dy * 22, 2);
        }
    }

    private Color accent(Action action) {
        return switch (action) {
            case CONFIRM -> GREEN;
            case DELETE, UNREADY -> RED;
            case ADD_WALL, SAVE_WALL, WALLS -> CYAN;
            case DISCARD, CANCEL -> STEEL;
            default -> AMBER;
        };
    }

    private void key(ShapeRenderer s, Key key) {
        Action action = key.face.shown();
        if (action == null) return;
        Rectangle r = key.bounds;
        float a = key.face.alpha(), y = r.y - 5 * key.press;
        float cx = r.x + 43, cy = y + r.height / 2;
        Color base = accent(action);
        ShapeKit.rounded(s, r.x, r.y - 6, r.width, r.height, 16, tint(NIGHT, a));
        paint.set(base).lerp(PAPER, key.press * .28f).lerp(SEA, .58f * (1 - key.enabled));
        paint.a = a;
        ShapeKit.rounded(s, r.x, y, r.width, r.height, 16, paint);
        s.setColor(tint(NIGHT, a));
        if (!action.tap()) {
            s.setColor(tint(NIGHT, a * .18f));
            s.rect(r.x + 17, y + 8, r.width - 34, 4);
            s.setColor(tint(NIGHT, a));
            s.rect(r.x + 17, y + 8, (r.width - 34) * key.fill, 4);
        }
        switch (action) {
            case BOUNDARY -> {
                s.rectLine(cx - 16, cy, cx + 15, cy, 4);
                s.rectLine(cx - 16, cy, cx - 3, cy + 13, 4);
                s.rectLine(cx - 16, cy, cx - 3, cy - 13, 4);
            }
            case WALLS -> {
                // Running bond with negative-space mortar.
                for (int row = 0; row < 3; row++) {
                    float by = cy - 14 + row * 10;
                    if (row == 1) {
                        s.rect(cx - 18, by, 7, 8);
                        s.rect(cx - 9, by, 18, 8);
                        s.rect(cx + 11, by, 7, 8);
                    } else {
                        s.rect(cx - 18, by, 17, 8);
                        s.rect(cx + 1, by, 17, 8);
                    }
                }
            }
            case CANCEL, DISCARD, UNREADY -> {
                s.rectLine(cx - 12, cy - 12, cx + 12, cy + 12, 5);
                s.rectLine(cx - 12, cy + 12, cx + 12, cy - 12, 5);
            }
            case DELETE -> {
                s.rect(cx - 14, cy + 10, 28, 4);
                s.rect(cx - 5, cy + 14, 10, 4);
                s.rect(cx - 11, cy - 14, 22, 21);
            }
            case CONFIRM, FINISH, SAVE_WALL -> {
                s.rectLine(cx - 15, cy, cx - 4, cy - 11, 5);
                s.rectLine(cx - 6, cy - 11, cx + 16, cy + 12, 5);
            }
            case ADD_WALL -> {
                s.rect(cx - 16, cy - 2, 32, 4);
                s.rect(cx - 2, cy - 16, 4, 32);
            }
            default -> {
                ShapeKit.roundedOutline(s, cx - 14, cy - 13, 28, 26, 3, 3, paint);
                for (int i = 0; i < 4; i++) {
                    s.rect(cx + (i % 2 == 0 ? -17 : 9), cy + (i < 2 ? -16 : 8), 8, 8);
                }
            }
        }
    }

    void drawWords(Batch b, UiFonts f, float w, float h) {
        float a = UiAnim.smooth(arrival);
        label(b, f.monoMid, "FIELD PLAN", 94, h - 41, PAPER, a);
        for (int i = 0; i < 3; i++) {
            float x = w / 2 - 243 + i * 190;
            float k = UiAnim.smooth(active[i]);
            label(b, f.mono, Integer.toString(i + 1), x - 5, h - 41, paint.set(STEEL).lerp(NIGHT, k), a);
            label(b, f.monoSmall, STEPS[i], x + 28, h - 41, paint.set(STEEL).lerp(PAPER, k), a);
        }
        label(b, f.monoSmall, "Leave room", w - 208, h - 41, STEEL, leave * a);
        words(b, f, controls.left, a);
        words(b, f, controls.right, a);
        words(b, f, controls.confirm, a);
        float right = tallyRight(w);
        label(b, f.monoBig, tally.shown(), right - 76, 80, PAPER, tally.alpha() * a);
        label(b, f.mono, "CONFIRMED", right - 140, 44, STEEL, a);
        label(b, f.monoBig, title.shown(), 42, 85, PAPER, a * title.alpha());
        label(b, f.monoSmall, detail.shown(), 42, 44, STEEL, a * detail.alpha());
        String welcome = invitation.shown();
        if (welcome != null) {
            label(b, f.displayMid, welcome, (w - UiDraw.width(f.displayMid, welcome, 0)) / 2,
                    h / 2 - 128, PAPER, a * invitation.alpha() * UiAnim.smooth(intro));
        }
    }

    private void words(Batch b, UiFonts f, Key key, float page) {
        Action action = key.face.shown();
        if (action == null) return;
        float x = key.bounds.x + 79, y = key.bounds.y + key.bounds.height / 2 - 5 * key.press;
        float a = key.face.alpha() * page;
        label(b, f.monoBig, action.label, x, action.tap() ? y : y + 2, NIGHT, a);
    }

    private void label(Batch batch, BitmapFont font, String text, float x, float y, Color color, float alpha) {
        if (text == null || alpha <= 0) return;
        UiDraw.text(batch, font, text, x, UiTheme.H - y - UiDraw.capHeight(font) / 2, tint(color, alpha));
    }
}
