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
    // Bottom Drafting Dock & Contextual Confirm Pod coordinates on the 1280x720 baseline.
    private static final float BOUNDARY_SLOT = 170f;
    private static final float BOUNDARY_Y = 70f;
    private static final float CANCEL_WALL_SLOT = 350f;
    private static final float CANCEL_WALL_Y = 70f;
    private static final float WALL_SLOT = 434f;
    private static final float SAVE_WALL_SLOT = 578f;
    private static final float WALL_Y = 70f;
    private static final float CONFIRM_SLOT = 1108f;
    private static final float CONFIRM_Y = 70f;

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
        assertEquals(FieldPreviewStage.BOUNDARY, page.takeConfirmStage().stage());
        assertEquals(4, page.takePreviewToSend(1000, 1).trail().size());

        page.updateNetworkSetup(room(1, FieldSetupStage.BOUNDARY_CONFIRMING), "host");
        hold(page, CONFIRM_SLOT, CONFIRM_Y, 22);
        assertNull(page.takeConfirmStage());
        page.updateNetworkSetup(room(2, FieldSetupStage.WALL_DRAWING), "host");
        hold(page, WALL_SLOT, WALL_Y, 22);
        tap(page, 610f, 350f);
        tap(page, 660f, 350f);
        hold(page, SAVE_WALL_SLOT, WALL_Y, 22);
        assertFalse(page.wallModeForTest());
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
        page.updateNetworkSetup(room(1, FieldSetupStage.BOUNDARY_CONFIRMING), "peer");
        hold(page, CONFIRM_SLOT, CONFIRM_Y, 22);
        assertEquals(FieldPreviewStage.BOUNDARY, page.takeConfirmStage().stage());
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
        tap(page, 748f, 430f);
        source.loseTracking();
        frame(page, 0, 0, false, false);
        FieldDrawPreview preview = page.takePreviewToSend(1000, 7);
        assertEquals(List.of(new PointM(2, 3), new PointM(4, 5)), preview.trail());
        assertEquals(7, preview.fieldRevision());
    }

    @Test
    public void startWaitsForTrackingBeforeOpeningThePass() {
        FieldDemoPage page = new FieldDemoPage();
        SimulatedFieldPoseSource source = new SimulatedFieldPoseSource(0);
        page.usePoseSource(source);
        page.updateNetworkSetup(room(7, FieldSetupStage.BOUNDARY_DRAWING), "host");
        source.placeAt(2, 3);
        frame(page, 0, 0, false, false);
        source.loseTracking();
        frame(page, 0, 0, false, false);

        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        assertNull("a pass must not start while the camera has no position",
                page.takePreviewToSend(1000, 7));

        source.placeAt(2, 3);                 // the camera sees the room again
        frame(page, 0, 0, false, false);
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        source.placeAt(4, 5);
        frame(page, 0, 0, false, false);
        assertEquals(List.of(new PointM(2, 3), new PointM(4, 5)),
                page.takePreviewToSend(1100, 7).trail());
    }

    @Test
    public void aLostPassKeepsWalkingWhenTrackingComesBack() {
        FieldDemoPage page = new FieldDemoPage();
        SimulatedFieldPoseSource source = new SimulatedFieldPoseSource(0);
        page.usePoseSource(source);
        page.updateNetworkSetup(room(7, FieldSetupStage.BOUNDARY_DRAWING), "host");
        source.placeAt(2, 3);
        frame(page, 0, 0, false, false);
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);

        source.placeAt(4, 5);
        frame(page, 0, 0, false, false);
        source.loseTracking();
        frame(page, 0, 0, false, false);
        source.placeAt(6, 7);                 // standing still through the loss
        frame(page, 0, 0, false, false);

        assertEquals(List.of(new PointM(2, 3), new PointM(4, 5), new PointM(6, 7)),
                page.takePreviewToSend(1200, 7).trail());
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
    public void abortingBoundaryRedrawRestoresPreviousFloorAndWalls() {
        FieldDemoPage page = new FieldDemoPage();
        page.toggle();
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        tap(page, 400f, 220f);
        tap(page, 880f, 220f);
        tap(page, 880f, 520f);
        tap(page, 400f, 520f);
        tap(page, 400f, 220f);
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        assertEquals(4, page.boundarySizeForTest());

        // Add one wall before attempting a redraw
        hold(page, WALL_SLOT, WALL_Y, 22);
        tap(page, 560f, 320f);
        tap(page, 720f, 320f);
        hold(page, SAVE_WALL_SLOT, WALL_Y, 22);
        assertEquals(1, page.wallCountForTest());

        // Begin redraw: old boundary is hidden/cleared while drawing
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        assertEquals(0, page.boundarySizeForTest());
        tap(page, 480f, 300f);

        // Abort redraw: previous boundary and wall are restored
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        assertEquals(4, page.boundarySizeForTest());
        assertEquals(1, page.wallCountForTest());
    }

    @Test
    public void wallPassCanAbortAndWholeStrokeSelectsDeselectsDeletes() {
        FieldDemoPage page = new FieldDemoPage();
        page.updateNetworkSetup(room(1, FieldSetupStage.BOUNDARY_DRAWING), "host");
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        tap(page, 420f, 240f);
        tap(page, 860f, 240f);
        tap(page, 860f, 520f);
        tap(page, 420f, 520f);
        tap(page, 420f, 240f);
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        hold(page, CONFIRM_SLOT, CONFIRM_Y, 22);
        page.updateNetworkSetup(room(2, FieldSetupStage.WALL_DRAWING), "host");
        for (int i = 0; i < 12; i++) frame(page, 0, 0, false, false);

        // Start a wall pass, tap points, then abort it via CANCEL WALL
        hold(page, WALL_SLOT, WALL_Y, 22);
        assertTrue(page.wallModeForTest());
        tap(page, 540f, 340f);
        tap(page, 640f, 340f);
        hold(page, CANCEL_WALL_SLOT, CANCEL_WALL_Y, 12);
        assertFalse(page.wallModeForTest());
        assertEquals(0, page.wallCountForTest());

        // Add one 3-segment polyline wall stroke inside the boundary
        hold(page, WALL_SLOT, WALL_Y, 22);
        tap(page, 520f, 330f);
        tap(page, 620f, 330f);
        tap(page, 620f, 420f);
        tap(page, 720f, 420f);
        hold(page, SAVE_WALL_SLOT, WALL_Y, 22);
        assertEquals(3, page.wallCountForTest());

        // Let camera glide settle before hit-testing segments
        for (int i = 0; i < 12; i++) frame(page, 0, 0, false, false);

        // Tap near the center of the stroke (around screen center after focus): selects ALL 3 segments
        tap(page, 640f, 360f);
        assertEquals(3, page.selectedStrokeCountForTest());

        // Tap the same stroke again: deselects the whole stroke
        for (int i = 0; i < 10; i++) frame(page, 0, 0, false, false);
        tap(page, 640f, 360f);
        assertEquals(0, page.selectedStrokeCountForTest());

        // Select again and delete from the bottom-right pod
        tap(page, 640f, 360f);
        assertEquals(3, page.selectedStrokeCountForTest());
        hold(page, CONFIRM_SLOT, CONFIRM_Y, 18);
        assertEquals(0, page.wallCountForTest());
        assertEquals(0, page.selectedStrokeCountForTest());
        assertEquals(3f, page.dyingWallCountForTest(), 0.01f);
        for (int i = 0; i < 6; i++) frame(page, 0, 0, false, false);
        assertEquals(0f, page.dyingWallCountForTest(), 0.01f);
    }

    @Test
    public void stateTransitionsAndCameraFocusNeverSnap() {
        FieldDemoPage page = new FieldDemoPage();
        page.updateNetworkSetup(roomWithCount(1, FieldSetupStage.BOUNDARY_DRAWING, 0), "host");
        frame(page, 0, 0, false, false);
        assertEquals(0f, page.confirmVisForTest(), 0.001f);

        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        tap(page, 400f, 220f);
        tap(page, 880f, 220f);
        tap(page, 880f, 520f);
        tap(page, 400f, 520f);
        tap(page, 400f, 220f);

        // Finishing boundary starts a smooth camera glide and smoothly fades Confirm Pod in
        double scaleBefore = page.cameraScaleForTest();
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        // Immediately after finishing (1 release frame), confirmVis is partial (between 0 and 1)
        assertTrue(page.confirmVisForTest() > 0f && page.confirmVisForTest() < 1f);
        assertTrue(page.cameraMovingForTest());
        frame(page, 0, 0, false, false);
        double scaleMid = page.cameraScaleForTest();
        assertNotEquals(scaleBefore, scaleMid, 0.000001);

        // Tally updates cleanly via cross-fade from 0 / 2 -> 1 / 2
        for (int i = 0; i < 12; i++) frame(page, 0, 0, false, false);
        assertEquals("0 / 2", page.tallyForTest());
        page.updateNetworkSetup(roomWithCount(1, FieldSetupStage.BOUNDARY_CONFIRMING, 1), "host");
        frame(page, 0, 0, false, false);
        // Still fading out old numeral on frame 1 (no instant jump)
        assertEquals("0 / 2", page.tallyForTest());
        for (int i = 0; i < 12; i++) frame(page, 0, 0, false, false);
        assertEquals("1 / 2", page.tallyForTest());
    }

    @Test
    public void walkingOutsideTheViewportKeepsPenVisibleOnBothAxes() {
        FieldDemoPage page = new FieldDemoPage();
        SimulatedFieldPoseSource source = new SimulatedFieldPoseSource(0);
        page.usePoseSource(source);
        page.updateNetworkSetup(room(1, FieldSetupStage.BOUNDARY_DRAWING), "host");
        source.placeAt(0, 0);
        hold(page, BOUNDARY_SLOT, BOUNDARY_Y, 22);
        // The initial origin itself lies under the bottom control margin.
        assertEquals(90 + UiTheme.CTA_H, page.penScreenY(), 0.1f);
        for (int sign : new int[]{1, -1}) {
            source.placeAt(25 * sign, 20 * sign);
            for (int i = 0; i < 40; i++) frame(page, 0, 0, false, false);
            assertEquals(sign > 0 ? UiTheme.W - 90 : 90, page.penScreenX(), 0.1f);
            assertEquals(sign > 0 ? UiTheme.H - 90 : 90 + UiTheme.CTA_H, page.penScreenY(), 0.1f);
        }
    }

    @Test
    public void wallPassKeepsCameraPenVisibleAtTheBottomEdge() {
        FieldDemoPage page = new FieldDemoPage();
        SimulatedFieldPoseSource source = new SimulatedFieldPoseSource(0);
        page.usePoseSource(source);
        page.updateNetworkSetup(room(1, FieldSetupStage.BOUNDARY_DRAWING), "host");
        source.placeAt(0, 0);
        page.updateNetworkSetup(room(2, FieldSetupStage.WALL_DRAWING), "host");
        hold(page, WALL_SLOT, WALL_Y, 22);
        for (int i = 0; i < 120; i++) frame(page, 0, 0, false, false);
        assertEquals(90 + UiTheme.CTA_H, page.penScreenY(), 0.1f);
    }

    private static void hold(FieldDemoPage page, float x, float y, int frames) {
        for (int i = 0; i < 12; i++) frame(page, x, y, false, false);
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
        return roomWithCount(revision, stage, null);
    }

    private static RoomSnapshot roomWithCount(long revision, FieldSetupStage stage, Integer confirmedCount) {
        return new RoomSnapshot("DEMO", revision, RoomPhase.LOBBY, GameMode.FIELD, "host",
                0, revision, null, null, null, null, null, null, 0, List.of(
                new RoomMember("host", Role.POLICE, true, "CONNECTED", false, null),
                new RoomMember("peer", Role.THIEF, true, "CONNECTED", false, null)),
                stage, "host", "host", confirmedCount);
    }
}
