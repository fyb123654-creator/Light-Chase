package com.lightchase.contracts.field;

import com.lightchase.contracts.Role;

public record ModeRoomPlayer(
        String playerId,
        Role role,
        boolean ready,
        String connection,
        boolean returned,
        FieldReady fieldReady) {}
