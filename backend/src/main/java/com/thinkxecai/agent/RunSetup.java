package com.thinkxecai.agent;

import java.util.UUID;

/**
 * What a run may lack, by its mode and by whether it is a chat run (ADR 107); each is null when the run has none.
 *
 * @param fixedRetrieval the mode's retrieval before the first Think
 * @param budget         the mode's model-call and tool-call limits (ADR 095)
 * @param askUser        the run's {@code ask_user} (ADR 096 §7)
 * @param runMessageId   the user message a chat run answers, whose stored run each save updates (ADR 102)
 * @param streamed       a chat run's streamed calls (ADR 103)
 */
record RunSetup(FixedRetrieval fixedRetrieval, RunBudget budget, AskUserTool askUser, UUID runMessageId,
                StreamedCall streamed) {
}
