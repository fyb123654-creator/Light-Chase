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
    // The drawing buttons are rings in the top right; CONFIRM is the V1 slab bottom right.
    private static final float BOUNDARY_SLOT = 1138f;
    private static final float BOUNDARY_Y = 554f;
    private static final float WALL_SLOT = 1138f;
    private static final float WALL_Y = 390f;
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
        assertEquals(FieldPreviewStage.BOUNDARY, page.takeConfirmStage().stage());
        assertEquals(4, page.takePreviewToSend(1000, 1).trail().size());

        page.updateNetworkSetup(room(1, FieldSetupStage.BOUNDARY_CONFIRMING), "host");
        hold(page, CONFIRM_SLOT, CONFIRM_Y, 22);
        assertNull(page.takeConfirmStage());
        page.updateNetworkSetup(room(2, FieldSetupStage.WALL_DRAWING), "host");
        hold(page, WALL_SLOT, WALL_Y, 22);
        tap(page, 610f, 350f);
        tap(page, 660f, 350f);
        hold(page, WALL_SLOT, WALL_Y, 22);
        hold(page, WALL_SLOT, WALL_Y, 22);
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
