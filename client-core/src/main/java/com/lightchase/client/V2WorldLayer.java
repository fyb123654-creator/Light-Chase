package com.lightchase.client;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.lightchase.contracts.GroundMaterial;
import com.lightchase.contracts.MapPoint;
import com.lightchase.contracts.MaterialPoint;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.WallCell;
import com.lightchase.contracts.v2.ActorPose;
import com.lightchase.contracts.v2.BeamView;
import com.lightchase.contracts.v2.GroundCard;
import com.lightchase.contracts.v2.GroundItem;
import com.lightchase.contracts.v2.MapDefinition;
import com.lightchase.contracts.v2.Motion;
import com.lightchase.contracts.v2.PlayerView;
import com.lightchase.contracts.v2.PortalDefinition;
import com.lightchase.contracts.v2.PortalState;
import com.lightchase.contracts.v2.Position;
import com.lightchase.contracts.v2.RuleConfig;
import com.lightchase.contracts.v2.TransitView;
import com.lightchase.contracts.v2.VisibleOpponent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Draws the v2 match world: the tile floor and walls, task points, ground items and cards, the two
 * one-way portals, the police beam, the actors and the public transit orb. It reads only the
 * role-filtered {@link PlayerView} and the shared map, so the same class serves both roles.
 *
 * <p>This is deliberately separate from the classic {@code WorldRenderer}: the v2 map has items,
 * cards and portals that the classic renderer does not know about, and v1 must not be refactored
 * while v2 is still being brought up.
 */
final class V2WorldLayer {

    private static final Color FLOOR = new Color(0.055f, 0.075f, 0.098f, 1f);
    private static final Color WALL = new Color(0.169f, 0.212f, 0.259f, 1f);
    private static final Color WALL_EDGE = new Color(0.031f, 0.043f, 0.055f, 1f);
    private static final Color MATERIAL = new Color(0.92f, 0.86f, 0.55f, 1f);
    private static final Color DELIVERY = new Color(0.80f, 0.80f, 0.80f, 0.65f);
    private static final Color EXIT = new Color(0.56f, 0.78f, 0.92f, 1f);
    private static final Color SELF_POLICE = new Color(0.435f, 0.718f, 0.910f, 1f);
    private static final Color SELF_THIEF = new Color(0.878f, 0.416f, 0.353f, 1f);
    private static final Color FOE = new Color(0.882f, 0.278f, 0.278f, 1f);
    private static final Color ORB = new Color(0.85f, 0.93f, 1f, 1f);
    private static final Color LOCKED = new Color(0.42f, 0.42f, 0.42f, 0.9f);
    private static final Color UNLOCKED = new Color(0.76f, 0.38f, 0.33f, 1f);
    private static final Color BEAM = new Color(0.72f, 0.88f, 1f, 0.14f);

    private final MapDefinition map;
    private final RuleConfig rules;
    private final Set<Long> walls = new HashSet<>();
    private final Map<String, PortalState> portalStates = new HashMap<>();

    V2WorldLayer(MapDefinition map, RuleConfig rules) {
        this.map = map;
        this.rules = rules;
        for (WallCell wall : map.walls()) {
            walls.add(key(wall.col, wall.row));
        }
    }

    /** Equal-scale fit of the map into a top-based UI rectangle. */
    record Fit(float x0, float baseY, float scale, int mapHeight) {
        float x(double worldX) {
            return x0 + (float) worldX * scale;
        }

        float y(double worldY) {
            return baseY + (float) worldY * scale;
        }

        float size() {
            return scale;
        }
    }

    static Fit fit(int mapWidth, int mapHeight, float left, float top, float width, float height) {
        if (mapWidth <= 0 || mapHeight <= 0 || width <= 0f || height <= 0f) {
            return new Fit(left, UiTheme.H - top, 0f, Math.max(1, mapHeight));
        }
        float scale = Math.min(width / mapWidth, height / mapHeight);
        float drawWidth = mapWidth * scale;
        float drawHeight = mapHeight * scale;
        float x0 = left + (width - drawWidth) / 2f;
        float yTop = top + (height - drawHeight) / 2f;
        float baseY = UiTheme.H - yTop - drawHeight;
        return new Fit(x0, baseY, scale, mapHeight);
    }

