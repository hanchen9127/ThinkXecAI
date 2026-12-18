package com.thinkxecai.datatool.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.thinkxecai.agent.tool.ToolCallFailure;
import com.thinkxecai.model.ToolFailureKind;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** The retention setting (spec data-tool-packs: "A plan without a retention period fails visibly"). */
class RetentionPeriodsTest {

    @Test
    void periodsByPlanIgnoringCase() {
        RetentionPeriods periods = new RetentionPeriods(" basic=7d, Pro = 30d ");
        assertThat(periods.of("basic")).isEqualTo(Duration.ofDays(7));
        assertThat(periods.of("BASIC")).isEqualTo(Duration.ofDays(7));
        assertThat(periods.of("pro")).isEqualTo(Duration.ofDays(30));
    }

    @Test
    void anEmptySettingFailsEachLookupNamingThePlanAndTheSetting() {
        assertThatThrownBy(() -> new RetentionPeriods("").of("basic"))
                .isInstanceOfSatisfying(ToolCallFailure.class,
                        e -> assertThat(e.kind()).isEqualTo(ToolFailureKind.TOOL_ERROR))
                .hasMessageContaining("plan basic").hasMessageContaining(RetentionPeriods.SETTING);
    }

    @Test
    void aPlanWithoutAnEntryFails() {
        assertThatThrownBy(() -> new RetentionPeriods("basic=7d").of("pro"))
                .isInstanceOf(ToolCallFailure.class).hasMessageContaining("plan pro");
    }

    @ParameterizedTest
    @ValueSource(strings = {"basic:7", "basic=7", "basic=0d", "=7d", "basic=7d,", "basic=7d,,pro=30d", "basic=7w",
        "basic=7d,BASIC=30d", "basic=999999d"})
    void aMalformedSettingIsRefusedNamingIt(String setting) {
        assertThatThrownBy(() -> new RetentionPeriods(setting))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining(RetentionPeriods.SETTING);
    }

    @Test
    void aMalformedSettingStopsStartup() {
        new ApplicationContextRunner().withUserConfiguration(RetentionPeriods.class)
                .withPropertyValues("thinkxecai.data-tools.retention=basic:7")
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .rootCause().hasMessageContaining(RetentionPeriods.SETTING));
        new ApplicationContextRunner().withUserConfiguration(RetentionPeriods.class)
                .run(context -> assertThat(context).hasNotFailed());
    }

}
