package com.orion.core.uid;

import jakarta.annotation.Nonnull;

public interface IdGenerator {
    long generate();

    @Nonnull
    default String generateAsString() {
        return Long.toString(this.generate());
    }
}
