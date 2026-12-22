package com.thinkxecai.service.impl;

import java.util.List;
import java.util.Objects;
import org.springframework.lang.Nullable;

/**
 * A figure over an agent run's repeats (ADR 100): the mean of the repeats' values and their sample standard deviation,
 * each rounded once, here. A repeat without the value is left out; the deviation is null with fewer than two values,
 * and both are null with none.
 */
record Spread(@Nullable Double mean, @Nullable Double sd) {

    /** @param byRepeat one value per repeat, unrounded; null where the repeat has none */
    static Spread of(List<Double> byRepeat) {
        List<Double> values = byRepeat.stream().filter(Objects::nonNull).toList();
        if (values.isEmpty()) {
            return new Spread(null, null);
        }
        double mean = values.stream().mapToDouble(Double::doubleValue).sum() / values.size();
        if (values.size() < 2) {
            return new Spread(EvalReportServiceImpl.rounded(mean), null);
        }
        double squares = values.stream().mapToDouble(value -> (value - mean) * (value - mean)).sum();
        return new Spread(EvalReportServiceImpl.rounded(mean),
                EvalReportServiceImpl.rounded(Math.sqrt(squares / (values.size() - 1))));
    }

    /** The mean of {@code values}, unrounded; null when there is none. */
    @Nullable
    static Double meanOf(List<? extends Number> values) {
        List<? extends Number> present = values.stream().filter(Objects::nonNull).toList();
        return present.isEmpty() ? null
                : present.stream().mapToDouble(Number::doubleValue).sum() / present.size();
    }

}
