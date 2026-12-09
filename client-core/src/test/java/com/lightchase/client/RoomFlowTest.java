package com.lightchase.client;

import com.lightchase.contracts.GameMode;
import com.lightchase.contracts.RoomInfo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The V3 room-entry rules: the host picks a mode and creates the room, a joiner can only type the
 * room number, and the server's {@code ROOM_INFO} is what decides mode/host and therefore which
 * match page is shown. CLASSIC rooms must keep the classic grid page.
 */
public class RoomFlowTest {

    private static final String HOST_ID = "host-player";
    private static final String JOINER_ID = "join-player";

    // ------------------------------------------------------------------ mode choice

    @Test
    public void theHostStartsOnClassicAndCanToggleToRealWorld() {
        RoomFlow flow = new RoomFlow();
        assertEquals(GameMode.CLASSIC, flow.selectedMode());
        assertEquals("GAME MODE  CLASSIC", flow.gameModeLabel());

        flow.toggleMode();
        assertEquals(GameMode.REAL_WORLD, flow.selectedMode());
        assertEquals("GAME MODE  REAL_WORLD", flow.gameModeLabel());

        flow.toggleMode();
        assertEquals("a second toggle comes back to CLASSIC", GameMode.CLASSIC, flow.selectedMode());
    }

    // ------------------------------------------------------------------ create

    @Test
    public void creatingASendsTheChosenModeToTheServerExactlyOnce() {
        RoomFlow flow = new RoomFlow();
        flow.selectMode(GameMode.REAL_WORLD);
        flow.armCreate();
        assertTrue("CREATE ROOM must be armed before connect()", flow.creating());

        RecordingGateway gateway = new RecordingGateway();
        assertTrue("the arming request must be forwarded after connect()",
                flow.requestCreateAfterConnect(gateway));
        assertEquals(1, gateway.createRoomRequests.size());
        assertEquals("the server must create a REAL_WORLD room",
                GameMode.REAL_WORLD, gateway.createRoomRequests.get(0));
        assertFalse("a second connect must not create two rooms",
                flow.requestCreateAfterConnect(gateway));
        assertEquals(1, gateway.createRoomRequests.size());
        assertEquals("no room number is invented on the client", null, flow.roomId());
    }

    @Test
    public void joiningNeverCreatesARoom() {
        RoomFlow flow = new RoomFlow();
        flow.selectMode(GameMode.REAL_WORLD);
        flow.armJoin("123456");

        RecordingGateway gateway = new RecordingGateway();
        assertFalse("JOIN is not CREATE", flow.requestCreateAfterConnect(gateway));
        assertTrue(gateway.createRoomRequests.isEmpty());
        assertEquals("the typed number survives the join path", "123456", flow.joinRoomIdOrNull());
    }

    @Test
    public void theTypedRoomNumberIsNormalisedLikeTheServer() {
        RoomFlow flow = new RoomFlow();
        flow.armJoin("  a1b2 ");
        assertEquals("A1B2", flow.joinRoomIdOrNull());
        flow.armJoin("123456");
        assertEquals("123456", flow.joinRoomIdOrNull());
        flow.armJoin("");
        assertNull(flow.joinRoomIdOrNull());
        flow.armJoin("   ");
        assertNull(flow.joinRoomIdOrNull());
        flow.armJoin("toolong99");
        assertNull("1-8 characters only", flow.joinRoomIdOrNull());
        flow.armJoin("12-34");
        assertNull("letters and digits only", flow.joinRoomIdOrNull());
    }

    // ------------------------------------------------------------------ room info

    @Test
    public void roomInfoStoresTheServersModeAndHost() {
        RoomFlow flow = new RoomFlow();
        flow.onRoomInfo(new RoomInfo("482915", GameMode.REAL_WORLD, HOST_ID));

        assertEquals("the six-digit room number comes from the server", "482915", flow.roomId());
        assertEquals(HOST_ID, flow.hostPlayerId());
        assertEquals(GameMode.REAL_WORLD, flow.roomMode());
        assertTrue(flow.isHost(HOST_ID));
        assertFalse(flow.isHost(JOINER_ID));
    }

    @Test
    public void aJoinerSeesTheRoomsModeEvenThoughTheyPickedNothing() {
        RoomFlow joiner = new RoomFlow();
        assertEquals("a joiner's local default is only a placeholder", GameMode.CLASSIC,
                joiner.selectedMode());
        joiner.armJoin("482915");
        joiner.onRoomInfo(new RoomInfo("482915", GameMode.REAL_WORLD, HOST_ID));

        assertEquals("the announced mode overrules the local default",
                GameMode.REAL_WORLD, joiner.roomMode());
        assertTrue("the joining player must route into the field page", joiner.fieldMatch());
        assertTrue("the joining player must see who hosts the room",
                joiner.lobbyModeLabel(JOINER_ID).contains("HOST OPPONENT"));
        assertEquals("MODE  REAL_WORLD  \u00b7  HOST YOU",
                joiner.lobbyModeLabel(HOST_ID));
    }

    // ------------------------------------------------------------------ routing

    @Test
    public void realWorldRoomsRouteToTheFieldPresentation() {
        RoomFlow flow = new RoomFlow();
        flow.onRoomInfo(new RoomInfo("111111", GameMode.REAL_WORLD, HOST_ID));
        assertEquals(RoomFlow.MatchPresentation.FIELD, flow.presentation());
        assertTrue(flow.fieldMatch());
    }

    @Test
    public void classicRoomsKeepTheClassicGridPresentation() {
        RoomFlow flow = new RoomFlow();
        flow.onRoomInfo(new RoomInfo("222222", GameMode.CLASSIC, HOST_ID));
        assertEquals("a CLASSIC room must keep the classic match page",
                RoomFlow.MatchPresentation.CLASSIC_GRID, flow.presentation());
        assertFalse(flow.fieldMatch());

        // No mode on the wire at all (the pre-V3 classic room): classic grid is the safe default.
        assertEquals(RoomFlow.MatchPresentation.CLASSIC_GRID, RoomFlow.presentationOf(null));
        RoomFlow classicJoin = new RoomFlow();
        classicJoin.armJoin("DEMO");
        assertFalse("a classic JOIN_ROOM room never becomes a field page",
                classicJoin.fieldMatch());
        assertEquals("MODE  CLASSIC", classicJoin.lobbyModeLabel(JOINER_ID));
    }

    @Test
    public void aRealWorldCreatePreviewsTheFieldPageBeforeTheServerAnswers() {
        RoomFlow flow = new RoomFlow();
        flow.selectMode(GameMode.REAL_WORLD);
        flow.armCreate();
        assertTrue("the selection previews the route while the room is being created",
                flow.fieldMatch());
        // The server's word then either confirms it or (in a classic room) overrides it.
        flow.onRoomInfo(new RoomInfo("333333", GameMode.REAL_WORLD, HOST_ID));
        assertTrue(flow.fieldMatch());
    }

    // ------------------------------------------------------------------ lifecycle

    @Test
    public void aNewSessionDropsTheRoomTruthButKeepsTheChosenMode() {
        RoomFlow flow = new RoomFlow();
        flow.selectMode(GameMode.REAL_WORLD);
        flow.armCreate();
        flow.onRoomInfo(new RoomInfo("482915", GameMode.REAL_WORLD, HOST_ID));

        flow.clearSession();
        assertNull("the next session has no room yet", flow.roomInfo());
        assertNull(flow.roomId());
        assertFalse(flow.creating());
        assertEquals("the picked mode is remembered for the reconnect form",
                GameMode.REAL_WORLD, flow.selectedMode());
    }
}
