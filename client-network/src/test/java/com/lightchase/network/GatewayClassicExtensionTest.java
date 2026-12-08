package com.lightchase.network;

import com.lightchase.contracts.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.*;
import static org.junit.Assert.*;

/** Verifies WebSocketClientGateway classic v2 extensions: AIM input, useItem lifecycle, and PUBLIC_EVENT. */
public class GatewayClassicExtensionTest {
    private final WireCodec codec = new WireCodec();
    private final AtomicLong clock = new AtomicLong(1000);
    private final BlockingQueue<ActionStatus> actions = new LinkedBlockingQueue<>();
    private final BlockingQueue<PublicEvent> events = new LinkedBlockingQueue<>();
    private final BlockingQueue<ControlStatus> controls = new LinkedBlockingQueue<>();
    private final BlockingQueue<GatewayError> errors = new LinkedBlockingQueue<>();
    private final BlockingQueue<RoomState> rooms = new LinkedBlockingQueue<>();
    private final BlockingQueue<ConnectionStatus> states = new LinkedBlockingQueue<>();
    private ClientGatewayHealthTest.MockPeerServer peer;
    private WebSocketClientGateway gateway;
    private long serverSeq = 20;
    private long roomRev = 1;

    @Before
    public void setUp() throws Exception {
        peer = new ClientGatewayHealthTest.MockPeerServer();
        peer.start();
        assertTrue(peer.started.await(5, TimeUnit.SECONDS));
        gateway = new WebSocketClientGateway(clock::get, 1000, 3000, 5000, 250, 50);
        gateway.connect(new ConnectionOptions("127.0.0.1", peer.getPort(), "TEST", "test",
                "map-hash-v1", "config-hash-v1"), new ClientGatewayHealthTest.TestListener() {
            @Override public void onControl(ControlStatus status) { controls.add(status); }
            @Override public void onConnection(ConnectionStatus status) { states.add(status); }
            @Override public void onRoom(RoomState state) { rooms.add(state); }
            @Override public void onAction(ActionStatus status) { actions.add(status); }
            @Override public void onEvent(PublicEvent event) { events.add(event); }
            @Override public void onError(GatewayError error) { errors.add(error); }
        });
        WireCodec.Message hello = peer.pollMessage(5, TimeUnit.SECONDS);
        assertNotNull(hello);
        peer.sendWelcome(hello.requestId, "map-hash-v1", "config-hash-v1");
        WireCodec.Message join = peer.pollMessage(5, TimeUnit.SECONDS);
        assertNotNull(join);
        peer.sendAck(join.requestId, "JOIN_ROOM");
        sendRoom(RoomPhase.LOBBY, null, Role.POLICE);
    }

    @After
    public void tearDown() throws Exception {
        if (gateway != null) gateway.close();
        if (peer != null) peer.stop(1000);
    }

    @Test
    public void policeAimRadIsSentOnPulseAndPreservedUntilFlushedWhileThiefAlwaysSendsNull() throws Exception {
        startMatch("m-1", Role.POLICE);
        drainPeerInputs();

        // Non-null aimRad followed immediately by null before the 50ms pulse must still flush the angle.
        gateway.submitInput(new InputFrame(1, 0, Math.PI, false, false));
        gateway.submitInput(new InputFrame(1, 0, null, false, false));
        clock.addAndGet(50);
        gateway.pulse();

        WireCodec.Message first = nextInput();
        assertEquals(Math.PI, first.body.get("aimRad").getAsDouble(), 1e-9);
        assertEquals(1.0, first.body.get("moveX").getAsDouble(), 1e-9);

        // Next pulse without a new aimRad sends null; lease expiry also sends aimRad=null.
        clock.addAndGet(50);
        gateway.pulse();
        WireCodec.Message second = nextInput();
        assertTrue(second.body.get("aimRad").isJsonNull());

        clock.addAndGet(200);
        gateway.pulse();
        WireCodec.Message expired = nextInput();
        assertTrue(expired.body.get("aimRad").isJsonNull());
        assertEquals(0.0, expired.body.get("moveX").getAsDouble(), 1e-9);

        // Switch to THIEF in new match: any non-null aimRad passed to gateway is stripped to null.
        sendRoom(RoomPhase.FINISHED, "m-1", Role.POLICE);
        sendRoom(RoomPhase.LOBBY, null, Role.THIEF);
        startMatch("m-2", Role.THIEF);
        drainPeerInputs();

        gateway.submitInput(new InputFrame(0, 1, 1.25, false, false));
        clock.addAndGet(50);
        gateway.pulse();
        WireCodec.Message thiefInput = nextInput();
        assertTrue(thiefInput.body.get("aimRad").isJsonNull());
    }

