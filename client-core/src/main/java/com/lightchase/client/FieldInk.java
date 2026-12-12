package com.lightchase.client;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.EarClippingTriangulator;
import com.lightchase.client.field.FieldCanvas;
import com.lightchase.client.field.FieldEditorState;
import com.lightchase.client.field.WallSegments;
import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.Wall;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.lightchase.client.FieldBoard.*;
import static com.lightchase.client.FieldSetupControls.move;

/** Retain retiring geometry in millimetres. A moving camera projects both sides of a fade alike. */
final class FieldInk {
    private enum Kind { EDGE, WALL, TRACE, DRAFT, START, TIP, POINT }
    private record Mark(Kind kind, PointMm a, PointMm b) { }
    private static final class Weight {
        boolean present;
        boolean selected;
        float visibility;
        float highlight;
    }

    private final Map<Mark, Weight> marks = new LinkedHashMap<>();
    private final FieldSetupControls.Fade<List<PointMm>> fill = new FieldSetupControls.Fade<>();
    private final EarClippingTriangulator triangulator = new EarClippingTriangulator();
    private final Color ink = new Color();
    private List<PointMm> ring;
    private short[] triangles;
    private float pulse;
    private float closure;
    private float penAlpha;
    private double penX, penY;

    /** Called on edits and remote packets, not for every camera or animation frame. */
    void sync(FieldEditorState editor, Map<String, String> strokes, String selected,
              boolean walking, List<PointMm> trail, List<PointMm> wallPoints,
              List<PointMm> preview, List<PointMm> previewWall, boolean closed) {
        for (Weight w : marks.values()) w.present = false;
        ring = null;
        if (!walking) {
            if (editor.boundaryClosed()) {
                outline(editor.boundary());
            } else if (closed && preview.size() >= 3) {
                outline(preview);
            } else {
                path(preview, false);
            }
            for (Wall wall : editor.walls()) {
                boolean picked = strokes.getOrDefault(wall.id(), wall.id()).equals(selected);
                for (WallSegments.Piece part : WallSegments.solid(wall)) {
                    mark(Kind.WALL, part.a, part.b).selected = picked;
                }
            }
            path(wallPoints, true);
            path(previewWall, true);
        } else {
            path(trail, false);
        }
    }

    private void outline(List<PointMm> points) {
        ring = points;
        for (int i = 0; i < points.size(); i++) {
            mark(Kind.EDGE, points.get(i), points.get((i + 1) % points.size()));
        }
    }

    private void path(List<PointMm> points, boolean wall) {
        if (points.isEmpty()) return;
        for (int i = 1; i < points.size(); i++) {
            mark(wall ? Kind.DRAFT : Kind.TRACE, points.get(i - 1), points.get(i));
        }
        if (wall) {
            for (PointMm p : points) mark(Kind.POINT, p, null);
        } else {
            mark(Kind.START, points.get(0), null);
            mark(Kind.TIP, points.get(points.size() - 1), null);
        }
    }

    private Weight mark(Kind kind, PointMm a, PointMm b) {
        Weight weight = marks.computeIfAbsent(new Mark(kind, a, b), k -> new Weight());
        weight.present = true;
        return weight;
    }

    void tick(float dt, PointMm pen, boolean closeable) {
        closure = move(closure, closeable, dt / .18f);
        for (Iterator<Weight> it = marks.values().iterator(); it.hasNext();) {
            Weight w = it.next();
            w.visibility = move(w.visibility, w.present, dt / (w.present ? 0.17f : 0.24f));
            w.highlight = move(w.highlight, w.selected, dt / 0.19f);
            if (!w.present && w.visibility == 0f) it.remove();
        }
        List<PointMm> prior = fill.shown();
        fill.tick(ring, dt);
        if (prior != fill.shown() && fill.shown() != null) {
            List<PointMm> points = fill.shown();
            float[] coords = new float[2 * points.size()];
            for (int i = 0; i < points.size(); i++) {
                coords[i * 2] = points.get(i).xMm();
                coords[i * 2 + 1] = points.get(i).yMm();
            }
            triangles = triangulator.computeTriangles(coords).toArray();
        }
        if (pen != null) {
            float follow = penAlpha == 0 ? 1f : 1f - (float) Math.exp(-26f * dt);
            penX += (pen.xMm() - penX) * follow;
            penY += (pen.yMm() - penY) * follow;
        }
        penAlpha = move(penAlpha, pen != null, dt / 0.16f);
        pulse = (pulse + dt * 0.6f) % 1f;
    }