    void draw(ShapeRenderer shapes, PlayerView view, float worldWidth) {
        if (view == null) {
            return;
        }
        Fit fit = fit(map.width(), map.height(), 0f, 0f, worldWidth, UiTheme.H);
        // Fill the whole screen so the page's black background never shows through.
        shapes.setColor(FLOOR);
        shapes.rect(0, 0, worldWidth, UiTheme.H);

        for (WallCell wall : map.walls()) {
            float x = fit.x(wall.col);
            float y = fit.y(wall.row);
            shapes.setColor(WALL);
            shapes.rect(x, y, fit.size(), fit.size());
            shapes.setColor(WALL_EDGE);
            shapes.rect(x, y + fit.size() - 1.5f, fit.size(), 1.5f);
        }

        for (PortalState state : view.portals()) {
            portalStates.put(state.portalId(), state);
        }
        drawTaskPoints(shapes, fit, view);
        drawGroundObjects(shapes, fit, view);
        drawPortals(shapes, fit, view);
        drawBeam(shapes, fit, view.self());
        if (view.role() == Role.THIEF && view.opponent() != null) {
            drawOpponentBeam(shapes, fit, view.opponent());
        }
        drawActors(shapes, fit, view);
        drawTransits(shapes, fit, view);
        drawMinimap(shapes, view, worldWidth);
    }

    private void drawTaskPoints(ShapeRenderer shapes, Fit fit, PlayerView view) {
        Map<String, Position> dropped = new HashMap<>();
        if (view.thief() != null) {
            for (GroundMaterial material : view.thief().groundMaterials()) {
                dropped.put(material.materialId, new Position(material.x, material.y));
            }
        }
        for (MaterialPoint material : map.materials()) {
            Position position = dropped.get(material.id);
            float x = fit.x(position != null ? position.x() : material.x);
            float y = fit.y(position != null ? position.y() : material.y);
            shapes.setColor(MATERIAL);
            shapes.circle(x, y, Math.max(3f, fit.size() * 0.16f), 14);
        }
        for (MapPoint delivery : map.deliveries()) {
            float x = fit.x(delivery.x);
            float y = fit.y(delivery.y);
            shapes.setColor(DELIVERY);
            shapes.rect(x - fit.size() * 0.18f, y - fit.size() * 0.18f,
                    fit.size() * 0.36f, fit.size() * 0.36f);
        }
        for (MapPoint exit : map.exits()) {
            float x = fit.x(exit.x);
            float y = fit.y(exit.y);
            shapes.setColor(EXIT);
            shapes.triangle(x, y + fit.size() * 0.28f, x - fit.size() * 0.22f,
                    y - fit.size() * 0.18f, x + fit.size() * 0.22f, y - fit.size() * 0.18f);
        }
    }

    private void drawGroundObjects(ShapeRenderer shapes, Fit fit, PlayerView view) {
        for (GroundItem item : view.groundItems()) {
            float x = fit.x(item.x());
            float y = fit.y(item.y());
            shapes.setColor(item.ownerRole() == Role.POLICE
                    ? new Color(0.56f, 0.78f, 0.92f, 1f)
                    : new Color(0.88f, 0.72f, 0.42f, 1f));
            shapes.circle(x, y, Math.max(4f, fit.size() * 0.2f), 16);
        }
        for (GroundCard card : view.groundCards()) {
            float x = fit.x(card.x());
            float y = fit.y(card.y());
            shapes.setColor(Color.WHITE);
            shapes.rect(x - fit.size() * 0.2f, y - fit.size() * 0.12f,
                    fit.size() * 0.4f, fit.size() * 0.24f);
        }
    }

