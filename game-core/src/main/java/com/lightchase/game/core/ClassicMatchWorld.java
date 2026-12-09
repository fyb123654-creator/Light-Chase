package com.lightchase.game.core;

import com.lightchase.contracts.MapDefinition;
import com.lightchase.contracts.geometry.WorldGeometry;

/** Classic v1 grid geometry behind the mode-neutral match world. */
public final class ClassicMatchWorld implements MatchWorld {
    private final MapDefinition map;

    public ClassicMatchWorld(MapDefinition map) {
        if (map == null) {
            throw new IllegalArgumentException("map must not be null");
        }
        this.map = map;
    }

    @Override
    public boolean canStand(double x, double y, double radius) {
        return WorldGeometry.canStand(map, x, y, radius);
    }

    @Override
    public boolean inBeam(
            double policeX, double policeY, double policeHeadingRad,
            double thiefX, double thiefY, double range, double halfAngleRad) {
        return WorldGeometry.inBeam(map, policeX, policeY, policeHeadingRad,
                thiefX, thiefY, range, halfAngleRad);
    }

    @Override
    public boolean inViewRect(
            double thiefX, double thiefY,
            double policeX, double policeY,
            double halfWidth, double halfHeight) {
        return WorldGeometry.inViewRect(thiefX, thiefY, policeX, policeY,
                halfWidth, halfHeight);
    }

    @Override
    public boolean segmentBlocked(double x1, double y1, double x2, double y2) {
        return WorldGeometry.segmentBlocked(map, x1, y1, x2, y2);
    }
}
