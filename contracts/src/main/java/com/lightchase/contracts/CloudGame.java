package com.lightchase.contracts;

import com.lightchase.contracts.field.FieldSetupStage;

/** The mobile client and the cloud service share the same inactivity policy. */
public final class CloudGame {
    private CloudGame() {}
    public static final String HOST = "182.92.122.65";
    public static final int PORT = 443;
    public static final int LOBBY_MS = 20_000;

    public static int inactivityMs(RoomPhase phase, FieldSetupStage stage) {
        if (phase == RoomPhase.RUNNING || phase == RoomPhase.COUNTDOWN) return 10_000;
        if (phase == RoomPhase.LOBBY && stage != FieldSetupStage.NONE && stage != FieldSetupStage.READY)
            return 30_000;
        return LOBBY_MS;
    }
}
