package com.thinkxecai.evaluation.scoring;

import jakarta.annotation.Nullable;

/**
 * Some of a whole, as scoring stores it; its share is read from it, so a later verdict cannot leave it stale.
 *
 * @param counted the part: used, completed, wasted, supported or relevant
 */
public record Count(int counted, int total) {

    public Count {
        if (counted < 0 || counted > total) {
            throw new IllegalArgumentException(counted + " of " + total);
        }
    }

    /** The part's share of the whole; null over nothing. */
    @Nullable
    public Double share() {
        return total == 0 ? null : (double) counted / total;
    }

}