    @Test
    public void useItemPreconditionsRejectWithoutSendingOrAllocatingActionId() throws Exception {
        // Not RUNNING (LOBBY) -> INVALID_PHASE, no action emitted or sent.
        gateway.useItem(0, "S1");
        GatewayError phaseErr = errors.poll(2, TimeUnit.SECONDS);
        assertNotNull(phaseErr);
        assertEquals("INVALID_PHASE", phaseErr.code);
        assertNull(actions.poll(50, TimeUnit.MILLISECONDS));

        startMatch("m-1", Role.THIEF);
        gateway.useItem(2, "S1");
        assertEquals("INVALID_INPUT", errors.poll(2, TimeUnit.SECONDS).code);
        gateway.useItem(0, "  ");
        assertEquals("INVALID_INPUT", errors.poll(2, TimeUnit.SECONDS).code);

        // Valid call after rejected ones must still start at actionId=1.
        gateway.useItem(0, "S1");
        ActionStatus pending = actions.poll(2, TimeUnit.SECONDS);
        assertNotNull(pending);
        assertEquals(1, pending.actionId);
        assertEquals(ActionState.PENDING, pending.state);
        assertNull(pending.code);
        assertNull(pending.appliedTick);

        WireCodec.Message wire = nextMessage("USE_ITEM");
        assertEquals("a:1", wire.requestId);
        assertEquals("m-1", wire.matchId);
        assertEquals(1L, WireCodec.integer(wire.body, "actionId"));
        assertEquals(0L, WireCodec.integer(wire.body, "slot"));
        assertEquals("S1", WireCodec.string(wire.body, "expectedItemId"));
    }

    @Test
    public void actionResultCompletesOnceAndDoesNotTriggerOnControl() throws Exception {
        startMatch("m-1", Role.THIEF);
        controls.clear();

        gateway.useItem(0, "S1");
        gateway.useItem(1, "S2");
        assertEquals(ActionState.PENDING, actions.poll(2, TimeUnit.SECONDS).state);
        assertEquals(ActionState.PENDING, actions.poll(2, TimeUnit.SECONDS).state);
        assertNotNull(nextMessage("USE_ITEM"));
        assertNotNull(nextMessage("USE_ITEM"));

        peer.conn.send(codec.encode("ACTION_RESULT", ++serverSeq, "a:1", "m-1",
                new ActionResult("m-1", 1, 0, "S1", true, "OK", 120)));
        // Duplicate ACTION_RESULT must not re-fire onAction.
        peer.conn.send(codec.encode("ACTION_RESULT", ++serverSeq, "a:1", "m-1",
                new ActionResult("m-1", 1, 0, "S1", true, "OK", 120)));
        // Matching ERROR for action 2 fails only action 2 without failing other slots.
        peer.conn.send(codec.encode("ERROR", ++serverSeq, "a:2", "m-1",
                ProtocolContractTest.fields("code", "STALE_ACTION", "message", "Stale", "fatal", false)));

        ActionStatus ok = actions.poll(2, TimeUnit.SECONDS);
        assertNotNull(ok);
        assertEquals(1, ok.actionId);
        assertEquals(ActionState.SUCCEEDED, ok.state);
        assertEquals("OK", ok.code);
        assertEquals(Long.valueOf(120), ok.appliedTick);

        ActionStatus failed = actions.poll(2, TimeUnit.SECONDS);
        assertNotNull(failed);
        assertEquals(2, failed.actionId);
        assertEquals(ActionState.FAILED, failed.state);
        assertEquals("STALE_ACTION", failed.code);
        assertNull(failed.appliedTick);

        assertNull(actions.poll(100, TimeUnit.MILLISECONDS));
        assertTrue(controls.isEmpty());
    }

