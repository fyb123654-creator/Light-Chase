package com.lightchase.client;

import com.lightchase.contracts.ClientGateway;
import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.FieldIntentBody;
import com.lightchase.contracts.FieldPoseBody;
import com.lightchase.contracts.GameMode;
import com.lightchase.contracts.GatewayListener;
import com.lightchase.contracts.InputFrame;
import com.lightchase.contracts.Role;

import java.util.ArrayList;
import java.util.List;

/**
 * Test double for {@link ClientGateway}: records what the V3 client asks the transport to send.
 *
 * <p>It exists so the room-entry and field-uplink decisions can be asserted without a socket: the
 * point of those tests is <em>which request the client sends and when</em>, not the codec.
 */
final class RecordingGateway implements ClientGateway {

    final List<GameMode> createRoomRequests = new ArrayList<>();
    final List<FieldPoseBody> poses = new ArrayList<>();
    final List<FieldIntentBody> intents = new ArrayList<>();
    final List<InputFrame> inputFrames = new ArrayList<>();
    final List<Role> rolePicks = new ArrayList<>();
    final List<Boolean> readyStates = new ArrayList<>();
    int leaveRoomRequests;
    int returnToLobbyRequests;
    GatewayListener listener;
    ConnectionOptions options;

    @Override public void connect(ConnectionOptions options, GatewayListener listener) {
        this.options = options;
        this.listener = listener;
    }

    @Override public void createRoom(GameMode mode) {
        createRoomRequests.add(mode);
    }

    @Override public void selectRole(Role role) {
        rolePicks.add(role);
    }

    @Override public void setReady(boolean ready) {
        readyStates.add(ready);
    }

    @Override public void submitInput(InputFrame frame) {
        inputFrames.add(frame);
    }

    @Override public void submitFieldPose(FieldPoseBody pose) {
        poses.add(pose);
    }

    @Override public void submitFieldIntent(FieldIntentBody intent) {
        intents.add(intent);
    }

    @Override public void returnToLobby() {
        returnToLobbyRequests++;
    }

    @Override public void leaveRoom() {
        leaveRoomRequests++;
    }

    @Override public void background() {
    }

    @Override public void close() {
    }
}
