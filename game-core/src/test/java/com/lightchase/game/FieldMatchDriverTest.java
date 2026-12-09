package com.lightchase.game;

import com.lightchase.contracts.Protection;
import com.lightchase.contracts.Role;
import com.lightchase.game.field.FieldLayout;
import com.lightchase.game.field.FieldMatchWorld.Point;
import com.lightchase.game.field.FieldMatchWorld.Segment;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class FieldMatchDriverTest {

    private FieldLayout layout(boolean wall) {
        return new FieldLayout(
                "FIELD-TEST",
                List.of(new Point(0, 0), new Point(10, 0), new Point(10, 10), new Point(0, 10)),
                wall ? List.of(new Segment(new Point(5, 0), new Point(5, 10))) : List.of(),
                0.3,
                new Point(2, 5),
                new Point(4, 5),
                List.of(),
                List.of(),
                10,
                10);
    }

    @Test
    public void fieldDriverUsesSameMarkingAndProtectionCore() {
        FieldMatchDriver driver = new FieldMatchDriver(
                layout(false), TestMaps.rules(5400, 40, 45, 30), TestMaps.init());
        for (long tick = 1; tick <= 40; tick++) {
            driver.step(tick,
                    FieldMatchDriver.Pose.valid(2, 5, 0),
                    FieldMatchDriver.Pose.valid(4, 5, 0),
                    false, false, false, null, List.of());
        }
        assertEquals(1, driver.viewFor("p").marks);
        assertEquals(Protection.INVISIBLE, driver.viewFor("t").thief.protection);
    }

    @Test
    public void wallBlocksTheSameBeam() {
        FieldMatchDriver driver = new FieldMatchDriver(
                layout(true), TestMaps.rules(5400, 40, 45, 30), TestMaps.init());
        for (long tick = 1; tick <= 40; tick++) {
            driver.step(tick,
                    FieldMatchDriver.Pose.valid(2, 5, 0),
                    FieldMatchDriver.Pose.valid(7, 5, 0),
                    false, false, false, null, List.of());
        }
        assertEquals(0, driver.viewFor("p").marks);
        assertEquals(Protection.NORMAL, driver.viewFor("t").thief.protection);
    }

    @Test
    public void invalidPoseKeepsLastValidPosition() {
        FieldMatchDriver driver = new FieldMatchDriver(
                layout(false), TestMaps.rules(5400), TestMaps.init());
        driver.step(1,
                FieldMatchDriver.Pose.valid(2, 5, 0),
                FieldMatchDriver.Pose.valid(4, 5, 0),
                false, false, false, null, List.of());
        double x = driver.viewFor("p").self.x;
        driver.step(2,
                FieldMatchDriver.Pose.invalid(),
                FieldMatchDriver.Pose.valid(4, 5, 0),
                false, false, false, null, List.of());
        assertEquals(x, driver.viewFor("p").self.x, 0.0);
        assertNotNull(driver.viewFor("p").self);
        assertTrue(driver.result() == null);
    }
}
