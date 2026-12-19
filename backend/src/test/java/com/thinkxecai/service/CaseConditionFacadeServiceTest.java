package com.thinkxecai.service;

import com.thinkxecai.conditions.ConditionFields;
import com.thinkxecai.datatool.ConditionField;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.model.vo.CaseConditionEntryVO;
import com.thinkxecai.model.vo.ConditionChangeVO;
import com.thinkxecai.model.vo.ConditionValueVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/** Scenario "A session with two extractions" and the unknown session, against the database. */
class CaseConditionFacadeServiceTest extends ServiceTestSupport {

    private static final ConditionFields FIELDS = ConditionFields.forAgent(List.of(
            ConditionField.scope("accountId", "The account."),
            ConditionField.scope("environment", "Where.", List.of("sandbox", "production")),
            ConditionField.id("paymentId", "A payment.")));

    @Autowired
    private CaseConditionFacadeService facade;

    @Autowired
    private CaseConditionService service;

    // Scenario: A session with two extractions
    @Test
    void twoExtractionsAreListedInOrderTheSecondWithItsCorrection() {
        UUID session = insertChatSession(insertAgent("Helper"), "chat");
        UUID first = userSays(session, "acct_7, sandbox, pay_A1");
        service.record(session, first, FIELDS, Optional.of(new ConditionFields.Extracted(
                Map.of("accountId", "acct_7", "environment", "sandbox"), Map.of("paymentId", List.of("pay_A1")),
                List.of())));
        UUID second = userSays(session, "production");
        service.record(session, second, FIELDS, Optional.of(new ConditionFields.Extracted(
                Map.of("environment", "production"), Map.of(), List.of())));

        List<CaseConditionEntryVO> entries = facade.listCaseConditionsBySession(session);

        assertThat(entries).extracting(CaseConditionEntryVO::getMessageId)
                .containsExactly(first.toString(), second.toString());
        assertThat(entries.get(0).getConditions()).extracting(ConditionValueVO::getField)
                .containsExactly("accountId", "environment", "paymentId");
        CaseConditionEntryVO correction = entries.get(1);
        assertThat(correction.getFailed()).isFalse();
        assertThat(correction.getChanges()).extracting(ConditionChangeVO::getField, ConditionChangeVO::getReplaces)
                .containsExactly(tuple("environment", "sandbox"),
                        tuple("paymentId", null));
        assertThat(correction.getConditions()).containsExactly(
                new ConditionValueVO("accountId", List.of("acct_7")),
                new ConditionValueVO("environment", List.of("production")));
    }

    @Test
    void aSessionWithoutExtractionsListsNone() {
        assertThat(facade.listCaseConditionsBySession(insertChatSession(insertAgent("Helper"), "chat"))).isEmpty();
    }

    @Test
    void anUnknownSessionIs404() {
        assertThatThrownBy(() -> facade.listCaseConditionsBySession(UUID.randomUUID()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));
    }

    private UUID userSays(UUID session, String text) {
        return jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) VALUES (?, 'user', ?) "
                + "RETURNING id", UUID.class, session, text);
    }

}