    private void drawPortals(ShapeRenderer shapes, Fit fit, PlayerView view) {
        for (PortalDefinition portal : map.portals()) {
            PortalState state = portalStates.get(portal.portalId());
            boolean unlocked = state != null && state.unlocked();
            Color color = unlocked ? UNLOCKED : LOCKED;
            float entryX = fit.x(portal.entry().x());
            float entryY = fit.y(portal.entry().y());
            float exitX = fit.x(portal.exit().x());
            float exitY = fit.y(portal.exit().y());
            float portalRadius = Math.max(6f, fit.size() * 0.22f);
            shapes.setColor(color);
            shapes.rectLine(entryX, entryY, exitX, exitY, 1.5f);
            shapes.circle(entryX, entryY, portalRadius, 20);
            shapes.circle(exitX, exitY, portalRadius, 20);
            shapes.setColor(FLOOR);
            shapes.circle(entryX, entryY, portalRadius * 0.55f, 20);
            shapes.circle(exitX, exitY, portalRadius * 0.55f, 20);
        }
    }

    private void drawBeam(ShapeRenderer shapes, Fit fit, ActorPose self) {
        if (self == null || self.beam() == null || self.aimRad() == null) {
            return;
        }
        drawSector(shapes, fit, self.x(), self.y(), self.aimRad(), self.beam());
    }

    private void drawOpponentBeam(ShapeRenderer shapes, Fit fit, VisibleOpponent opponent) {
        if (opponent.role() != Role.POLICE || opponent.beam() == null || opponent.aimRad() == null) {
            return;
        }
        drawSector(shapes, fit, opponent.x(), opponent.y(), opponent.aimRad(), opponent.beam());
    }

    /** Ray-marched sector so the beam stops at walls; the server still owns the real judgement. */
    private void drawSector(ShapeRenderer shapes, Fit fit, double cx, double cy,
                            double aim, BeamView beam) {
        int rays = 24;
        float[] px = new float[rays + 1];
        float[] py = new float[rays + 1];
        for (int i = 0; i <= rays; i++) {
            double angle = aim - beam.halfAngleRad()
                    + 2.0 * beam.halfAngleRad() * i / rays;
            double distance = cast(cx, cy, angle, beam.range());
            px[i] = fit.x(cx + Math.cos(angle) * distance);
            py[i] = fit.y(cy + Math.sin(angle) * distance);
        }
        float originX = fit.x(cx);
        float originY = fit.y(cy);
        shapes.setColor(BEAM);
        for (int i = 0; i < rays; i++) {
            shapes.triangle(originX, originY, px[i], py[i], px[i + 1], py[i + 1]);
        }
    }

    private double cast(double x, double y, double angle, double range) {
        double step = 0.08;
        double dx = Math.cos(angle) * step;
        double dy = Math.sin(angle) * step;
        double travelled = 0;
        double px = x;
        double py = y;
        while (travelled < range) {
            double nextX = px + dx;
            double nextY = py + dy;
            if (nextX < 0 || nextY < 0 || nextX >= map.width() || nextY >= map.height()) {
                return travelled;
            }
            if (isWall((int) Math.floor(nextX), (int) Math.floor(nextY))) {
                return travelled;
            }
            px = nextX;
            py = nextY;
            travelled += step;
        }
        return range;
    }

    private void drawActors(ShapeRenderer shapes, Fit fit, PlayerView view) {
        ActorPose self = view.self();
        if (self != null && self.motion() != Motion.TRANSIT) {
            float x = fit.x(self.x());
            float y = fit.y(self.y());
            float radius = fit.size() * 0.34f;
            boolean hidden = view.thief() != null
                    && view.thief().protection() == com.lightchase.contracts.Protection.INVISIBLE;
            Color color = view.role() == Role.POLICE ? SELF_POLICE : SELF_THIEF;
            shapes.setColor(Color.WHITE);
            shapes.circle(x, y, radius + 2f, 24);
            shapes.setColor(color.r, color.g, color.b, hidden ? 0.35f : 1f);
            shapes.circle(x, y, radius, 24);
            float hx = x + (float) Math.cos(self.headingRad()) * radius * 1.4f;
            float hy = y + (float) Math.sin(self.headingRad()) * radius * 1.4f;
            shapes.setColor(Color.WHITE);
            shapes.rectLine(x, y, hx, hy, 2f);
        }
        VisibleOpponent opponent = view.opponent();
        if (opponent != null) {
            float x = fit.x(opponent.x());
            float y = fit.y(opponent.y());
            float radius = fit.size() * 0.34f;
            shapes.setColor(Color.WHITE);
            shapes.circle(x, y, radius + 2f, 24);
            shapes.setColor(opponent.role() == Role.POLICE ? SELF_POLICE : FOE);
            shapes.circle(x, y, radius, 24);
            shapes.setColor(Color.WHITE);
            shapes.rectLine(x, y,
                    x + (float) Math.cos(opponent.headingRad()) * radius * 1.4f,
                    y + (float) Math.sin(opponent.headingRad()) * radius * 1.4f, 2f);
            if (opponent.role() == Role.POLICE && opponent.aimRad() != null) {
                shapes.setColor(Color.WHITE);
                shapes.rectLine(x, y,
                        x + (float) Math.cos(opponent.aimRad()) * radius * 2.2f,
                        y + (float) Math.sin(opponent.aimRad()) * radius * 2.2f, 1.5f);
            }
        }
    }

