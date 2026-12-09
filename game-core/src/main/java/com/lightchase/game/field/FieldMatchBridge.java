package com.lightchase.game.field;

import com.lightchase.contracts.MapDefinition;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RuleConfig;
import com.lightchase.contracts.field.ExitSite;
import com.lightchase.contracts.field.FieldGeometry;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.MaterialSite;
import com.lightchase.contracts.field.OpaqueBand;
import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.RoleStart;
import com.lightchase.game.field.FieldLayout.Exit;
import com.lightchase.game.field.FieldLayout.Material;
import com.lightchase.game.field.FieldMatchWorld.Point;
import com.lightchase.game.field.FieldMatchWorld.Segment;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Bridge between the field (real-world metre) data and the shared classic rules core.
 *
 * <p>It converts one validated {@link FieldMap}/{@link FieldMapDraft} plus {@link FieldRules}
 * into the pair of classic inputs the shared {@code MatchState} needs:
 *
 * <ul>
 *   <li>{@link MapDefinition} — spawns, the three materials (pickup point + {@code "D-"+id}
 *       delivery), deliveries and the two exits, all in metres. The classic wall-cell list is
 *       empty because geometry is supplied by {@link FieldMatchWorld}; width/height are the
 *       metre bounding box rounded up (and only satisfy the shared map guards).</li>
 *   <li>{@link RuleConfig} — the shared beam/mark/protection/timing/interaction values.
 *       The mapping is fixed in {@link #ruleConfig(FieldRules)} and documented there.</li>
 *   <li>{@link FieldMatchWorld} — the boundary polygon, the compiled opaque wall bands split
 *       at doors, and the uniform wall thickness from {@link FieldRules#wallThicknessMm()}.</li>
 * </ul>
 *
 * <p>The conversion is deterministic and never mutates the field DTOs. The compiled bands are
 * always rebuilt from the draft plus the rules (the same {@code DefaultFieldGeometryService}
 * the host used), so the shared world can never disagree with the rules' wall thickness.
 */
public final class FieldMatchBridge {

    /**
     * Nominal shared speed in m/s. The field driver injects authoritative poses and never runs
     * the shared movement code, so this value is only there to satisfy the shared rule guards.
     */
    static final double NOMINAL_SPEED = 3.0;

    /**
     * Nominal shared radius in metres. Field poses are classified by the host, so the shared
     * standing check must not reject a legal field spawn: a micrometre radius keeps the legacy
     * point semantics while still satisfying the shared {@code radius > 0} guard.
     */
    static final double NOMINAL_RADIUS = 1e-6;

    /** Field view side ratio: the observation range is mapped to a square view rectangle. */
    static final double VIEW_ASPECT = 1.0;

    /** The three classic core inputs plus the ported field layout they were built from. */
    public record FieldMatchSetup(
            MapDefinition map,
            RuleConfig rules,
            FieldMatchWorld world,
            FieldLayout layout) {
    }

    private FieldMatchBridge() {
    }

    /** Converts an already compiled field map with its rules. */
    public static FieldMatchSetup compile(FieldMap map, FieldRules fieldRules) {
        Objects.requireNonNull(map, "map");
        return compile(map.map(), fieldRules);
    }

    /**
     * Validates/compiles a raw field draft with its rules and converts it.
     *
     * @throws com.lightchase.contracts.field.FieldMapException when the draft does not satisfy
     *         the field validation rules (carries the offending field path)
     */
    public static FieldMatchSetup compile(FieldMapDraft draft, FieldRules fieldRules) {
        Objects.requireNonNull(draft, "map");
        Objects.requireNonNull(fieldRules, "fieldRules");
        FieldGeometry geometry = new DefaultFieldGeometryService()
                .validateAndCompile(draft, fieldRules);
        FieldLayout layout = new FieldLayout(
                draft.referenceId(),
                boundaryMeters(draft.boundary()),
                wallSegments(geometry, fieldRules),
                fieldRules.wallThicknessMm() / 1000.0,
                startPoint(draft.starts(), Role.POLICE),
                startPoint(draft.starts(), Role.THIEF),
                materials(draft.materials()),
                exits(draft.exits()),
                span(draft.boundary(), true),
                span(draft.boundary(), false));
        return new FieldMatchSetup(layout.map(), ruleConfig(fieldRules), layout.world(), layout);
    }

    /**
     * Documented {@link FieldRules} to {@link RuleConfig} mapping.
     *
     * <table border="1">
     *   <caption>Field rules to shared rule config</caption>
     *   <tr><th>RuleConfig</th><th>Field rule</th><th>Notes</th></tr>
     *   <tr><td>speed</td><td>-</td><td>nominal {@value #NOMINAL_SPEED} m/s; the field driver
     *       never moves actors, it injects authoritative poses</td></tr>
     *   <tr><td>viewHeight / viewAspect</td><td>observationRangeM</td>
     *       <td>square of side {@code 2 * observationRangeM} ({@code viewHeight = 2R},
     *       {@code viewAspect = 1}); {@link FieldMatchWorld#inViewRect} inscribes the legacy
     *       circular range of radius {@code R} in that square, so the square corners stay
     *       unobservable</td></tr>
     *   <tr><td>beamRange</td><td>beamRangeM</td><td>metres, unchanged</td></tr>
     *   <tr><td>beamAngleDeg</td><td>beamHalfAngleRad</td><td>{@code 2 * toDegrees(halfAngle)};
     *       a full 180 degree beam is not representable in the shared rules</td></tr>
     *   <tr><td>markTicks</td><td>beamMarkTicks</td><td>ticks, unchanged</td></tr>
     *   <tr><td>invisibleTicks / immuneTicks</td><td>invisibleTicks / immuneTicks</td>
     *       <td>ticks, unchanged</td></tr>
     *   <tr><td>interactRange / interactTicks</td><td>interactionRangeM / interactionTicks</td>
     *       <td>metres/ticks, unchanged</td></tr>
     *   <tr><td>maxMarks</td><td>maxMarks</td><td>unchanged</td></tr>
     *   <tr><td>durationTicks</td><td>durationTicks</td><td>ticks, unchanged; a field match
     *       keeps its full 7200 ticks (240 s at 30 Hz). The shared engine accepts any duration
     *       up to a documented sanity cap ({@code MatchState.MAX_DURATION_TICKS} = 21600
     *       ticks); the classic data layer still ships its frozen 5400-tick rule set, which
     *       the field length does not alter.</td></tr>
     *   <tr><td>tickRate</td><td>tickRate</td><td>unchanged; the shared core currently
     *       requires exactly 30</td></tr>
     *   <tr><td>countdownTicks</td><td>countdownMs</td>
     *       <td>{@code round(countdownMs * tickRate / 1000)}</td></tr>
     *   <tr><td>radius</td><td>-</td><td>nominal {@value #NOMINAL_RADIUS} m point radius; see
     *       the constant's contract</td></tr>
     * </table>
     *
     * <p>Field-only values with no shared counterpart stay field-owned:
     * {@code spawnRangeM}, {@code poseMaxAgeMs}, {@code intentLeaseMs} (pose/intent authority),
     * the area/span/count validation limits ({@code minAreaM2}..{@code maxDoors}) and
     * {@code minSegmentMm}/{@code minDoorWidthMm}. {@code wallThicknessMm} is used for
     * {@link FieldMatchWorld} instead of a rule value.
     */
    public static RuleConfig ruleConfig(FieldRules fieldRules) {
        Objects.requireNonNull(fieldRules, "fieldRules");
        int tickRate = fieldRules.tickRate();
        int countdownTicks = (int) Math.round(
                fieldRules.countdownMs() * (double) tickRate / 1000.0);
        double beamAngleDeg = 2.0 * Math.toDegrees(fieldRules.beamHalfAngleRad());
        double viewHeight = 2.0 * fieldRules.observationRangeM();
        return new RuleConfig(
                NOMINAL_SPEED,
                viewHeight,
                VIEW_ASPECT,
                fieldRules.beamRangeM(),
                beamAngleDeg,
                fieldRules.beamMarkTicks(),
                fieldRules.invisibleTicks(),
                fieldRules.immuneTicks(),
                fieldRules.interactionRangeM(),
                fieldRules.interactionTicks(),
                fieldRules.maxMarks(),
                fieldRules.durationTicks(),
                tickRate,
                countdownTicks,
                NOMINAL_RADIUS);
    }

    private static List<Point> boundaryMeters(List<PointMm> boundary) {
        List<Point> points = new ArrayList<>(boundary.size());
        for (PointMm point : boundary) {
            points.add(meters(point));
        }
        return points;
    }

    /**
     * One segment per compiled opaque band. {@code FieldBandCompiler} already removed every
     * door gap from the wall, so the segments are the exact solid parts of the wall.
     */
    private static List<Segment> wallSegments(FieldGeometry geometry, FieldRules fieldRules) {
        double expectedHalfWidth = fieldRules.wallThicknessMm() / 2000.0;
        List<Segment> segments = new ArrayList<>(geometry.wallBands().size());
        for (OpaqueBand band : geometry.wallBands()) {
            if (Math.abs(band.halfWidthM() - expectedHalfWidth) > 1e-9) {
                throw new IllegalStateException(
                        "field geometry does not use the rules wall thickness: "
                                + band.halfWidthM() + " m vs " + expectedHalfWidth + " m");
            }
            segments.add(new Segment(
                    new Point(band.a().x(), band.a().y()),
                    new Point(band.b().x(), band.b().y())));
        }
        return segments;
    }

    private static Point startPoint(List<RoleStart> starts, Role role) {
        for (RoleStart start : starts) {
            if (start.role() == role) {
                return meters(start.point());
            }
        }
        throw new IllegalArgumentException("map.starts: missing " + role);
    }

    private static List<Material> materials(List<MaterialSite> sites) {
        List<Material> materials = new ArrayList<>(sites.size());
        for (MaterialSite site : sites) {
            materials.add(new Material(site.id(), meters(site.pickup()), meters(site.delivery())));
        }
        return materials;
    }

    private static List<Exit> exits(List<ExitSite> sites) {
        List<Exit> exits = new ArrayList<>(sites.size());
        for (ExitSite site : sites) {
            exits.add(new Exit(site.id(), meters(site.point())));
        }
        return exits;
    }

    /** Metre span of the boundary on one axis (x when {@code horizontal}). */
    private static double span(List<PointMm> boundary, boolean horizontal) {
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (PointMm point : boundary) {
            int value = horizontal ? point.xMm() : point.yMm();
            min = Math.min(min, value);
            max = Math.max(max, value);
        }
        return (max - min) / 1000.0;
    }

    private static Point meters(PointMm point) {
        return new Point(point.xMm() / 1000.0, point.yMm() / 1000.0);
    }
}
