package com.lightchase.server;

import com.lightchase.game.field.FieldLayout;
import com.lightchase.game.field.FieldMatchWorld.Point;
import com.lightchase.game.field.FieldMatchWorld.Segment;
import java.util.List;

/** Temporary built-in field used until the host drawing flow is wired. */
final class FieldDemoLayout {
    private FieldDemoLayout() {
    }

    static FieldLayout create() {
        return new FieldLayout(
                "FIELD-DEMO",
                List.of(new Point(0, 0), new Point(10, 0), new Point(10, 10), new Point(0, 10)),
                List.of(new Segment(new Point(5, 0), new Point(5, 3)),
                        new Segment(new Point(5, 7), new Point(5, 10))),
                0.3,
                new Point(2, 5),
                new Point(8, 5),
                List.of(new FieldLayout.Material("M1", new Point(3, 2), new Point(7, 2)),
                        new FieldLayout.Material("M2", new Point(3, 8), new Point(7, 8)),
                        new FieldLayout.Material("M3", new Point(2, 5), new Point(8, 5))),
                List.of(new Point(7, 5), new Point(8, 8)),
                10,
                10);
    }
}
