package com.lightchase.contracts.field;

import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.InputFrame;
import com.lightchase.contracts.Role;

public interface ModeGateway {
    void connect(ConnectionOptions options, ModeGatewayListener listener);

    void setMode(GameMode mode);

    void submitMap(long baseFieldRevision, FieldMapDraft draft);

    default void sendDrawPreview(FieldDrawPreview preview) {}

    default void confirmFieldSetup(String stage) {}

    default void restartFieldDraw() {}

    void selectRole(Role role);

    void setReady(boolean ready);

    void submitFieldPose(FieldPoseFrame frame);

    void submitFieldIntent(FieldIntentFrame frame);

    void submitClassicInput(InputFrame frame);

    void returnToLobby();

    void leaveRoom();

    void background();

    void close();
}
