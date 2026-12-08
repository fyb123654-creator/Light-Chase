package com.lightchase.contracts.field;

/** One player confirms the stage the other player has drawn; both confirmations advance the setup. */
public record ConfirmFieldSetup(FieldPreviewStage stage) {
    public ConfirmFieldSetup {
        if (stage == null) {
            throw new IllegalArgumentException("stage must not be null");
        }
    }
}
