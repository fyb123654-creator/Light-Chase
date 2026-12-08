package com.lightchase.contracts.field;

import com.lightchase.contracts.ConnectionStatus;
import com.lightchase.contracts.ControlStatus;
import com.lightchase.contracts.GatewayError;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.SessionInfo;

public interface ModeGatewayListener {
    void onSession(SessionInfo session);

    void onControl(ControlStatus status);

    void onConnection(ConnectionStatus status);

    void onRoom(ModeRoomState room);

    default void onDrawPreview(FieldDrawPreview preview) {}

    void onClassicView(PlayerView view);

    void onFieldView(FieldSnapshot snapshot);

    void onResult(MatchResult result);

    void onError(GatewayError error);
}