    void draw(ShapeRenderer s, FieldCanvas c) {
        float h = c.viewHeight();
        List<PointMm> points = fill.shown();
        if (points != null) {
            s.setColor(AMBER.r, AMBER.g, AMBER.b, 0.095f * fill.alpha());
            for (int i = 0; i < triangles.length; i += 3) {
                PointMm a = points.get(triangles[i]);
                PointMm b = points.get(triangles[i + 1]);
                PointMm d = points.get(triangles[i + 2]);
                s.triangle(c.screenX(a.xMm()), h - c.screenY(a.yMm()),
                        c.screenX(b.xMm()), h - c.screenY(b.yMm()),
                        c.screenX(d.xMm()), h - c.screenY(d.yMm()));
            }
        }

        // Draw all strokes first. Joints and the live pen stay legible above intersections.
        for (Map.Entry<Mark, Weight> entry : marks.entrySet()) {
            Mark line = entry.getKey();
            if (line.b == null) continue;
            Weight w = entry.getValue();
            float alpha = UiAnim.smooth(w.visibility);
            boolean wall = line.kind == Kind.WALL || line.kind == Kind.DRAFT;
            boolean draft = line.kind == Kind.TRACE || line.kind == Kind.DRAFT;
            float picked = UiAnim.smooth(w.highlight);
            float x = c.screenX(line.a.xMm()), y = h - c.screenY(line.a.yMm());
            float bx = c.screenX(line.b.xMm()), by = h - c.screenY(line.b.yMm());
            float width = (draft ? 4f : wall ? 8f : 6f) + 3f * picked;
            Color base = wall ? CYAN : AMBER;
            s.setColor(base.r, base.g, base.b, alpha * (0.12f + 0.22f * picked));
            s.rectLine(x, y, bx, by, width + 12f + 6f * picked);
            s.setColor(ink.set(base).lerp(PAPER, picked).mul(1, 1, 1, alpha));
            s.rectLine(x, y, bx, by, width);
            if (draft) {
                s.circle(x, y, width / 2, 8);
                s.circle(bx, by, width / 2, 8);
            }
        }
        for (Map.Entry<Mark, Weight> entry : marks.entrySet()) {
            Mark m = entry.getKey();
            Weight w = entry.getValue();
            float a = UiAnim.smooth(w.visibility);
            float x = c.screenX(m.a.xMm()), y = h - c.screenY(m.a.yMm());
            switch (m.kind) {
                case EDGE -> {
                    s.setColor(AMBER.r, AMBER.g, AMBER.b, a);
                    s.rect(x - 7, y - 7, 14, 14);
                    s.setColor(NIGHT.r, NIGHT.g, NIGHT.b, a);
                    s.rect(x - 3, y - 3, 6, 6);
                }
                case WALL -> {
                    float picked = UiAnim.smooth(w.highlight);
                    ink.set(CYAN).lerp(PAPER, picked);
                    joint(s, x, y, picked, a);
                    joint(s, c.screenX(m.b.xMm()), h - c.screenY(m.b.yMm()), picked, a);
                }
                case POINT -> {
                    ink.set(CYAN);
                    joint(s, x, y, 0.5f, a);
                }
                case START -> {
                    ink.set(AMBER).lerp(GREEN, UiAnim.smooth(closure));
                    ink.a = a;
                    ShapeKit.ring(s, x, y, 17f, 3f, ink);
                    ShapeKit.ring(s, x, y, 19 + pulse * 24, 2.5f,
                            ink.mul(1, 1, 1, (float) Math.sin(pulse * Math.PI)));
                }
                case TIP -> {
                    s.setColor(PAPER.r, PAPER.g, PAPER.b, a);
                    s.circle(x, y, 7f, 20);
                }
                default -> { }
            }
        }
        if (penAlpha > 0f) {
            float x = c.screenX(penX), y = h - c.screenY(penY);
            ShapeKit.ring(s, x, y, 12, 3, ink.set(PAPER).mul(1, 1, 1, penAlpha));
        }
    }

    private void joint(ShapeRenderer s, float x, float y, float picked, float a) {
        s.setColor(ink.r, ink.g, ink.b, a);
        s.circle(x, y, 6f + 4f * picked, 18);
        s.setColor(NIGHT.r, NIGHT.g, NIGHT.b, a);
        s.circle(x, y, 2f + 3f * picked, 14);
    }
}
