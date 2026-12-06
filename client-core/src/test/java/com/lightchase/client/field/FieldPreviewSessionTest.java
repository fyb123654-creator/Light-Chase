package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.PointMm;

import org.junit.Test;

/** The preview cycle: draft in, published room and accepted frame out. */
public class FieldPreviewSessionTest {

    private static FieldEditorState completeDraft() {
        FieldEditorState state = new FieldEditorState();
        state.addRectangleBoundary(new PointMm(0, 0), new PointMm(12000, 10000));
        state.placeStart(Role.POLICE, new PointMm(1500, 1500));
        state.placeStart(Role.THIEF, new PointMm(10000, 8000));
        for (int i = 0; i < 3; i++) {
            state.placeMaterial(i, new PointMm(2000 + i * 1000, 1200), new PointMm(9000, 8000));
        }
        state.placeExit(0, new PointMm(800, 9000));
        state.placeExit(1, new PointMm(11200, 800));
        return state;
    }

    @Test
    public void aCompleteDraftBecomesAPublishedFieldRoom() {
        FieldPreviewSession session = new FieldPreviewSession();

        boolean published = session.publish(completeDraft().draft(), TestRules.basic());

        assertTrue(published);
        assertTrue(session.client().isField());
        assertNotNull(session.client().map());
        assertTrue(session.controlLog().contains("SUBMIT_MAP:SUCCEEDED"));
    }

    @Test
    public void anIncompleteDraftIsRefusedByTheRulesBeforeItReachesTheGateway() {
        FieldEditorState empty = new FieldEditorState();
        FieldPreviewSession session = new FieldPreviewSession();

        assertNotNull("the editor can say what is missing", empty.firstProblem(TestRules.basic()));
        assertFalse(session.publish(empty.draft(), TestRules.basic()));
        assertFalse(session.client().isField());
    }

    @Test
    public void thePublishedRoomCarriesTheMatchAndTheRevision() {
        FieldPreviewSession session = new FieldPreviewSession();
        session.publish(completeDraft().draft(), TestRules.basic());

        assertEquals("m-preview", session.client().room().matchId());
        assertEquals(1, session.client().room().fieldRevision());
    }
}
