package com.thinkxecai.evaluation.conversation;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SimulatedUserTest {

    private static final UserKeywords KEYWORDS = new UserKeywords(Map.of(
            "environment", List.of("Environment", "sandbox"),
            "time", List.of("when"),
            "account", List.of("account")), "Nothing more.");

    /** Facts in the case's order: time first, then environment, then account. */
    private static final String SCRIPT = """
            {"mode": "progressive_disclosure", "max_clarification_turns": 2, "available_user_facts": [
              {"fact_id": "f_time", "category": "time", "user_value": "since 9 this morning"},
              {"fact_id": "f_env", "category": "environment", "user_value": "in production"},
              {"fact_id": "f_acct", "category": "account", "user_value": "account acct_9"}]}""";

    // Scenario: Two categories in one question
    @Test
    void aQuestionNamingTwoCategoriesGetsBothFactsInTheCasesOrder() {
        SimulatedUser user = SimulatedUser.of(SCRIPT, KEYWORDS);

        assertThat(user.answer("Which ENVIRONMENT is it, and when did it start?"))
                .isEqualTo("since 9 this morning in production");
        assertThat(user.turns()).isEqualTo(1);
        assertThat(user.answer("And when, in which environment?")).isEqualTo("Nothing more.");
    }

    // Scenario: Asked again
    @Test
    void aFactIsGivenOnceAndAQuestionForNothingLeftGetsTheFallbackAndCountsAsATurn() {
        SimulatedUser user = SimulatedUser.of(SCRIPT, KEYWORDS);

        assertThat(user.answer("Is it the sandbox?")).isEqualTo("in production");
        assertThat(user.answer("Which environment again?")).isEqualTo("Nothing more.");
        assertThat(user.turns()).isEqualTo(2);
        assertThat(user.hasTurnsLeft()).isFalse();
    }

    @Test
    void aQuestionNamingNoCategoryGetsTheFallback() {
        SimulatedUser user = SimulatedUser.of(SCRIPT, KEYWORDS);

        assertThat(user.answer("Could you tell me more?")).isEqualTo("Nothing more.");
        assertThat(user.answer("Which account?")).isEqualTo("account acct_9");
    }

    @Test
    void theTurnLimitIsTheCasesClarificationTurns() {
        SimulatedUser user = SimulatedUser.of(SCRIPT, KEYWORDS);

        assertThat(user.turnLimit()).isEqualTo(2);
        assertThat(user.hasTurnsLeft()).isTrue();
        assertThat(SimulatedUser.of("{\"available_user_facts\": []}", KEYWORDS).hasTurnsLeft()).isFalse();
    }

}
