package com.lightchase.game.core;

/**
 * The geometry a match needs from its world. Classic supplies the grid map;
 * real-world supplies the metric field. Rules and task state stay shared.
 */
public interface MatchWorld {
    boolean canStand(double x, double y, double radius);

    boolean inBeam(
            double policeX, double policeY, double policeHeadingRad,
            double thiefX, double thiefY, double range, double halfAngleRad);

    boolean inViewRect(
            double thiefX, double thiefY,
            double policeX, double policeY,
            double halfWidth, double halfHeight);

    boolean segmentBlocked(double x1, double y1, double x2, double y2);
}
