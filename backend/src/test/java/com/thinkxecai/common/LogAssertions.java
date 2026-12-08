package com.thinkxecai.common;

import org.springframework.boot.test.system.CapturedOutput;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Assertions on captured log output, for rules that name a log level as well as the text. */
public final class LogAssertions {

    private LogAssertions() {
    }

    /** At least one log line contains every one of {@code texts}, and each such line is logged at WARN. */
    public static void assertWarned(CapturedOutput output, String... texts) {
        List<String> lines = Arrays.stream(output.getAll().split("\\R"))
                .filter(line -> Arrays.stream(texts).allMatch(line::contains))
                .toList();
        assertThat(lines).as("log lines containing %s", Arrays.toString(texts)).isNotEmpty()
                .allSatisfy(line -> assertThat(line).contains(" WARN "));
    }

}
