package com.lightchase.contracts;
/** Adapts v5 events to tests that assert the classic view and room projection. */
public interface GatewayListener extends GameGatewayListener {
    @Override default void onRoom(RoomSnapshot state) { onRoom(RoomState.from(state)); }
    @Override default void onClassicView(PlayerView view) { onView(view); }
    @Override default void onFieldView(com.lightchase.contracts.field.FieldSnapshot snapshot) {}

    void onRoom(RoomState state);
    void onView(PlayerView view);
}
