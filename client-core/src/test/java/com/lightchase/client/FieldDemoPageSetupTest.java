package com.lightchase.client;

import com.lightchase.client.field.SimulatedFieldPoseSource;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomMember;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.RoomSnapshot;
import com.lightchase.contracts.field.FieldDrawPreview;
import com.lightchase.contracts.field.FieldPreviewStage;
import com.lightchase.contracts.field.FieldSetupStage;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.field.PointM;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class FieldDemoPageSetupTest {
    // Probe inside both tool keys and the separate bottom-right confirmation.
    private static final float BOUNDARY_SLOT = 124f;
    private static final float BOUNDARY_Y = 598f;
    private static final float WALL_SLOT = 1156f;
    private static final float WALL_Y = 598f;
    private static final float CONFIRM_SLOT = 1094f;
    private static final float CONFIRM_Y = 76f;

    @Test
    public void drawerUsesThreeSlotsToPublishOneRevisionedMap() {
        FieldDemoPage page = new FieldDemoPage();
        page.updateNetworkSetup(room(1, FieldSetupStage.BOUNDARY_DRAWING), "host");
        tap(page, 550f, 270f);
        assertNull(page.takePreviewToSend(1000, 1));

        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 45); // even a long first hold can only start the walk
        tap(page, 550f, 270f);
        tap(page, 748f, 270f);
        tap(page, 748f, 430f);
        tap(page, 550f, 430f);
        tap(page, 550f, 270f);
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 21);
        assertNull(page.takeConfirmStage());
        hold(page, CONFIRM_SLOT, CONFIRM_Y, 22);
        assertNull(page.takeConfirmStage());
        assertEquals(FieldPreviewStage.WALL, page.takeEditStage());
        assertEquals(4, page.takePreviewToSend(1000, 1).trail().size());

        page.updateNetworkSetup(room(1, FieldSetupStage.BOUNDARY_CONFIRMING), "host");
        hold(page, CONFIRM_SLOT, CONFIRM_Y, 22);
        assertNull(page.takeConfirmStage());
        page.updateNetworkSetup(room(2, FieldSetupStage.WALL_DRAWING), "host");
        hold(page, WALL_SLOT, WALL_Y, 22);
        tap(page, 610f, 350f);
        tap(page, 660f, 350f);
        hold(page, WALL_SLOT, WALL_Y, 22);      // FINISH saves the pass
        hold(page, CONFIRM_SLOT, CONFIRM_Y, 22);
        assertEquals(FieldPreviewStage.WALL, page.takeConfirmStage().stage());

        page.updateNetworkSetup(room(3, FieldSetupStage.READY), "host");
        FieldDemoPage.MapSubmission map = page.takeSubmitRequest();
        assertNotNull(map);
        assertEquals(3, map.baseFieldRevision);
        assertEquals(4, map.draft.boundary().size());
        assertEquals(1, map.draft.walls().size());
        page.updateNetworkSetup(room(3, FieldSetupStage.READY), "host");
        assertNull(page.takeSubmitRequest());
    }

    @Test
    public void peerCanConfirmButCannotDrawOrPublish() {
        FieldDemoPage page = new FieldDemoPage();
        page.updateNetworkSetup(room(1, FieldSetupStage.BOUNDARY_DRAWING), "peer");
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        tap(page, 550f, 270f);
        hold(page, CONFIRM_SLOT, CONFIRM_Y, 22);
        assertNull(page.takePreviewToSend(1000, 1));
        assertNull(page.takeConfirmStage());
        page.updateNetworkSetup(room(2, FieldSetupStage.WALL_DRAWING), "peer");
        hold(page, CONFIRM_SLOT, CONFIRM_Y, 22);
        assertNull(page.takeConfirmStage());
        assertNull(page.takeEditStage());
        page.updateNetworkSetup(room(2, FieldSetupStage.WALL_CONFIRMING), "peer");
        hold(page, CONFIRM_SLOT, CONFIRM_Y, 22);
        assertEquals(FieldPreviewStage.WALL, page.takeConfirmStage().stage());
        page.updateNetworkSetup(room(3, FieldSetupStage.READY), "peer");
        assertNull(page.takeSubmitRequest());
    }

    @Test
    public void trackedWalkSamplesOnlyAfterStartAndIgnoresLostTracking() {
        FieldDemoPage page = new FieldDemoPage();
        SimulatedFieldPoseSource source = new SimulatedFieldPoseSource(0);
        page.usePoseSource(source);
        page.updateNetworkSetup(room(7, FieldSetupStage.BOUNDARY_DRAWING), "host");
        source.placeAt(2, 3);
        frame(page, 0, 0, false, false);
        assertNull(page.takePreviewToSend(1000, 7));
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        source.placeAt(4, 5);
        frame(page, 0, 0, false, false);
        source.loseTracking();
        frame(page, 0, 0, false, false);
        FieldDrawPreview preview = page.takePreviewToSend(1000, 7);
        assertEquals(List.of(new PointM(2, 3), new PointM(4, 5)), preview.trail());
        assertEquals(7, preview.fieldRevision());
    }

    @Test
    public void panningAndPinchingNeverAddManualPoints() {
        FieldDemoPage page = new FieldDemoPage();
        page.updateNetworkSetup(room(1, FieldSetupStage.BOUNDARY_DRAWING), "host");
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        page.canvasTouchDown(550, 270, 0);
        page.canvasTouchDragged(650, 330, 0);
        page.canvasTouchUp(650, 330, 0);
        page.canvasTouchDown(550, 270, 0);
        page.canvasTouchDown(650, 350, 1);
        page.canvasTouchDragged(520, 260, 0);
        page.canvasTouchDragged(690, 400, 1);
        page.canvasTouchUp(690, 400, 1);
        page.canvasTouchUp(520, 260, 0);
        frame(page, 520, 260, false, false);
        assertNull(page.takePreviewToSend(1000, 1));
        tap(page, 520f, 260f);
        assertEquals(1, page.takePreviewToSend(1100, 1).trail().size());
    }

    @Test
    public void eachQuickTapIsRetainedWhenSeveralLandInOneFrame() {
        FieldDemoPage page = new FieldDemoPage();
        page.updateNetworkSetup(room(1, FieldSetupStage.BOUNDARY_DRAWING), "host");
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        touch(page, 550, 270);
        touch(page, 748, 270);
        touch(page, 748, 430);
        touch(page, 550, 430);
        touch(page, 550, 270);
        frame(page, 550, 270, false, false);
        assertEquals(5, page.takePreviewToSend(1000, 1).trail().size());
    }

    @Test
    public void cancelledRedrawRestoresThePeerPreviewAndWallsDoesNotVote() {
        FieldDemoPage page = withBoundary();
        var before = page.takePreviewToSend(1000, 1);
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        assertTrue(page.takePreviewToSend(1200, 1).trail().isEmpty());
        tap(page, 400, 350);
        hold(page, WALL_SLOT, WALL_Y, 22); // Cancel
        assertEquals(before, page.takePreviewToSend(1500, 1));
        settle(page);
        tap(page, CONFIRM_SLOT, CONFIRM_Y);
        assertNull(page.takeConfirmStage());
        assertEquals(FieldPreviewStage.WALL, page.takeEditStage());
        tap(page, CONFIRM_SLOT, CONFIRM_Y);
        assertNull(page.takeConfirmStage());
        assertNull(page.takeEditStage());
        page.updateNetworkSetup(room(2, FieldSetupStage.WALL_DRAWING), "host");
        assertEquals(0, page.confirmedTally());
    }

    @Test
    public void discardThenSelectDeselectAndRemoveAnEntirePolyline() {
        FieldDemoPage page = withBoundary();
        page.updateNetworkSetup(room(2, FieldSetupStage.WALL_DRAWING), "host");
        hold(page, WALL_SLOT, WALL_Y, 22);
        tap(page, 580, 320);
        tap(page, 660, 320);
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22); // discard
        assertTrue(page.takePreviewToSend(1500, 2).trail().isEmpty());
        hold(page, WALL_SLOT, WALL_Y, 22);
        tap(page, 580, 320);
        tap(page, 660, 320);
        tap(page, 660, 410);
        hold(page, WALL_SLOT, WALL_Y, 22);
        assertEquals(3, page.takePreviewToSend(1700, 2).trail().size());
        tap(page, 600, 320);
        // During its fade-out Confirm must neither submit nor pass a tap to the canvas.
        tap(page, CONFIRM_SLOT, CONFIRM_Y);
        assertNull(page.takeConfirmStage());
        tap(page, 600, 320);
        settle(page);
        tap(page, 660, 400);
        hold(page, WALL_SLOT, WALL_Y, 22);
        assertTrue(page.takePreviewToSend(1900, 2).trail().isEmpty());
        page.updateNetworkSetup(room(3, FieldSetupStage.READY), "host");
        assertTrue(page.takeSubmitRequest().draft.walls().isEmpty());
        assertEquals(2, page.confirmedTally());
    }

    @Test
    public void changingALabelMidFadeNeverSwapsVisibleText() {
        FieldSetupControls.Fade<String> fade = new FieldSetupControls.Fade<>();
        for (int i = 0; i < 20; i++) fade.tick("A", .016f);
        for (int i = 0; i < 30; i++) {
            String previous = fade.shown();
            float alpha = fade.alpha();
            fade.tick(i < 4 ? "B" : "C", .016f);
            if (!previous.equals(fade.shown())) assertEquals(0f, fade.alpha(), 0f);
            assertTrue(Math.abs(fade.alpha() - alpha) < .18f);
        }
        assertEquals("C", fade.shown());
    }

    @Test
    public void editStagesAndWithdrawVoteWithoutLosingSavedWalls() {
        FieldDemoPage page = withBoundary();
        settle(page);
        tap(page, CONFIRM_SLOT, CONFIRM_Y);
        assertEquals(FieldPreviewStage.WALL, page.takeEditStage());
        page.updateNetworkSetup(room(2, FieldSetupStage.WALL_DRAWING), "host");
        hold(page, WALL_SLOT, WALL_Y, 22);
        tap(page, 590, 330);
        tap(page, 700, 330);
        hold(page, WALL_SLOT, WALL_Y, 22);
        var saved = page.takePreviewToSend(1800, 2).trail();
        assertEquals(2, saved.size());
        settle(page);
        tap(page, BOUNDARY_SLOT, BOUNDARY_Y);
        assertEquals(FieldPreviewStage.BOUNDARY, page.takeEditStage());
        page.updateNetworkSetup(room(3, FieldSetupStage.BOUNDARY_DRAWING), "host");
        settle(page);
        tap(page, CONFIRM_SLOT, CONFIRM_Y);
        assertEquals(FieldPreviewStage.WALL, page.takeEditStage());
        page.updateNetworkSetup(room(4, FieldSetupStage.WALL_DRAWING), "host");
        settle(page);
        assertEquals(saved, page.takePreviewToSend(2000, 4).trail());
        tap(page, CONFIRM_SLOT, CONFIRM_Y);
        assertEquals(FieldPreviewStage.WALL, page.takeConfirmStage().stage());
        page.updateNetworkSetup(room(4, FieldSetupStage.WALL_CONFIRMING), "host");
        assertEquals(1, page.confirmedTally());
        settle(page);
        tap(page, CONFIRM_SLOT, CONFIRM_Y);
        assertEquals(FieldPreviewStage.WALL, page.takeEditStage());
        assertNull(page.takeConfirmStage());
        page.updateNetworkSetup(room(5, FieldSetupStage.WALL_DRAWING), "host");
        assertEquals(0, page.confirmedTally());
        assertEquals(saved, page.takePreviewToSend(2200, 5).trail());
    }

    @Test
    public void localPreviewAllowsReadyCancelAndBoundaryReturn() {
        FieldDemoPage page = new FieldDemoPage();
        page.debugEnter();
        drawOutline(page);
        settle(page);
        tap(page, CONFIRM_SLOT, CONFIRM_Y);
        assertEquals(0, page.confirmedTally());
        settle(page);
        tap(page, CONFIRM_SLOT, CONFIRM_Y);
        assertEquals(1, page.confirmedTally());
        settle(page);
        tap(page, CONFIRM_SLOT, CONFIRM_Y);
        assertEquals(0, page.confirmedTally());
        settle(page);
        tap(page, BOUNDARY_SLOT, BOUNDARY_Y);
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        assertTrue(page.takePreviewToSend(1000, 1).trail().isEmpty());
    }

    private static FieldDemoPage withBoundary() {
        FieldDemoPage page = new FieldDemoPage();
        page.updateNetworkSetup(room(1, FieldSetupStage.BOUNDARY_DRAWING), "host");
        drawOutline(page);
        return page;
    }

    private static void drawOutline(FieldDemoPage page) {
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        tap(page, 350, 200);
        tap(page, 930, 200);
        tap(page, 930, 520);
        tap(page, 350, 520);
        tap(page, 350, 200);
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
    }

    private static void settle(FieldDemoPage page) {
        for (int i = 0; i < 10; i++) frame(page, 0, 0, false, false);
    }

    private static void hold(FieldDemoPage page, float x, float y, int frames) {
        for (int i = 0; i < 9; i++) frame(page, x, y, false, false);
        for (int i = 0; i < frames; i++) frame(page, x, y, true, false);
        frame(page, x, y, false, false);
    }

    private static void tap(FieldDemoPage page, float x, float y) {
        touch(page, x, y);
        frame(page, x, y, false, false);
    }

    private static void touch(FieldDemoPage page, float x, float y) {
        page.canvasTouchDown(x, y, 0);
        page.canvasTouchUp(x, y, 0);
    }

    private static void frame(FieldDemoPage page, float x, float y, boolean down, boolean multiple) {
        page.layoutCanvas(UiTheme.W, UiTheme.H);
        page.setupInput(x, y, down, multiple, 0.05f);
    }

    private static RoomSnapshot room(long revision, FieldSetupStage stage) {
        return new RoomSnapshot("DEMO", revision, RoomPhase.LOBBY, GameMode.FIELD, "host",
                0, revision, null, null, null, null, null, null, 0, List.of(
                new RoomMember("host", Role.POLICE, true, "CONNECTED", false, null),
                new RoomMember("peer", Role.THIEF, true, "CONNECTED", false, null)), stage, "host");
    }
}
