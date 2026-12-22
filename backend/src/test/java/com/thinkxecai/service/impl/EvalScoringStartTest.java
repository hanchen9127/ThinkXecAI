package com.thinkxecai.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.datatool.DataToolPackRegistry;
import com.thinkxecai.evaluation.scoring.AnswerScorer;
import com.thinkxecai.evaluation.scoring.Judge;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.EvalDatasetMapper;
import com.thinkxecai.mapper.EvalRunMapper;
import com.thinkxecai.mapper.EvalScoringMapper;
import com.thinkxecai.model.entity.EvalDatasetKbEntity;
import com.thinkxecai.model.entity.EvalRunEntity;
import com.thinkxecai.model.entity.EvalScoringEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Which knowledge bases hold the support cases, read from the private setting when a scoring starts. */
class EvalScoringStartTest {

    private static final UUID RUN = UUID.randomUUID();
    private static final UUID DATASET = UUID.randomUUID();
    private static final UUID GUIDES = UUID.randomUUID();
    private static final UUID TICKETS = UUID.randomUUID();

    private final EvalScoringMapper scoringMapper = mock(EvalScoringMapper.class);
    private final EvalRunMapper runMapper = mock(EvalRunMapper.class);
    private final EvalDatasetMapper datasetMapper = mock(EvalDatasetMapper.class);
    private final AnswerScorer scorer = mock(AnswerScorer.class);
    private final Judge judge = mock(Judge.class);

    @BeforeEach
    void aCompletedAgenticRun() {
        when(judge.model()).thenReturn("qwen3.8-flash");
        when(runMapper.selectById(RUN)).thenReturn(EvalRunEntity.builder().id(RUN).datasetId(DATASET)
                .kind("AGENTIC").status("COMPLETED").agent("{\"id\": \"a\", \"name\": \"a\", \"model\": "
                        + "\"deepseek-chat\", \"toolPacks\": [], \"maxModelCalls\": 12, \"maxToolCalls\": 30}")
                .build());
        when(datasetMapper.listKbs(DATASET)).thenReturn(List.of(
                new EvalDatasetKbEntity(DATASET, "guides", GUIDES, "search_guides"),
                new EvalDatasetKbEntity(DATASET, "tickets", TICKETS, "search_tickets")));
        doAnswer(call -> {
            EvalScoringEntity row = call.getArgument(0);
            row.setId(UUID.randomUUID());
            when(scoringMapper.selectById(row.getId())).thenReturn(row.toBuilder().status("RUNNING").casesDone(0)
                    .judgeCalls(0).build());
            return 1;
        }).when(scoringMapper).insertRunning(any());
    }

    @Test
    void theNamedCorpusIsTheSupportCasesKnowledgeBase() {
        service("tickets").startScoring(RUN);

        ArgumentCaptor<EvalScoringEntity> row = ArgumentCaptor.forClass(EvalScoringEntity.class);
        verify(scoringMapper).insertRunning(row.capture());
        assertThat(row.getValue().getSupportKbs()).isEqualTo("[\"" + TICKETS + "\"]");
        ArgumentCaptor<AnswerScorer.Plan> plan = ArgumentCaptor.forClass(AnswerScorer.Plan.class);
        verify(scorer).run(plan.capture(), any());
        assertThat(plan.getValue().supportKbs()).containsExactly(TICKETS);
        assertThat(plan.getValue().searchToolByKb()).containsEntry(GUIDES, "search_guides");
    }

    // Scenario: No support corpus is set
    @Test
    void anEmptySettingLeavesTheFlagUnmeasured() {
        assertThat(service(" ").startScoring(RUN).getSupportCorpusSet()).isFalse();

        ArgumentCaptor<AnswerScorer.Plan> plan = ArgumentCaptor.forClass(AnswerScorer.Plan.class);
        verify(scorer).run(plan.capture(), any());
        assertThat(plan.getValue().supportKbs()).isNull();
    }

    @Test
    void aCorpusTheDatasetLacksRefusesTheScoringNamingTheSetting() {
        assertThatThrownBy(() -> service("archive").startScoring(RUN))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(400))
                .hasMessageContaining("THINKXECAI_SUPPORT_CORPUS");
        verify(scoringMapper, never()).insertRunning(any());
    }

    private EvalScoringFacadeServiceImpl service(String supportCorpus) {
        return new EvalScoringFacadeServiceImpl(Runnable::run, new BackgroundWork(), scorer, judge, scoringMapper,
                runMapper, datasetMapper, mock(DataToolPackRegistry.class), new ObjectMapper(), supportCorpus);
    }

}
