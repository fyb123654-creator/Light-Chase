package com.lightchase.contracts;

/** One field interaction edge from the thief's single hold button. */
public final class FieldIntentBody {
    public final boolean held;
    public final boolean pressEdge;
    public final boolean releaseEdge;
    public final Long dropId;

    public FieldIntentBody(boolean held, boolean pressEdge, boolean releaseEdge, Long dropId) {
        this.held = held;
        this.pressEdge = pressEdge;
        this.releaseEdge = releaseEdge;
        this.dropId = dropId;
    }
}
