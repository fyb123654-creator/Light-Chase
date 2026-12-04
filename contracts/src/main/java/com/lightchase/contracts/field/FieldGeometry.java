package com.lightchase.contracts.field;

import java.util.List;

public record FieldGeometry(List<OpaqueBand> wallBands) {
    public FieldGeometry {
        wallBands = List.copyOf(wallBands);
    }
}
