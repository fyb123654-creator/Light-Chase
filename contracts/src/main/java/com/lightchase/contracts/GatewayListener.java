package com.lightchase.contracts;
public interface GatewayListener {
void onSession(SessionInfo session); // null clears the previous identity
void onControl(ControlStatus status);
void onConnection(ConnectionStatus status);
void onRoom(RoomState state);
void onView(PlayerView view);
void onResult(MatchResult result);
default void onAction(ActionStatus status) {}
default void onEvent(PublicEvent event) {}
void onError(GatewayError error);
}
