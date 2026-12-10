package com.lightchase.contracts;

import com.lightchase.contracts.field.FieldDrawPreview;
import com.lightchase.contracts.field.FieldSnapshot;

public interface GameGatewayListener {
    void onSession(SessionInfo session);

    void onControl(ControlStatus status);

    void onConnection(ConnectionStatus status);

    void onRoom(RoomSnapshot room);

    void onClassicView(PlayerView view);

    void onFieldView(FieldSnapshot snapshot);

    /** Transient preview from the other player while a boundary or wall is being walked. */
    default void onFieldDrawPreview(FieldDrawPreview preview) {
    }

    void onResult(MatchResult result);

    void onError(GatewayError error);
}
