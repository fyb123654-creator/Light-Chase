package com.lightchase.server;

import com.lightchase.contracts.MatchInit;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.v2.ActionResult;
import com.lightchase.contracts.v2.MatchEngine;
import com.lightchase.contracts.v2.PlayerView;
import com.lightchase.data.V2DataFiles;
import com.lightchase.game.V2EngineFactory;
import org.junit.Before;
import org.junit.Test;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class V2MatchRuntimeTest {

    private V2DataFiles data;
    private MatchInit init;
    private MatchEngine engine;
    private V2MatchRuntime runtime;

    @Before
    public void setUp() {
        data = V2DataFiles.bundled();
        init = new MatchInit("m-1", "police-1", "thief-1");
        engine = new V2EngineFactory().create(data.map, data.rules, init);
        runtime = new V2MatchRuntime(engine, init, data.rules.tickRate(), 1000);
    }

    @Test
    public void inputValidationDistinguishesPoliceAndThiefConstraints() {
        // Police valid input with aimRad
        assertNull(runtime.input("police-1", 1, 1.0, 0.0, Math.PI, false, null, 1000));
        // Police cannot drop
        assertEquals("INVALID_ACTION", runtime.input("police-1", 2, 0.0, 0.0, 0.0, false, 1L, 1010));
        // Police invalid aimRad
        assertEquals("INVALID_INPUT", runtime.input("police-1", 2, 0.0, 0.0, 7.0, false, null, 1010));

        // Thief valid input without aimRad
        assertNull(runtime.input("thief-1", 1, 0.5, 0.5, null, true, null, 1000));
        // Thief cannot aim
        assertEquals("INVALID_INPUT", runtime.input("thief-1", 2, 0.0, 0.0, 1.0, false, null, 1010));
        // Thief can drop with monotonic dropId
        assertNull(runtime.input("thief-1", 3, 0.0, 0.0, null, false, 10L, 1020));

        // Stale input rejected
        assertEquals("STALE_INPUT", runtime.input("thief-1", 3, 0.0, 0.0, null, false, null, 1030));
    }

    @Test
    public void useItemDeduplicationAndStaleDetection() {
        // Enqueue first action
        assertNull(runtime.action("thief-1", 1, 0, "shield-1"));

        // Duplicate in flight (same tick)
        assertEquals("PENDING_MERGED", runtime.action("thief-1", 1, 0, "shield-1"));

        // Duplicate with different expected item is rejected
        assertEquals("ACTION_ID_REUSED", runtime.action("thief-1", 1, 0, "shield-2"));

        // Pump a step to execute the action (at 30Hz, >= 34ms buys a tick)
        runtime.pump(1040, (step, views) -> {
            assertNotNull(views.get("police-1"));
            assertNotNull(views.get("thief-1"));
        });

        // Now action 1 is cached. Calling with identical arguments returns cached ActionResult
        Object cached = runtime.action("thief-1", 1, 0, "shield-1");
        assertTrue(cached instanceof ActionResult);
        assertEquals(1L, ((ActionResult) cached).actionId());

        // Calling with same actionId but different arguments returns ACTION_ID_REUSED
        assertEquals("ACTION_ID_REUSED", runtime.action("thief-1", 1, 1, "shield-1"));

        // Action with smaller ID than highest seen that is not in cache returns STALE_ACTION
        // Let's add action 5
        assertNull(runtime.action("thief-1", 5, 0, "shield-1"));
        // Now action 4 is <= highest seen (5) and not in cache
        assertEquals("STALE_ACTION", runtime.action("thief-1", 4, 0, "shield-1"));
    }

    @Test
    public void leaseExpiryInjectsNeutralCommand() {
        runtime.input("police-1", 1, 1.0, 0.0, 0.0, false, null, 1000);

        // Step within lease
        runtime.pump(1100, (step, views) -> {});

        // Advance beyond 250ms lease without new input
        AtomicReference<PlayerView> policeView = new AtomicReference<>();
        runtime.pump(1300, (step, views) -> {
            policeView.set(views.get("police-1"));
        });

        assertNotNull(policeView.get());
        assertEquals(1300, policeView.get().serverTimeMs());
    }

    @Test
    public void abortEndsMatchCleanly() {
        MatchResult res = runtime.abort();
        assertNotNull(res);
        assertEquals("m-1", res.matchId);
        assertNotNull(runtime.getResult());

        // After match end, input and action return INVALID_PHASE
        assertEquals("INVALID_PHASE", runtime.input("police-1", 10, 0, 0, 0.0, false, null, 2000));
        assertEquals("INVALID_PHASE", runtime.action("thief-1", 10, 0, "item"));
    }
}
