package com.lightchase.server;

import com.lightchase.contracts.FieldIntentBody;
import com.lightchase.contracts.FieldPoseBody;
import com.lightchase.contracts.MatchInit;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.ResultReason;
import com.lightchase.data.DataFiles;
import com.lightchase.game.FieldMatchDriver;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MatchRuntimeFieldTest {

    private final DataFiles data = DataFiles.bundled();

    @Test
    public void fieldRuntimeStepsFromPosesAndSharedViews() throws Exception {
        MatchInit init = new MatchInit("field-match", "p", "t");
        long now = 1_000L;
        MatchRuntime runtime = new MatchRuntime(
                new FieldMatchDriver(FieldDemoLayout.create(), data.rules, init),
                init, data.rules.tickRate, now);
        assertNull(runtime.fieldPose("p", new FieldPoseBody(2, 5, 0, true), now));
        assertNull(runtime.fieldPose("t", new FieldPoseBody(8, 5, 0, true), now));
        assertEquals("INVALID_ACTION",
                runtime.fieldIntent("p", new FieldIntentBody(true, true, false, null)));
        assertNull(runtime.fieldIntent("t", new FieldIntentBody(true, true, false, null)));

        AtomicReference<MatchResult> result = new AtomicReference<>();
        runtime.pump(now + 100, step -> {
            if (step.result != null) result.set(step.result);
        });
        PlayerView view = runtime.viewFor("p", now + 100);
        assertNotNull(view);
        assertTrue(view.tick > 0);
        assertTrue(view.remainingTicks > 0);
        assertNull(result.get());
        MatchResult aborted = runtime.abort();
        assertNotNull(aborted);
        assertEquals(ResultReason.SERVER_ABORTED, aborted.reason);
    }
}
