package com.lightchase.contracts;

/** Result of one authoritative fixed step. */
public final class StepResult {
    public final long tick;
    public final boolean visibilityChanged;
    public final boolean ended;
    public final MatchResult result;
    public final java.util.List<PlayerActionResult> actionResults;
    public final java.util.List<PublicEvent> events;

    /** Legacy constructor for base-game callers; no actions or events. */
    public StepResult(long tick, boolean visibilityChanged, boolean ended, MatchResult result) {
        this(tick, visibilityChanged, ended, result,
                java.util.Collections.emptyList(), java.util.Collections.emptyList());
    }

    public StepResult(long tick, boolean visibilityChanged, boolean ended, MatchResult result,
                      java.util.List<PlayerActionResult> actionResults,
                      java.util.List<PublicEvent> events) {
        if (actionResults == null || events == null) {
            throw new IllegalArgumentException("StepResult lists must not be null");
        }
        this.tick = tick;
        this.visibilityChanged = visibilityChanged;
        this.ended = ended;
        this.result = result;
        this.actionResults = java.util.Collections.unmodifiableList(
                new java.util.ArrayList<>(actionResults));
        this.events = java.util.Collections.unmodifiableList(
                new java.util.ArrayList<>(events));
    }
}
