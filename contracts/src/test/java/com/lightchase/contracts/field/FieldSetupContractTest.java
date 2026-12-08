package com.lightchase.contracts.field;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class FieldSetupContractTest {

    @Test
    public void setupStageKeepsTheAgreedOrder() {
        assertEquals(List.of(
                FieldSetupStage.NONE,
                FieldSetupStage.BOUNDARY_DRAWING,
                FieldSetupStage.BOUNDARY_REVIEW,
                FieldSetupStage.BOUNDARY_CONFIRMING,
                FieldSetupStage.WALL_DRAWING,
                FieldSetupStage.WALL_REVIEW,
                FieldSetupStage.WALL_CONFIRMING,
                FieldSetupStage.READY), List.of(FieldSetupStage.values()));
    }

    @Test
    public void previewCopiesTheTrailAndAcceptsAnEmptyClear() {
        List<PointM> trail = new ArrayList<>(List.of(new PointM(1, 2), new PointM(3, 4)));
        FieldDrawPreview preview = new FieldDrawPreview(7, FieldPreviewStage.BOUNDARY, trail);
        trail.clear();
        assertEquals(List.of(new PointM(1, 2), new PointM(3, 4)), preview.trail());
        assertTrue(new FieldDrawPreview(7, FieldPreviewStage.WALL, null).trail().isEmpty());
    }

    @Test
    public void previewRejectsInvalidRevisionStageAndTooManyPoints() {
        assertThrows(IllegalArgumentException.class,
                () -> new FieldDrawPreview(-1, FieldPreviewStage.BOUNDARY, List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new FieldDrawPreview(1, null, List.of()));
        List<PointM> tooMany = new ArrayList<>();
        for (int i = 0; i <= 40; i++) {
            tooMany.add(new PointM(i, 0));
        }
        assertThrows(IllegalArgumentException.class,
                () -> new FieldDrawPreview(1, FieldPreviewStage.WALL, tooMany));
    }

    @Test
    public void confirmationRequiresAStage() {
        assertEquals(FieldPreviewStage.WALL, new ConfirmFieldSetup(FieldPreviewStage.WALL).stage());
        assertThrows(IllegalArgumentException.class, () -> new ConfirmFieldSetup(null));
    }
}
