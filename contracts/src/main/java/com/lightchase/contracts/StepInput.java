package com.lightchase.contracts;

/** One authoritative fixed step. */
public final class StepInput {
    public final long tick;
    public final java.util.List<PlayerCommand> commands;
    public final java.util.List<PlayerAction> actions;
    public final java.util.List<Departure> departures;

    /** Legacy constructor for base-game callers; no item actions. */
    public StepInput(long tick, java.util.List<PlayerCommand> commands,
                     java.util.List<Departure> departures) {
        this(tick, commands, java.util.Collections.emptyList(), departures);
    }

    public StepInput(long tick, java.util.List<PlayerCommand> commands,
                     java.util.List<PlayerAction> actions,
                     java.util.List<Departure> departures) {
        if (commands == null || actions == null || departures == null) {
            throw new IllegalArgumentException("StepInput lists must not be null");
        }
        this.tick = tick;
        this.commands = java.util.Collections.unmodifiableList(
                new java.util.ArrayList<>(commands));
        this.actions = java.util.Collections.unmodifiableList(
                new java.util.ArrayList<>(actions));
        this.departures = java.util.Collections.unmodifiableList(
                new java.util.ArrayList<>(departures));
    }
}
