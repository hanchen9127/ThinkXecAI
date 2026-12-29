package com.thinkxecai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.benchmark.BenchmarkFixture;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.EvalScoringMapper;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.request.SettleVerdictRequest;
import com.thinkxecai.model.request.StartEvalRunRequest;
import com.thinkxecai.model.vo.EvalRunVO;
import com.thinkxecai.model.vo.EvalScoredCaseVO;
import com.thinkxecai.model.vo.EvalScoredCaseVO.ClaimVO;
import com.thinkxecai.model.vo.EvalScoredCaseVO.ShareVO;
import com.thinkxecai.model.vo.EvalScoredCaseVO.StatementVO;
import com.thinkxecai.model.vo.EvalScoringExportVO;
import com.thinkxecai.model.vo.EvalScoringExportVO.ExportedCaseVO;
import com.thinkxecai.model.vo.EvalScoringReportVO.DifficultyFiguresVO;
import com.thinkxecai.model.vo.EvalScoringReportVO.FiguresVO;
import com.thinkxecai.model.vo.EvalScoringVO;
import com.thinkxecai.model.vo.EvalScoringVO.Status;
import com.thinkxecai.model.vo.EvalWaitingItemVO;
import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import com.thinkxecai.rag.tool.KnowledgeTools;
import com.thinkxecai.service.impl.BackgroundWork;
import com.thinkxecai.service.impl.EvalScoringFacadeServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Scoring a completed Agentic run (spec evaluation, ADR 099) from rows written here: a run of five cases, Q-1, Q-2 and
 * Q-4 answered, Q-3 ended asking the user after a first reply and Q-5 failed. Each case's session holds the question,
 * one knowledge search that returned one guide section, and the reply, which holds both required statements. The
 * judges are these tests, through the service. Scorings commit on their own thread, so these tests remove what they
 * created.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class EvalScoringServiceTest extends ServiceTestSupport {

    private static final String PREFIX = "scoring-";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ANSWER = "The refund was declined. The card had expired.";
    private static final String SECTION = "Section text about refunds.";
    /** A copy of the project's own test release, so an import gets as far as its check for running work. */
    private static final Path RELEASE = createDirectory().resolve("release");

    @Autowired
    private EvalScoringFacadeService service;

    @Autowired
    private EvalRunFacadeService runs;

    @Autowired
    private BenchmarkImportFacadeService imports;

    @Autowired
    private BackgroundWork work;

    /** Fails a statement's write when a test needs a judgement to fail part way. */
    @MockitoSpyBean
    private EvalScoringMapper scoringMapper;

    /** Holds a scoring at its next case while a test needs it running. */
    @MockitoSpyBean
    private RetrievalLogService retrievalLog;

    /** No model is asked: a scoring that called one would show here. */
    @MockitoBean
    private ChatClientRegistry chatClientRegistry;

    /** For the retrieval run one test starts: every query is the same vector. */
    @MockitoBean
    private EmbeddingModel embeddingModel;

    private volatile CountDownLatch entered = new CountDownLatch(0);
    private volatile CountDownLatch release = new CountDownLatch(0);
    private UUID agent;
    private UUID guides;
    private UUID dataset;
    private UUID run;
    private final Map<String, UUID> cases = new LinkedHashMap<>();
    private final Map<String, UUID> sessions = new LinkedHashMap<>();

    @DynamicPropertySource
    static void useTheFixtureCopy(DynamicPropertyRegistry registry) {
        registry.add("thinkxecai.benchmark.dataset-path", RELEASE::toString);
    }

    @BeforeEach
    void aCompletedAgenticRun() {
        if (!Files.isDirectory(RELEASE)) {
            BenchmarkFixture.copyTo(RELEASE);
        }
        when(embeddingModel.embed(anyString())).thenReturn(ANY_EMBEDDING);
        doAnswer(call -> {
            entered.countDown();
            await(release);
            return call.callRealMethod();
        }).when(retrievalLog).listBySession(any());
        agent = insertAgent(PREFIX + "agent");
        guides = insertKnowledgeBase(PREFIX + "guides");
        UUID tickets = insertKnowledgeBase(PREFIX + "tickets");
        dataset = jdbcTemplate.queryForObject("INSERT INTO eval_dataset (name, source, release_id) "
                + "VALUES ('scoring', 'MANUAL', 'scoring-release') RETURNING id", UUID.class);
        jdbcTemplate.update("INSERT INTO eval_dataset_kb (dataset_id, corpus, kb_id, tool_name) VALUES "
                + "(?, 'guides', ?, 'search_guides'), (?, 'tickets', ?, 'search_tickets')", dataset, guides, dataset,
                tickets);
        run = insertRun("COMPLETED");
        answered("Q-1");
        answered("Q-2");
        endedWith("Q-3", "ASKED_USER", "Which account do you mean?", null);
        answered("Q-4");
        endedWith("Q-5", "FAILED", "", "The model failed.");
    }

    @AfterEach
    void removeWhatTheTestCreated() {
        release.countDown();
        Instant deadline = Instant.now().plus(Duration.ofSeconds(60));
        while (countRows("eval_scoring", "status = 'RUNNING'") + countRows("eval_run", "status = 'RUNNING'") > 0
                && Instant.now().isBefore(deadline)) {
            sleep();
        }
        jdbcTemplate.update("DELETE FROM eval_dataset WHERE release_id LIKE 'scoring-%'");
        jdbcTemplate.update("DELETE FROM agent WHERE name LIKE 'scoring-%'");
        jdbcTemplate.update("DELETE FROM knowledge_base WHERE name LIKE 'scoring-%'");
    }

    // Scenarios: A run is scored without its agent; A scoring calls no model; A run that asked has no answer
    @Test
    void aRunIsScoredByRuleFromWhatItStoredWithoutItsAgentOrAnyModel() {
        jdbcTemplate.update("DELETE FROM agent WHERE id = ?", agent);
        jdbcTemplate.update("UPDATE eval_case SET required_assertions = '[]', negative_assertions = '[]' WHERE id = ?",
                cases.get("Q-4"));
        int messages = countRows("chat_message", "session_id IN (SELECT id FROM chat_session WHERE eval_run_id = ?)",
                run);

        EvalScoringVO started = service.startScoring(run);

        assertThat(started.getStatus()).isEqualTo(Status.RUNNING);
        assertThat(started.getCasesTotal()).isEqualTo(4);
        assertThat(started.getSupportCorpusSet()).isFalse();
        EvalScoringVO done = awaitFinished(started);
        assertThat(done.getStatus()).isEqualTo(Status.COMPLETED);
        assertThat(done.getCasesDone()).isEqualTo(4);
        UUID scoring = UUID.fromString(done.getId());
        assertThat(scoringMapper.resume(scoring)).as("a completed scoring stays completed").isZero();
        verifyNoInteractions(chatClientRegistry);
        assertThat(countRows("chat_message", "session_id IN (SELECT id FROM chat_session WHERE eval_run_id = ?)", run))
                .isEqualTo(messages);

        assertThat(score(scoring, "Q-3")).containsEntry("answered", false).containsEntry("judged_by", null)
                .containsEntry("only_support_cases", null);
        assertThat(countRows("eval_verdict", "scoring_id = ? AND case_id = ?", scoring, cases.get("Q-3"))).isZero();
        assertThat(countRows("eval_answer_score", "scoring_id = ? AND case_id = ?", scoring, cases.get("Q-5")))
                .isZero();
        assertThat(score(scoring, "Q-1")).containsEntry("answered", true).containsEntry("judged_by", null)
                .containsEntry("claims", null).containsEntry("faithfulness", null)
                .containsEntry("tools_used", "{\"total\": 2, \"counted\": 1}")
                .containsEntry("steps", "{\"total\": 2, \"completed\": 1, \"concludes\": false}")
                .containsEntry("calls_wasted", "{\"total\": 1, \"counted\": 0}");
        assertThat(jdbcTemplate.queryForList("SELECT kind, position, overlap, judge_verdict, verdict FROM eval_verdict "
                + "WHERE scoring_id = ? AND case_id = ? ORDER BY kind DESC, position", scoring, cases.get("Q-1")))
                .extracting(row -> List.of(row.get("kind"), row.get("position"), String.valueOf(row.get("overlap")),
                        String.valueOf(row.get("judge_verdict")), String.valueOf(row.get("verdict"))))
                .containsExactly(List.of("REQUIRED", 0, "true", "null", "null"),
                        List.of("REQUIRED", 1, "true", "null", "null"),
                        List.of("FORBIDDEN", 0, "null", "null", "null"));
        assertThat(service.listWaiting(scoring)).extracting(EvalWaitingItemVO::kind, EvalWaitingItemVO::question)
                .containsExactly(tuple("ANSWER", "Question Q-1"), tuple("ANSWER", "Question Q-2"),
                        tuple("ANSWER", "Question Q-4"));
        EvalScoredCaseVO withoutStatements = service.listResults(scoring).get(3);
        assertThat(withoutStatements.externalId()).isEqualTo("Q-4");
        assertThat(withoutStatements.statements()).isEmpty();
        assertThat(withoutStatements.waits()).as("no statement, but its answer is not judged yet").isTrue();
        assertThat(withoutStatements.claims()).as("not judged yet").isNull();
        assertThat(service.listResults(scoring).get(0).statements()).extracting(StatementVO::text)
                .containsExactly("The refund was declined", "The card had expired", "The refund went through");
        assertThat(withoutStatements.passes()).isNull();
        FiguresVO overall = service.getReport(scoring).overall();
        assertThat(overall.passed()).isZero();
        assertThat(overall.waiting()).isEqualTo(3);
        assertThat(overall.judged()).isZero();
        // Scenario: Nothing judged
        assertThat(overall.overlapAgreement()).as("no statement is settled yet").isNull();
        assertThat(service.getReport(scoring).byDifficulty()).as("every case is of difficulty 1")
                .extracting(DifficultyFiguresVO::difficulty, row -> row.figures().cases()).containsExactly(tuple(1, 4));
    }

    // Scenarios: A case fails on one missing statement; A forbidden statement fails the case; Scores by hand;
    // A statement is missing; An answer judged once
    @Test
    void theJudgeJudgesEachAnswerOnceWithEveryVerdictAndItsClaims() throws Exception {
        jdbcTemplate.update("UPDATE chat_message SET content = 'The refund was declined.' WHERE session_id = ? "
                + "AND role = 'assistant' AND content = ?", sessions.get("Q-2"), ANSWER);
        UUID scoring = completedScoring();

        EvalWaitingItemVO item = service.listWaiting(scoring).get(0);

        assertThat(item.id()).isEqualTo(cases.get("Q-1").toString());
        assertThat(item.answer()).isEqualTo(ANSWER);
        assertThat(item.required()).containsExactly("The refund was declined", "The card had expired");
        assertThat(item.forbidden()).containsExactly("The refund went through");
        assertThat(item.toolResults()).containsExactly(SECTION);
        assertThat(item.statement()).isNull();
        assertThat(JSON.readTree(JSON.writeValueAsString(item)).properties()).extracting(Map.Entry::getKey)
                .containsExactly("id", "kind", "question", "answer", "required", "forbidden", "toolResults",
                        "statement");

        UUID q1 = cases.get("Q-1");
        for (SettleVerdictRequest unfit : List.of(
                judgement(List.of(true), List.of(false), claims(1, 1, 1)),
                judgement(List.of(true, true), List.of(false, false), claims(1, 1, 1)),
                judgement(List.of(true, true), List.of(false), null),
                with(judgement(List.of(true, true), List.of(false), claims(1, 1, 1)), r -> r.getRequired().get(1)
                        .setReason(" ")),
                with(judgement(List.of(true, true), List.of(false), claims(1, 1, 1)), r -> r.getClaims().get(0)
                        .setText("")),
                with(judgement(List.of(true, true), List.of(false), claims(1, 1, 1)), r -> r.setHolds(true)),
                with(judgement(List.of(true, true), List.of(false), claims(1, 1, 1)), r -> r.setReason("why")),
                with(judgement(List.of(true, true), List.of(false), claims(1, 1, 1)), r -> r.setJudge(" ")))) {
            assertThatThrownBy(() -> service.settle(scoring, q1, unfit))
                    .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(400));
        }
        assertThat(service.listWaiting(scoring)).hasSize(3);
        assertThat(score(scoring, "Q-1")).containsEntry("judged_by", null);

        EvalScoredCaseVO madeForbidden = service.settle(scoring, q1,
                judgement(List.of(true, true), List.of(true), claims(4, 3, 2)));

        assertThat(madeForbidden.passes()).isFalse();
        assertThat(madeForbidden.waits()).isFalse();
        assertThat(madeForbidden.judgedBy()).isEqualTo("judge");
        assertThat(madeForbidden.statements()).containsExactly(
                new StatementVO("REQUIRED", 0, "The refund was declined", true, "as stated", "judge"),
                new StatementVO("REQUIRED", 1, "The card had expired", true, "as stated", "judge"),
                new StatementVO("FORBIDDEN", 0, "The refund went through", true, "as stated", "judge"));
        assertThat(madeForbidden.question()).isEqualTo("Question Q-1");
        assertThat(madeForbidden.claims()).containsExactly(new ClaimVO("Claim 1", true, true),
                new ClaimVO("Claim 2", true, true), new ClaimVO("Claim 3", false, true),
                new ClaimVO("Claim 4", false, false));
        assertThat(madeForbidden.faithfulness()).isEqualTo(new ShareVO(3, 4, 0.75));
        assertThat(madeForbidden.relevancy()).isEqualTo(new ShareVO(2, 4, 0.5));
        assertThatThrownBy(() -> service.settle(scoring, q1, judgement(List.of(false, false), List.of(false),
                claims(1, 1, 1)))).isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode())
                .isEqualTo(409));
        assertThat(service.listResults(scoring).get(0).statements().get(0).holds()).as("the first judgement stays")
                .isTrue();
        assertThat(scoringMapper.judge(scoring, q1, "another", "[]", null, null)).isZero();

        EvalScoredCaseVO missing = service.settle(scoring, cases.get("Q-2"),
                judgement(List.of(true, false), List.of(false), claims(1, 1, 1)));
        assertThat(missing.passes()).as("word overlap agrees the second statement is missing").isFalse();
        assertThat(missing.statements().get(1)).isEqualTo(new StatementVO("REQUIRED", 1, "The card had expired", false,
                "as stated", "judge"));
        EvalScoredCaseVO passed = service.settle(scoring, cases.get("Q-4"),
                judgement(List.of(true, true), List.of(false), List.of()));
        assertThat(passed.passes()).isTrue();
        assertThat(passed.faithfulness()).as("no claims").isNull();
        assertThat(passed.relevancy()).isNull();
        assertThat(service.listWaiting(scoring)).isEmpty();

        FiguresVO overall = service.getReport(scoring).overall();
        assertThat(overall).isEqualTo(new FiguresVO(4, 3, 1, 3, 1, 0, 0.3333, 0.25, 0.875, 0.75, 0.5, 0.5, 0.0, null,
                1.0));
        assertThatThrownBy(() -> service.settle(scoring, cases.get("Q-3"), judgement(List.of(), List.of(), List.of())))
                .as("a case without an answer").isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.getCode()).isEqualTo(404));
        assertThatThrownBy(() -> service.settle(scoring, UUID.randomUUID(), judgement(List.of(), List.of(), List.of())))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));
    }

    // Scenario: A conversation scored
    @Test
    void aConversationIsScoredFromItsLastReplyWithTheToolResultsOfEveryTurn() {
        UUID session = sessions.get("Q-1");
        message(session, "assistant", "Which card was it?",
                "{\"askUser\": {\"missingFields\": [\"card\"], \"question\": \"Which card was it?\"}}");
        message(session, "user", "The business card.", null);
        message(session, "assistant", "", "{\"toolCalls\": [{\"id\": \"c2\", \"type\": \"function\", \"name\": \""
                + KnowledgeTools.SEARCH + "\", \"arguments\": \"{}\"}]}");
        message(session, "tool", "Business cards expire after three years.", "{\"toolResponse\": {\"id\": \"c2\", "
                + "\"name\": \"" + KnowledgeTools.SEARCH + "\", \"responseData\": \"x\"}}");
        message(session, "assistant", "The business card had expired, so the refund was declined.", null);
        jdbcTemplate.update("UPDATE eval_agent_case SET turns = 1 WHERE run_id = ? AND case_id = ?", run,
                cases.get("Q-1"));

        EvalWaitingItemVO item = service.listWaiting(completedScoring()).get(0);

        assertThat(item.question()).isEqualTo("Question Q-1");
        assertThat(item.answer()).isEqualTo("The business card had expired, so the refund was declined.");
        assertThat(item.toolResults()).containsExactly(SECTION, "Business cards expire after three years.");
    }

    // Scenario: A Naive answer waits for the judge
    @Test
    void aNaiveAnswerIsJudgedAgainstItsRetrievedSectionsAndHasNoTrajectory() {
        jdbcTemplate.update("UPDATE eval_run SET agent = jsonb_set(agent, '{ragMode}', '\"NAIVE\"'), "
                + "strategies = '[\"naive\"]' WHERE id = ?", run);
        UUID session = sessions.get("Q-1");
        UUID question = jdbcTemplate.queryForObject("SELECT id FROM chat_message WHERE session_id = ? AND role = 'user'",
                UUID.class, session);
        retrievalLog.record(RetrievalLogEntry.retrieval(session, question, "NAIVE", "naive", "refund",
                MetadataFilter.NONE, List.of(guides), List.of(
                        new RetrievedChunk(UUID.randomUUID(), UUID.randomUUID(), guides, "Fees", List.of(),
                                "A declined refund is not charged.", "fees.md", "guides", 1, null, null),
                        new RetrievedChunk(UUID.randomUUID(), UUID.randomUUID(), guides, "", List.of(),
                                "Expired cards are declined.", "cards.md", "guides", 2, null, null)), 1));

        UUID scoring = completedScoring();

        List<EvalWaitingItemVO> waiting = service.listWaiting(scoring);
        assertThat(waiting.get(0).toolResults()).as("the sections, not the tool messages")
                .containsExactly("Fees\n\nA declined refund is not charged.", "Expired cards are declined.");
        assertThat(waiting.get(1).toolResults()).as("a case that retrieved nothing").isEmpty();
        assertThat(score(scoring, "Q-1")).containsEntry("answered", true).containsEntry("tools_used", null)
                .containsEntry("steps", null).containsEntry("calls_wasted", null)
                .containsEntry("only_support_cases", null);
        EvalScoredCaseVO result = service.listResults(scoring).get(0);
        assertThat(result.toolsUsed()).isNull();
        assertThat(result.steps()).isNull();
        assertThat(result.callsWasted()).isNull();
        FiguresVO overall = service.getReport(scoring).overall();
        assertThat(overall.answered()).isEqualTo(3);
        assertThat(overall.toolsUsed()).isNull();
        assertThat(overall.steps()).isNull();
        assertThat(overall.callsWasted()).isNull();
    }

    // Scenario: Nothing was retrieved
    @Test
    void anAnswerWhoseSessionReturnedNothingHasNoSupportedClaim() {
        jdbcTemplate.update("DELETE FROM chat_message WHERE session_id = ? AND role = 'tool'", sessions.get("Q-1"));
        UUID scoring = completedScoring();
        UUID q1 = cases.get("Q-1");
        assertThat(service.listWaiting(scoring).get(0).toolResults()).isEmpty();

        assertThatThrownBy(() -> service.settle(scoring, q1, judgement(List.of(true, true), List.of(false),
                claims(2, 1, 2)))).isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode())
                .isEqualTo(400));
        EvalScoredCaseVO judged = service.settle(scoring, q1, judgement(List.of(true, true), List.of(false),
                claims(2, 0, 2)));

        assertThat(judged.faithfulness()).isEqualTo(new ShareVO(0, 2, 0.0));
    }

    @Test
    void anAnswerJudgedWithoutClaimsLeavesFaithfulnessAndRelevancyEmpty() {
        UUID scoring = completedScoring();

        service.settle(scoring, cases.get("Q-1"), judgement(List.of(true, true), List.of(false), claims(0, 0, 0)));

        // Empty columns, as V20 says, not JSON null.
        assertThat(score(scoring, "Q-1")).containsEntry("claims", "[]").containsEntry("faithfulness", null)
                .containsEntry("relevancy", null);
    }

    @Test
    void aJudgementThatFailsPartWayStoresNothing() {
        UUID scoring = completedScoring();
        doThrow(new IllegalStateException("A statement could not be written.")).when(scoringMapper)
                .judgeStatement(any(), anyBoolean(), anyString(), anyBoolean(), anyString());

        assertThatThrownBy(() -> service.settle(scoring, cases.get("Q-1"),
                judgement(List.of(true, true), List.of(false), claims(0, 0, 0))))
                .hasMessage("A statement could not be written.");

        // The answer's judgement is undone with its statements, so the answer still waits for its judge.
        assertThat(score(scoring, "Q-1")).containsEntry("judged_by", null);
    }

    // Scenarios: A disagreement is settled; The list does not sway the second judge; The same judge twice;
    // Waiting cases are in no mean
    @Test
    void aStatementJudgedAgainstWordOverlapWaitsForASecondJudgeWhoSeesNeitherVerdict() throws Exception {
        jdbcTemplate.update("UPDATE chat_message SET content = 'Nothing to report.' WHERE session_id = ? "
                + "AND role = 'assistant' AND content = ?", sessions.get("Q-2"), ANSWER);
        UUID scoring = completedScoring();
        service.settle(scoring, cases.get("Q-1"), judgement(List.of(true, true), List.of(false), claims(1, 1, 1)));
        EvalScoredCaseVO disputed = service.settle(scoring, cases.get("Q-2"), judgement(List.of(true, true),
                List.of(false), claims(1, 1, 1)));
        service.settle(scoring, cases.get("Q-4"), judgement(List.of(true, true), List.of(false), claims(1, 1, 1)));

        assertThat(disputed.passes()).isNull();
        assertThat(disputed.waits()).isTrue();
        assertThat(disputed.statements()).extracting(StatementVO::holds).containsExactly(null, null, false);
        FiguresVO before = service.getReport(scoring).overall();
        assertThat(before.judged()).isEqualTo(2);
        assertThat(before.waiting()).isEqualTo(1);
        assertThat(before.passRate()).isEqualTo(1.0);
        assertThat(before.passRateAllCases()).isEqualTo(0.5);
        assertThat(before.overlapAgreement()).as("Q-1's and Q-4's two each; Q-2's two wait").isEqualTo(1.0);

        List<EvalWaitingItemVO> waiting = service.listWaiting(scoring);

        assertThat(waiting).extracting(EvalWaitingItemVO::kind, EvalWaitingItemVO::statement).containsExactly(
                tuple("REQUIRED", "The refund was declined"), tuple("REQUIRED", "The card had expired"));
        EvalWaitingItemVO item = waiting.get(0);
        assertThat(item.question()).isEqualTo("Question Q-2");
        assertThat(item.answer()).isEqualTo("Nothing to report.");
        assertThat(item.required()).isNull();
        assertThat(item.forbidden()).isNull();
        assertThat(item.toolResults()).isNull();
        assertThat(JSON.writeValueAsString(waiting)).doesNotContain("as stated").doesNotContain("judge")
                .doesNotContain("true").doesNotContain("false");

        UUID itemId = UUID.fromString(item.id());
        for (String sameJudge : List.of("judge", "JUDGE")) {
            assertThatThrownBy(() -> service.settle(scoring, itemId, second(false, sameJudge)))
                    .as("the first judge again, in any case").isInstanceOfSatisfying(BizException.class,
                            e -> assertThat(e.getCode()).isEqualTo(400));
        }
        assertThatThrownBy(() -> service.settle(scoring, itemId, with(second(false, "second judge"),
                r -> r.setClaims(List.of())))).isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.getCode()).isEqualTo(400));
        assertThatThrownBy(() -> service.settle(scoring, itemId, with(second(false, "second judge"),
                r -> r.setReason(null)))).isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.getCode()).isEqualTo(400));
        assertThatThrownBy(() -> service.settle(scoring, itemId, with(second(false, "second judge"),
                r -> r.setHolds(null)))).isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.getCode()).isEqualTo(400));
        assertThat(service.listWaiting(scoring)).hasSize(2);

        EvalScoredCaseVO settled = service.settle(scoring, itemId, second(false, "second judge"));

        assertThat(settled.externalId()).isEqualTo("Q-2");
        assertThat(settled.passes()).isFalse();
        assertThat(settled.waits()).as("the other statement still waits").isTrue();
        assertThat(settled.statements().get(0)).isEqualTo(new StatementVO("REQUIRED", 0, "The refund was declined",
                false, "not in the answer", "second judge"));
        assertThat(service.listWaiting(scoring)).hasSize(1);
        FiguresVO after = service.getReport(scoring).overall();
        assertThat(after.judged()).isEqualTo(3);
        assertThat(after.passed()).isEqualTo(2);
        assertThat(after.waiting()).isZero();
        assertThat(after.passRate()).isEqualTo(0.6667);
        // Scenario: A disputed statement
        assertThat(after.overlapAgreement()).as("the second judge sided with word overlap: 5 of 5").isEqualTo(1.0);

        assertThatThrownBy(() -> service.settle(scoring, itemId, second(true, "third judge")))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409));
        assertThat(scoringMapper.settle(itemId, true, "again", "another")).isZero();
        assertThat(service.listResults(scoring).get(1).statements().get(0).holds()).as("the first verdict stays")
                .isFalse();

        service.settle(scoring, UUID.fromString(service.listWaiting(scoring).get(0).id()), second(true,
                "second judge"));
        assertThat(service.getReport(scoring).overall().overlapAgreement())
                .as("the second judge sided with the judge on the last one: 5 of 6").isEqualTo(0.8333);
    }

    // Scenarios: An export; Something waits
    @Test
    void aScoringIsExportedOnceNothingWaitsWithEachJudgedAnswerAsItsJudgeReadIt() throws Exception {
        jdbcTemplate.update("UPDATE chat_message SET content = 'Nothing to report.' WHERE session_id = ? "
                + "AND role = 'assistant' AND content = ?", sessions.get("Q-2"), ANSWER);
        UUID scoring = completedScoring();
        assertThatThrownBy(() -> service.export(scoring)).as("every answer waits for its judge")
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409));
        service.settle(scoring, cases.get("Q-1"), judgement(List.of(true, true), List.of(false), claims(2, 1, 2)));
        service.settle(scoring, cases.get("Q-2"), judgement(List.of(true, true), List.of(false), claims(1, 1, 1)));
        service.settle(scoring, cases.get("Q-4"), judgement(List.of(true, true), List.of(false), claims(1, 1, 1)));
        assertThatThrownBy(() -> service.export(scoring)).as("Q-2's statements wait for the second judge")
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409));
        for (EvalWaitingItemVO item : service.listWaiting(scoring)) {
            service.settle(scoring, UUID.fromString(item.id()), second(false, "second judge"));
        }

        EvalScoringExportVO export = service.export(scoring);

        assertThat(export.scoringId()).isEqualTo(scoring.toString());
        assertThat(export.runId()).isEqualTo(run.toString());
        assertThat(export.ragMode()).isEqualTo("AGENTIC");
        assertThat(export.cases()).as("Q-3 has no answer; Q-5 failed").extracting(ExportedCaseVO::externalId)
                .containsExactly("Q-1", "Q-2", "Q-4");
        ExportedCaseVO first = export.cases().get(0);
        assertThat(first.caseId()).isEqualTo(cases.get("Q-1").toString());
        assertThat(first.questionType()).isEqualTo(QuestionType.MULTI_SOURCE);
        assertThat(first.difficulty()).isEqualTo(1);
        assertThat(first.question()).isEqualTo("Question Q-1");
        assertThat(first.answer()).isEqualTo(ANSWER);
        assertThat(first.sources()).containsExactly(SECTION);
        assertThat(first.faithfulness()).isEqualTo(new ShareVO(1, 2, 0.5));
        assertThat(first.relevancy()).isEqualTo(new ShareVO(2, 2, 1.0));
        ExportedCaseVO disputed = export.cases().get(1);
        assertThat(disputed.answer()).isEqualTo("Nothing to report.");
        assertThat(disputed.statements()).extracting(StatementVO::kind, StatementVO::holds, StatementVO::decidedBy)
                .containsExactly(tuple("REQUIRED", false, "second judge"), tuple("REQUIRED", false, "second judge"),
                        tuple("FORBIDDEN", false, "judge"));
        assertThat(export.leftOut()).isZero();

        jdbcTemplate.update("DELETE FROM chat_session WHERE id = ?", sessions.get("Q-4"));
        EvalScoringExportVO afterDelete = service.export(scoring);
        assertThat(afterDelete.cases()).as("Q-4's answer is gone").extracting(ExportedCaseVO::externalId)
                .containsExactly("Q-1", "Q-2");
        assertThat(afterDelete.leftOut()).isEqualTo(1);
        assertThatThrownBy(() -> service.export(UUID.randomUUID()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));
    }

    // Scenario: Two scorings of one run
    @Test
    void aRunsScoringsAreListedLatestFirstEachWithItsOwnResults() {
        UUID first = completedScoring();
        service.settle(first, cases.get("Q-1"), judgement(List.of(true, true), List.of(false), claims(1, 1, 1)));
        UUID second = completedScoring();

        assertThat(service.listScorings(run)).extracting(EvalScoringVO::getId)
                .containsExactly(second.toString(), first.toString());
        assertThat(service.getScoring(second).getStatus()).isEqualTo(Status.COMPLETED);
        assertThat(service.listResults(first).get(0).judgedBy()).isEqualTo("judge");
        assertThat(service.listResults(second).get(0).judgedBy()).isNull();
        assertThat(service.listWaiting(second)).hasSize(3);
        assertThatThrownBy(() -> service.listScorings(UUID.randomUUID()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));
        assertThatThrownBy(() -> service.getScoring(UUID.randomUUID()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));
    }

    // Requirement: A scoring that ends early can go on (a case that cannot be scored)
    @Test
    void aCaseThatCannotBeScoredFailsTheScoringNamingItAndAResumeScoresWhatIsLeft() {
        jdbcTemplate.update("UPDATE eval_case SET expected_hops = '\"not a list\"' WHERE id = ?", cases.get("Q-2"));

        EvalScoringVO failed = awaitFinished(service.startScoring(run));

        assertThat(failed.getStatus()).isEqualTo(Status.FAILED);
        assertThat(failed.getReason()).startsWith("Case Q-2: ");
        assertThat(failed.getCasesDone()).isEqualTo(1);
        UUID scoring = UUID.fromString(failed.getId());
        assertThatThrownBy(() -> service.getReport(scoring)).as("no report until it is completed")
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409));
        assertThatThrownBy(() -> service.listResults(scoring))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409));

        jdbcTemplate.update("UPDATE eval_case SET expected_hops = '[]' WHERE id = ?", cases.get("Q-2"));
        assertThat(service.resumeScoring(scoring).getStatus()).isEqualTo(Status.RUNNING);
        EvalScoringVO done = awaitFinished(failed);

        assertThat(done.getStatus()).isEqualTo(Status.COMPLETED);
        assertThat(done.getReason()).isNull();
        assertThat(done.getCasesDone()).isEqualTo(4);
        assertThat(countRows("eval_answer_score", "scoring_id = ?", scoring)).isEqualTo(4);
        assertThatThrownBy(() -> service.resumeScoring(scoring))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409));
        assertThatThrownBy(() -> service.resumeScoring(UUID.randomUUID()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));
    }

    // Scenario: Going on after a stop
    @Test
    void aStopEndsTheScoringBeforeItsNextCaseAndAResumeScoresTheRest() {
        entered = new CountDownLatch(2);
        release = new CountDownLatch(1);
        doAnswer(call -> {
            entered.countDown();
            if (entered.getCount() == 0) {
                await(release);
            }
            return call.callRealMethod();
        }).when(retrievalLog).listBySession(any());
        EvalScoringVO started = service.startScoring(run);
        await(entered);

        assertThat(service.stopScoring(UUID.fromString(started.getId())).getStatus()).isEqualTo(Status.RUNNING);
        release.countDown();
        EvalScoringVO stopped = awaitFinished(started);

        assertThat(stopped.getStatus()).isEqualTo(Status.STOPPED);
        assertThat(stopped.getCasesDone()).isEqualTo(2);
        assertThat(service.stopScoring(UUID.fromString(started.getId()))).isEqualTo(stopped);
        assertThatThrownBy(() -> service.stopScoring(UUID.randomUUID()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));

        service.resumeScoring(UUID.fromString(started.getId()));
        EvalScoringVO done = awaitFinished(started);
        assertThat(done.getStatus()).isEqualTo(Status.COMPLETED);
        assertThat(done.getCasesDone()).isEqualTo(4);
    }

    // Requirement: One run at a time, never during an import (a scoring is one of them)
    @Test
    void whileAScoringRunsNoOtherScoringRunOrImportStarts() {
        entered = new CountDownLatch(1);
        release = new CountDownLatch(1);
        EvalScoringVO running = service.startScoring(run);
        await(entered);
        int runsBefore = countRows("eval_run", "true");

        assertThatThrownBy(() -> service.startScoring(run))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                .hasMessage("An answer scoring is already running.");
        assertThatThrownBy(() -> service.resumeScoring(UUID.fromString(running.getId())))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                .hasMessage("An answer scoring is already running.");
        // Scenario: A run while a scoring runs
        assertThatThrownBy(() -> runs.startRun(StartEvalRunRequest.builder().datasetId(dataset)
                        .strategies(List.of("naive")).kValues(List.of(3)).build()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                .hasMessage("An answer scoring is running; start the evaluation run when it has finished.");
        assertThatThrownBy(() -> imports.startImport())
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                .hasMessage("An answer scoring is running; start the import when it has finished.");
        assertThat(countRows("eval_scoring", "run_id = ?", run)).isEqualTo(1);
        assertThat(countRows("eval_run", "true")).isEqualTo(runsBefore);

        release.countDown();
        assertThat(awaitFinished(running).getStatus()).isEqualTo(Status.COMPLETED);
    }

    // Requirement: Required and forbidden statements are judged outside the application (which outcomes answer)
    @Test
    void aTerminatedRunHasAnAnswerAndOneThatRanOutOfStepsHasNone() {
        endedWith("Q-6", "TERMINATED", ANSWER, null);
        endedWith("Q-7", "MAX_STEPS", ANSWER, null);

        UUID scoring = completedScoring();

        assertThat(service.listWaiting(scoring)).extracting(EvalWaitingItemVO::question)
                .contains("Question Q-6").doesNotContain("Question Q-7");
        assertThat(score(scoring, "Q-6")).containsEntry("answered", true);
        assertThat(countRows("eval_verdict", "scoring_id = ? AND case_id = ?", scoring, cases.get("Q-6")))
                .isEqualTo(3);
        assertThat(score(scoring, "Q-7")).containsEntry("answered", false);
        assertThat(countRows("eval_verdict", "scoring_id = ? AND case_id = ?", scoring, cases.get("Q-7"))).isZero();
        assertThat(service.getReport(scoring).overall().noAnswer()).isEqualTo(2);
    }

    @Test
    void onlyACompletedAgenticRunIsScored() {
        UUID stopped = insertRun("STOPPED");
        UUID retrieval = jdbcTemplate.queryForObject("""
                INSERT INTO eval_run (dataset_id, strategies, k_values, filters, status, cases_total, finished_at)
                VALUES (?, '["naive"]', '[3]', '{}', 'COMPLETED', 1, now()) RETURNING id""", UUID.class, dataset);

        assertThatThrownBy(() -> service.startScoring(UUID.randomUUID()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));
        for (UUID refused : List.of(stopped, retrieval)) {
            assertThatThrownBy(() -> service.startScoring(refused))
                    .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409));
        }
        assertThat(countRows("eval_scoring", "true")).isZero();
    }

    @Test
    void aScoringWhileAnImportRunsIsRefusedNamingTheImport() {
        UUID held = work.start(BackgroundWork.Kind.IMPORT, "unused", id -> true, UUID::randomUUID);
        try {
            assertThatThrownBy(() -> service.startScoring(run))
                    .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                    .hasMessage("A benchmark import is running; start the scoring when it has finished.");
        } finally {
            work.finished(held);
        }
        assertThat(countRows("eval_scoring", "true")).isZero();
    }

    // Scenario: A run interrupted by a restart (a scoring left RUNNING)
    @Test
    void aScoringLeftRunningByARestartIsMarkedFailedWhenTheNextRunOrScoringStarts() {
        UUID left = leftRunning();

        EvalScoringVO next = awaitFinished(service.startScoring(run));

        assertThat(scoringRow(left)).containsEntry("status", "FAILED")
                .containsEntry("reason", "Interrupted: the backend stopped while the scoring ran.");
        assertThat(next.getStatus()).isEqualTo(Status.COMPLETED);

        UUID resumed = leftRunning();
        EvalScoringVO goneOn = awaitFinished(service.resumeScoring(resumed));
        assertThat(goneOn.getStatus()).as("a scoring a restart left RUNNING can be resumed")
                .isEqualTo(Status.COMPLETED);
        assertThat(goneOn.getCasesDone()).isEqualTo(4);

        UUID another = leftRunning();
        UUID started = UUID.fromString(runs.startRun(StartEvalRunRequest.builder().datasetId(dataset)
                .strategies(List.of("naive")).kValues(List.of(3)).build()).getId());
        assertThat(scoringRow(another)).containsEntry("status", "FAILED");
        Instant deadline = Instant.now().plus(Duration.ofSeconds(60));
        while (runs.getRun(started).getStatus() == EvalRunVO.Status.RUNNING && Instant.now().isBefore(deadline)) {
            sleep();
        }
        assertThat(runs.getRun(started).getStatus()).isNotEqualTo(EvalRunVO.Status.RUNNING);
    }

    private UUID completedScoring() {
        EvalScoringVO done = awaitFinished(service.startScoring(run));
        assertThat(done.getStatus()).isEqualTo(Status.COMPLETED);
        return UUID.fromString(done.getId());
    }

    private UUID leftRunning() {
        return jdbcTemplate.queryForObject("INSERT INTO eval_scoring (run_id, status, cases_total) "
                + "VALUES (?, 'RUNNING', 4) RETURNING id", UUID.class, run);
    }

    private UUID insertRun(String status) {
        String agentJson = "{\"id\": \"" + agent + "\", \"name\": \"a\", \"model\": \"deepseek-flash\", "
                + "\"toolPacks\": [\"payment_platform\"], \"maxModelCalls\": 12, \"maxToolCalls\": 30}";
        return jdbcTemplate.queryForObject("""
                INSERT INTO eval_run (dataset_id, kind, agent_id, agent, strategies, k_values, filters, status,
                                      cases_total, finished_at)
                VALUES (?, 'AGENT', ?, ?::jsonb, '["agentic"]', '[3, 5, 10]', '{}', ?, 5, now()) RETURNING id""",
                UUID.class, dataset, agent, agentJson, status);
    }

    /** A case answered with both required statements, after one search that returned one guide section. */
    private void answered(String externalId) {
        endedWith(externalId, "ANSWERED", ANSWER, null);
    }

    private void endedWith(String externalId, String outcome, String reply, String reason) {
        UUID evalCase = jdbcTemplate.queryForObject("""
                INSERT INTO eval_case (dataset_id, external_id, question, question_type, difficulty, split,
                                       alignment_status, source, required_assertions, negative_assertions,
                                       required_tools, expected_hops)
                VALUES (?, ?, ?, 'MULTI_SOURCE', 1, 'DEV', 'ALIGNED', 'MANUAL',
                        '[{"assertionId": "a1", "text": "The refund was declined"},
                          {"assertionId": "a2", "text": "The card had expired"}]',
                        '["The refund went through"]', '["search_guides", "query_payments"]',
                        '[{"step": 1, "tools": ["search_guides"]},
                          {"step": 2, "operations": ["query_payments.get_payment"]}]')
                RETURNING id""", UUID.class, dataset, externalId, "Question " + externalId);
        cases.put(externalId, evalCase);
        UUID session = jdbcTemplate.queryForObject("INSERT INTO chat_session (agent_id, title, eval_run_id) "
                + "VALUES (?, ?, ?) RETURNING id", UUID.class, agent, externalId, run);
        sessions.put(externalId, session);
        UUID question = message(session, "user", "Question " + externalId, null);
        message(session, "assistant", "", "{\"toolCalls\": [{\"id\": \"c1\", \"type\": \"function\", \"name\": \""
                + KnowledgeTools.SEARCH + "\", \"arguments\": \"{}\"}]}");
        UUID tool = message(session, "tool", SECTION, "{\"toolResponse\": {\"id\": \"c1\", "
                + "\"name\": \"" + KnowledgeTools.SEARCH + "\", \"responseData\": \"x\"}}");
        retrievalLog.record(RetrievalLogEntry.knowledgeTool(session, question, tool, "AGENTIC", KnowledgeTools.SEARCH,
                "hybrid", "refund", MetadataFilter.NONE, List.of(guides), List.of(new RetrievedChunk(UUID.randomUUID(),
                        UUID.randomUUID(), guides, "Refunds", List.of(), SECTION, "guide.md", "guides", 1, null,
                        null)), 1));
        if (outcome.equals("ASKED_USER")) {
            message(session, "assistant", "I found the refund.", null);
        }
        if (!reply.isEmpty()) {
            message(session, "assistant", reply, outcome.equals("ASKED_USER")
                    ? "{\"askUser\": {\"missingFields\": [\"account\"], \"question\": \"" + reply + "\"}}" : null);
        }
        jdbcTemplate.update("""
                INSERT INTO eval_agent_case (run_id, case_id, session_id, outcome, reason, model_calls, tool_calls,
                                             tool_result_chars, records_returned, records_relevant)
                VALUES (?, ?, ?, ?, ?, 2, 1, 27, '[]', '[]')""", run, evalCase, session, outcome, reason);
    }

    /** The judge's judgement of an answer, named "judge", every reason "as stated". */
    private static SettleVerdictRequest judgement(List<Boolean> required, List<Boolean> forbidden,
                                                  List<SettleVerdictRequest.Claim> claims) {
        SettleVerdictRequest request = new SettleVerdictRequest();
        request.setRequired(verdicts(required));
        request.setForbidden(verdicts(forbidden));
        request.setClaims(claims);
        request.setJudge("judge");
        return request;
    }

    private static List<SettleVerdictRequest.Verdict> verdicts(List<Boolean> holds) {
        List<SettleVerdictRequest.Verdict> verdicts = new ArrayList<>();
        for (Boolean each : holds) {
            SettleVerdictRequest.Verdict verdict = new SettleVerdictRequest.Verdict();
            verdict.setHolds(each);
            verdict.setReason("as stated");
            verdicts.add(verdict);
        }
        return verdicts;
    }

    /** {@code total} claims: the first {@code supported} supported, the first {@code relevant} relevant. */
    private static List<SettleVerdictRequest.Claim> claims(int total, int supported, int relevant) {
        List<SettleVerdictRequest.Claim> claims = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            SettleVerdictRequest.Claim claim = new SettleVerdictRequest.Claim();
            claim.setText("Claim " + (i + 1));
            claim.setSupported(i < supported);
            claim.setRelevant(i < relevant);
            claims.add(claim);
        }
        return claims;
    }

    /** A second judge's verdict, with a reason to strip. */
    private static SettleVerdictRequest second(boolean holds, String judge) {
        SettleVerdictRequest request = new SettleVerdictRequest();
        request.setHolds(holds);
        request.setReason(" not in the answer ");
        request.setJudge(judge);
        return request;
    }

    private static SettleVerdictRequest with(SettleVerdictRequest request, Consumer<SettleVerdictRequest> change) {
        change.accept(request);
        return request;
    }

    private UUID message(UUID session, String role, String content, String metadata) {
        return jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content, metadata) "
                + "VALUES (?, ?, ?, ?::jsonb) RETURNING id", UUID.class, session, role, content, metadata);
    }

    private Map<String, Object> score(UUID scoring, String externalId) {
        return jdbcTemplate.queryForMap("SELECT answered, judged_by, claims::text AS claims, "
                + "faithfulness::text AS faithfulness, relevancy::text AS relevancy, tools_used::text AS tools_used, "
                + "steps::text AS steps, calls_wasted::text AS calls_wasted, only_support_cases FROM eval_answer_score "
                + "WHERE scoring_id = ? AND case_id = ?", scoring, cases.get(externalId));
    }

    private Map<String, Object> scoringRow(UUID scoring) {
        return jdbcTemplate.queryForMap("SELECT status, reason, cases_done, finished_at FROM eval_scoring WHERE id = ?",
                scoring);
    }

    private EvalScoringVO awaitFinished(EvalScoringVO scoring) {
        UUID id = UUID.fromString(scoring.getId());
        Instant deadline = Instant.now().plus(Duration.ofSeconds(60));
        Map<String, Object> row = scoringRow(id);
        while ("RUNNING".equals(row.get("status")) && Instant.now().isBefore(deadline)) {
            sleep();
            row = scoringRow(id);
        }
        return EvalScoringFacadeServiceImpl.toVO(scoringMapper.selectById(id));
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(30, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static Path createDirectory() {
        try {
            return Files.createTempDirectory("thinkxecai-scoring-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void sleep() {
        try {
            Thread.sleep(20);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

}
