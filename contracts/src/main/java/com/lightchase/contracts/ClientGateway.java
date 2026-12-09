package com.lightchase.contracts;
public interface ClientGateway {
void connect(ConnectionOptions options, GatewayListener listener);
/** Ask the server to create a mode room with a generated room number instead of joining one by ID. */
default void createRoom(GameMode mode) { throw new UnsupportedOperationException("createRoom"); }
void selectRole(Role role);
void setReady(boolean ready);
void submitInput(InputFrame frame);
default void submitFieldPose(FieldPoseBody pose) {}
default void submitFieldIntent(FieldIntentBody intent) {}
void returnToLobby();
void leaveRoom();
void background();
void close();
}
