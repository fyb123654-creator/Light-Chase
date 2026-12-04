package com.lightchase.contracts.field;

import java.util.List;

public record Wall(String id, PointMm a, PointMm b, List<DoorGap> doors) {
    public Wall {
        doors = List.copyOf(doors);
    }
}