    @Test
    public void actionTimesOutAtFiveSecondsAndClosesWhileCancellingOtherActions() throws Exception {
        startMatch("m-1", Role.THIEF);
        gateway.useItem(0, "S1");
        assertEquals(ActionState.PENDING, actions.poll(2, TimeUnit.SECONDS).state);

        clock.addAndGet(2000);
        gateway.useItem(1, "S2");
        assertEquals(ActionState.PENDING, actions.poll(2, TimeUnit.SECONDS).state);

        // At +3000ms (total 5000ms for action 1), action 1 times out and closes gateway, cancelling action 2.
        clock.addAndGet(3000);
        gateway.pulse();

        ActionStatus first = actions.poll(2, TimeUnit.SECONDS);
        ActionStatus second = actions.poll(2, TimeUnit.SECONDS);
        assertNotNull(first);
        assertNotNull(second);
        assertEquals(1, first.actionId);
        assertEquals(ActionState.TIMED_OUT, first.state);
        assertEquals("ACTION_TIMEOUT", first.code);
        assertNull(first.appliedTick);

        assertEquals(2, second.actionId);
        assertEquals(ActionState.CANCELLED, second.state);
        assertEquals("CONNECTION_CLOSED", second.code);
        assertNull(second.appliedTick);
        assertEquals("ACTION_TIMEOUT", errors.poll(2, TimeUnit.SECONDS).code);
    }

    @Test
    public void newMatchCancelsUnfinishedActionsAndResetsActionSequence() throws Exception {
        startMatch("m-1", Role.THIEF);
        gateway.useItem(0, "S1");
        assertEquals(1, actions.poll(2, TimeUnit.SECONDS).actionId);
        assertNotNull(nextMessage("USE_ITEM"));

        sendRoom(RoomPhase.FINISHED, "m-1", Role.THIEF);
        sendRoom(RoomPhase.LOBBY, null, Role.THIEF);
        ActionStatus cancelled = actions.poll(2, TimeUnit.SECONDS);
        assertNotNull(cancelled);
        assertEquals(ActionState.CANCELLED, cancelled.state);
        assertEquals("CONNECTION_CLOSED", cancelled.code);

        startMatch("m-2", Role.THIEF);
        gateway.useItem(0, "S1");
        ActionStatus fresh = actions.poll(2, TimeUnit.SECONDS);
        assertEquals("m-2", fresh.matchId);
        assertEquals(1, fresh.actionId);
    }

    @Test
    public void publicEventIsForwardedOncePerEventId() throws Exception {
        startMatch("m-1", Role.POLICE);
        PublicEvent ev = new PublicEvent("T1", PublicEventType.PORTAL_STARTED, "m-1", 400, "P1", "T1");
        peer.conn.send(codec.encode("PUBLIC_EVENT", ++serverSeq, null, "m-1", ev));
        peer.conn.send(codec.encode("PUBLIC_EVENT", ++serverSeq, null, "m-1", ev));

        PublicEvent received = events.poll(2, TimeUnit.SECONDS);
        assertNotNull(received);
        assertEquals("T1", received.eventId);
        assertEquals("P1", received.portalId);
        assertNull(events.poll(100, TimeUnit.MILLISECONDS));
    }

    private void startMatch(String matchId, Role role) throws Exception {
        sendRoom(RoomPhase.COUNTDOWN, null, role);
        sendRoom(RoomPhase.RUNNING, matchId, role);
    }

    private void sendRoom(RoomPhase phase, String matchId, Role role) throws Exception {
        boolean active = phase != RoomPhase.LOBBY;
        Role other = role == Role.POLICE ? Role.THIEF : Role.POLICE;
        List<RoomPlayer> players = Arrays.asList(
                new RoomPlayer("p-1", role, active, "CONNECTED", false),
                new RoomPlayer("p-2", other, active, "CONNECTED", false));
        RoomState room = new RoomState("TEST", roomRev++, phase, "test-room", "map-hash-v1", "config-hash-v1",
                matchId, phase == RoomPhase.COUNTDOWN ? 3000 : 0, players);
        peer.conn.send(codec.encode("ROOM_STATE", ++serverSeq, null, null, room));
        assertNotNull(rooms.poll(2, TimeUnit.SECONDS));
    }

    private WireCodec.Message nextMessage(String type) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < deadline) {
            WireCodec.Message m = peer.pollMessage(100, TimeUnit.MILLISECONDS);
            if (m != null && type.equals(m.type)) return m;
        }
        fail("Expected message type: " + type);
        return null;
    }

    private WireCodec.Message nextInput() throws Exception {
        return nextMessage("INPUT");
    }

    private void drainPeerInputs() throws Exception {
        while (peer.pollMessage(20, TimeUnit.MILLISECONDS) != null) {
            // drain
        }
    }
}
