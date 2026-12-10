package com.lightchase.contracts;

import com.lightchase.contracts.field.ConfirmFieldSetup;
import com.lightchase.contracts.field.FieldDrawPreview;
import com.lightchase.contracts.field.FieldIntentFrame;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldPoseFrame;
import com.lightchase.contracts.field.GameMode;

public interface GameGateway {
    void connect(ConnectionOptions options, GameGatewayListener listener);

    void setMode(GameMode mode);

    void submitMap(long baseFieldRevision, FieldMapDraft draft);

    /** Optional channel for the live drawing preview. */
    default void submitFieldDrawPreview(FieldDrawPreview preview) {
    }

    default void confirmFieldSetup(ConfirmFieldSetup confirmation) {
    }

    default void restartFieldDraw() {
    }

    void selectRole(Role role);

    void setReady(boolean ready);

    void submitFieldPose(FieldPoseFrame frame);

    void submitFieldIntent(FieldIntentFrame frame);

    void submitInput(InputFrame frame);

    void returnToLobby();

    void leaveRoom();

    void background();

    void close();
}
