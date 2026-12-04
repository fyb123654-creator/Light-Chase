package com.lightchase.contracts.field;

import com.lightchase.contracts.Departure;
import java.util.List;

public record FieldStepInput(
        long tick,
        FieldLivePose police,
        FieldLivePose thief,
        List<FieldIntent> intents,
        List<Departure> departures) {
    public FieldStepInput {
        intents = List.copyOf(intents);
        departures = List.copyOf(departures);
    }
}