    private void drawTransits(ShapeRenderer shapes, Fit fit, PlayerView view) {
        for (TransitView transit : view.transits()) {
            long span = Math.max(1L, transit.endTick() - transit.startTick());
            double progress = (view.tick() - transit.startTick()) / (double) span;
            progress = Math.max(0.0, Math.min(1.0, progress));
            double x = transit.from().x() + (transit.to().x() - transit.from().x()) * progress;
            double y = transit.from().y() + (transit.to().y() - transit.from().y()) * progress;
            shapes.setColor(ORB.r, ORB.g, ORB.b, 0.45f);
            shapes.rectLine(fit.x(transit.from().x()), fit.y(transit.from().y()),
                    fit.x(transit.to().x()), fit.y(transit.to().y()), 2f);
            shapes.setColor(ORB);
            shapes.circle(fit.x(x), fit.y(y), Math.max(5f, fit.size() * 0.3f), 20);
        }
    }

    private void drawMinimap(ShapeRenderer shapes, PlayerView view, float worldWidth) {
        float width = 150f;
        float height = width * map.height() / (float) map.width();
        float left = worldWidth - UiTheme.MARGIN - width;
        float top = 170f;
        float scale = width / map.width();
        float x0 = left;
        float baseY = UiTheme.H - top - height;
        shapes.setColor(0f, 0f, 0f, 0.55f);
        shapes.rect(left - 6f, baseY - 6f, width + 12f, height + 12f);
        shapes.setColor(WALL);
        for (WallCell wall : map.walls()) {
            shapes.rect(x0 + wall.col * scale, baseY + wall.row * scale,
                    Math.max(1f, scale), Math.max(1f, scale));
        }
        for (PortalDefinition portal : map.portals()) {
            PortalState state = portalStates.get(portal.portalId());
            shapes.setColor(state != null && state.unlocked() ? UNLOCKED : LOCKED);
            shapes.circle(x0 + (float) portal.entry().x() * scale,
                    baseY + (float) portal.entry().y() * scale, 2.5f, 10);
        }
        ActorPose self = view.self();
        if (self != null) {
            shapes.setColor(view.role() == Role.POLICE ? SELF_POLICE : SELF_THIEF);
            shapes.circle(x0 + (float) self.x() * scale, baseY + (float) self.y() * scale, 3f, 12);
        }
        for (TransitView transit : view.transits()) {
            long span = Math.max(1L, transit.endTick() - transit.startTick());
            double progress = Math.max(0.0, Math.min(1.0,
                    (view.tick() - transit.startTick()) / (double) span));
            double x = transit.from().x() + (transit.to().x() - transit.from().x()) * progress;
            double y = transit.from().y() + (transit.to().y() - transit.from().y()) * progress;
            shapes.setColor(ORB);
            shapes.circle(x0 + (float) x * scale, baseY + (float) y * scale, 3f, 12);
        }
    }

    private boolean isWall(int col, int row) {
        return walls.contains(key(col, row));
    }

    private static long key(int col, int row) {
        return ((long) col << 32) ^ (row & 0xffffffffL);
    }
}
