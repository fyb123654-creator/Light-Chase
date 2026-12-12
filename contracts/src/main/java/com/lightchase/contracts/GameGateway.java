package com.lightchase.contracts;

import com.lightchase.contracts.field.ConfirmFieldSetup;
import com.lightchase.contracts.field.FieldDrawPreview;
import com.lightchase.contracts.field.FieldPreviewStage;
import com.lightchase.contracts.field.FieldIntentFrame;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldPoseFrame;
import com.lightchase.contracts.field.GameMode;

public interface GameGateway {
    void connect(ConnectionOptions options, GameGatewayListener listener);

    void setMode(GameMode mode);

    /** The host selects FIELD with whole-map synchronization for both players. */
    default void enableSharedFieldSetup() {
        throw new UnsupportedOperationException("Shared field setup is unavailable");
    }

    void submitMap(long baseFieldRevision, FieldMapDraft draft);

    /** Optional channel for the live drawing preview. */
    default void submitFieldDrawPreview(FieldDrawPreview preview) {
    }

    default void confirmFieldSetup(ConfirmFieldSetup confirmation) {
    }

    /** Set this player's confirmation for the displayed revision of the shared map. */
    default void confirmFieldSetup(long fieldRevision, boolean confirmed) {
        throw new UnsupportedOperationException("Shared field setup is unavailable");
    }

    /** Change editing tools or withdraw the drawer's vote without publishing the map. */
    default void editFieldStage(long revision, FieldPreviewStage target) {
        throw new UnsupportedOperationException("Field editing is unavailable");
    }

    default void restartFieldDraw() {
    }

    /** Clear the shared map so the assigned player can draw a new boundary. */
    default void restartFieldDraw(long baseFieldRevision) {
        throw new UnsupportedOperationException("Shared field setup is unavailable");
    }

    void selectRole(Role role);

    void setReady(boolean ready);

    /**
     * The host asks the room to begin. With no field map this opens the host's map setup; with a
     * map it starts the countdown once the other player is ready.
     */
    default void startMatch() {
        throw new UnsupportedOperationException("Host start is unavailable on this transport");
    }

    void submitFieldPose(FieldPoseFrame frame);

    void submitFieldIntent(FieldIntentFrame frame);

    void submitInput(InputFrame frame);

    void returnToLobby();

    void leaveRoom();

    void background();

    void close();
}
