package com.lightchase.contracts;

import com.lightchase.contracts.field.FieldReady;

public record RoomMember(
        String playerId,
        Role role,
        boolean ready,
        String connection,
        boolean returned,
        FieldReady fieldReady) {}
