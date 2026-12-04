package com.lightchase.contracts.field;

import java.util.Objects;

public final class FieldMapException extends IllegalArgumentException {
    private final String path;

    public FieldMapException(String path, String message) {
        super(message);
        this.path = Objects.requireNonNull(path, "path");
    }

    public FieldMapException(String path, String message, Throwable cause) {
        super(message, cause);
        this.path = Objects.requireNonNull(path, "path");
    }

    public String path() {
        return path;
    }
}
