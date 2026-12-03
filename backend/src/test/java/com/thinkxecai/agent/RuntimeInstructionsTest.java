package com.thinkxecai.agent;

import com.thinkxecai.agent.tool.RunClock;
import com.thinkxecai.model.dto.KnowledgeBaseDTO;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The run's time in the one system message (ADR 073). */
class RuntimeInstructionsTest {

    /** 2026-12-03 14:05 in Sydney (UTC+11 in December). */
    private static final RunClock SYDNEY_1405 =
            RunClock.fixed(Instant.parse("2026-12-03T03:05:00Z"), ZoneId.of("Australia/Sydney"));
    private static final String TIME_LINE = "The current time is 2026-12-03 14:05 (Australia/Sydney).";

    // Scenario: The time line in the expected form
    @Test
    void theTimeLineStatesDateTimeToTheMinuteAndZone() {
        assertThat(RuntimeInstructions.timeLine(SYDNEY_1405)).isEqualTo(TIME_LINE);
        assertThat(RuntimeInstructions.timeLine(
                RunClock.fixed(Instant.parse("2026-03-05T09:07:59Z"), ZoneId.of("UTC"))))
                .isEqualTo("The current time is 2026-03-05 09:07 (UTC).");
    }

    // Scenario: The time line in the expected form (directly before the knowledge-base part)
    @Test
    void theTimeLineComesAfterTheGuidanceAndDirectlyBeforeTheKnowledgeBases() {
        UUID kb = UUID.randomUUID();
        String withKnowledgeBases = RuntimeInstructions.systemMessage("Be brief.",
                List.of(KnowledgeBaseDTO.builder().id(kb).name("Docs").build()), "Mode guidance.", SYDNEY_1405)
                .getText();

        assertThat(withKnowledgeBases).isEqualTo("Be brief.\n\n" + RuntimeInstructions.GUIDANCE + "\n\n"
                + TIME_LINE + "\n\n" + RuntimeInstructions.KNOWLEDGE_BASES + "\n- " + kb + ": Docs\nMode guidance.");
        assertThat(RuntimeInstructions.systemMessage(null, List.of(), "", SYDNEY_1405).getText())
                .isEqualTo(RuntimeInstructions.GUIDANCE + "\n\n" + TIME_LINE + "\n\n"
                        + RuntimeInstructions.NO_KNOWLEDGE_BASES);
    }

}
