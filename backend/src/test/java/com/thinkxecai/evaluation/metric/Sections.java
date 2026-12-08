package com.thinkxecai.evaluation.metric;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Named sections for the metric tests: the spec's example has relevant A and B, ranked X, A, Y, B, Z. */
final class Sections {

    static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    static final UUID C = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    static final UUID D = UUID.fromString("00000000-0000-0000-0000-00000000000d");
    static final UUID X = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    static final UUID Y = UUID.fromString("00000000-0000-0000-0000-0000000000f2");
    static final UUID Z = UUID.fromString("00000000-0000-0000-0000-0000000000f3");

    static final Set<UUID> A_AND_B = Set.of(A, B);
    static final List<UUID> X_A_Y_B_Z = List.of(X, A, Y, B, Z);

    private Sections() {
    }

}
