# The three modes' answers on the test split

Naive, Hybrid and Agentic answering the same 240 test cases, with every answer judged: how often an answer passes, how
faithful and relevant it is, how Agentic used its tools, and what each mode costs. Measured on 2026-12-23 and
2026-12-24. The evidence each mode retrieves is in the earlier reports: [Naive](naive-baseline.md),
[Hybrid](hybrid-vs-naive.md) and [Agentic](agentic-vs-hybrid.md).

## In short

- **Hybrid's answers pass more often than Naive's:** 0.60 of the cases against 0.53, a gain of 0.08 (95% interval
  0.03 to 0.13).
- **Agentic and Hybrid pass about as often over all cases:** 0.59 against 0.60, a difference of −0.02 (−0.09 to
  +0.06). That hides two opposite results.
- **On multi-turn cases Agentic passes most often:** 0.54, against Hybrid's 0.42 and Naive's 0.33, a gain of 0.12
  over Hybrid (0.03 to 0.22). A simulated user gives the facts a case holds back, and Agentic answered all 144.
- **On single-turn cases Agentic passes least often:** 0.66, against Hybrid's 0.89. It asked the user a question in
  28 of the 96 cases, and nothing replies to a question in a single-turn case, so those 28 have no answer. In the 68
  it answered, it passed as often as Hybrid.
- **Agentic's answers are the most faithful and relevant,** 0.94 and 0.88 on average, against Hybrid's 0.92 and 0.85
  and Naive's 0.89 and 0.79. The modes are judged against different sources, so this is an indication only.
- **Agentic costs about 40 times as much:** 147,375 tokens a case on average against Hybrid's 3,697, and 9.4 model
  calls against 1.5.
- **The cross-check by DeepEval on a local model is limited.** Every metric agrees poorly overall, for reasons found
  on DeepEval's side. It comes closest on required statements: 0.77 agreement, but a kappa of 0.54, still under the
  threshold of 0.6. See [The cross-check](#the-cross-check).

## Setup

- **The agents:** one agent for each mode, all on `deepseek-flash` with thinking off, temperature 0.3, over the same
  five knowledge bases. Naive searches by vector only, and Hybrid by vector and keyword, 50 sections from each search,
  20 re-ranked. Both search once with the question as written. Agentic searches, reads and looks records up itself
  with the `payment_platform` data tools, at most 12 model calls and 30 tool calls a turn. A multi-turn case's figures
  are summed over its turns.
- **The cases:** the 240 test cases, 96 single-turn and 144 multi-turn. A multi-turn case holds facts back, such as
  the account. When Agentic asks for them, a simulated user gives the facts the question asks for, up to the case's
  number of clarification turns ([ADR 100](../adr/v2/adr100_multi_turn_runs.md)). A single-turn case has none, so a
  question there ends the case without an answer. Naive and Hybrid never ask.
- **Each mode is one run**, every case asked once. No case failed in any run.
- **The scoring** ([ADR 099](../adr/v2/adr099_answer_scoring.md)): an answer passes when each of its case's required
  statements holds and none of its forbidden ones is made. Judges outside the application gave a verdict on every
  statement and listed the answer's claims. Faithfulness is the share of claims supported by the sources, and
  relevancy the share relevant to the question. Word overlap checks each required statement too. Where it disagreed
  with the judge, a second judge, who saw neither verdict, decided.
- **The sources an answer is judged against:** for Naive and Hybrid, the sections their search returned; for Agentic,
  everything its tools returned over all its turns. So faithfulness is not measured against the same sources in each
  mode.
- **Pass rates are over all 240 cases** unless a table says otherwise. A case without an answer counts as not passed.
- **The intervals** are 95% intervals of the mean difference per case, from 10,000 resamples of the cases. **Bold**
  marks one that does not include 0. Where it does, no difference is shown, which is not proof that there is none.
  Two question types have only 20 cases, so results by type are indications only.

## Pass rates

| Questions | Cases | Naive | Hybrid | Agentic |
|---|---|---|---|---|
| All | 240 | 0.53 | 0.60 | 0.59 |
| Simple retrieval | 56 | 0.91 | 0.96 | 0.73 |
| Multi-document | 40 | 0.70 | 0.78 | 0.55 |
| Multi-hop | 48 | 0.35 | 0.46 | 0.56 |
| Temporal / versioned | 20 | 0.20 | 0.60 | 0.55 |
| Tool-use diagnostic | 20 | 0.20 | 0.35 | 0.35 |
| Multi-source | 56 | 0.39 | 0.34 | 0.59 |
| Single-turn | 96 | 0.82 | 0.89 | 0.66 |
| Multi-turn | 144 | 0.33 | 0.42 | 0.54 |

By the case's difficulty, from 1 to 5:

| Difficulty | Cases | Naive | Hybrid | Agentic |
|---|---|---|---|---|
| 1 | 56 | 0.91 | 0.96 | 0.73 |
| 2 | 40 | 0.70 | 0.78 | 0.55 |
| 3 | 48 | 0.35 | 0.46 | 0.56 |
| 4 | 76 | 0.34 | 0.41 | 0.58 |
| 5 | 20 | 0.20 | 0.35 | 0.35 |

In this test split, difficulty follows the question type closely, so the two tables tell the same story.

## Differences in pass rate

Each figure is the mean difference per case, with a plus meaning the first mode passes more often. "Better / worse /
same" counts the cases where the first mode passed and the other did not, the reverse, and where both did the same.

### Hybrid against Naive

| Questions | Cases | Difference | Better / worse / same |
|---|---|---|---|
| All | 240 | **+0.08 (+0.03 to +0.13)** | 30 / 11 / 199 |
| Simple retrieval | 56 | +0.05 (0.00 to +0.12) | 3 / 0 / 53 |
| Multi-document | 40 | +0.07 (−0.05 to +0.20) | 5 / 2 / 33 |
| Multi-hop | 48 | +0.10 (−0.02 to +0.23) | 7 / 2 / 39 |
| Temporal / versioned | 20 | **+0.40 (+0.20 to +0.60)** | 8 / 0 / 12 |
| Tool-use diagnostic | 20 | +0.15 (0.00 to +0.30) | 3 / 0 / 17 |
| Multi-source | 56 | −0.05 (−0.16 to +0.05) | 4 / 7 / 45 |
| Single-turn | 96 | +0.06 (0.00 to +0.12) | 8 / 2 / 86 |
| Multi-turn | 144 | **+0.09 (+0.01 to +0.17)** | 22 / 9 / 113 |

### Agentic against Hybrid

| Questions | Cases | Difference | Better / worse / same |
|---|---|---|---|
| All | 240 | −0.02 (−0.09 to +0.06) | 42 / 46 / 152 |
| Simple retrieval | 56 | **−0.23 (−0.36 to −0.11)** | 2 / 15 / 39 |
| Multi-document | 40 | **−0.23 (−0.40 to −0.03)** | 4 / 13 / 23 |
| Multi-hop | 48 | +0.10 (−0.04 to +0.25) | 9 / 4 / 35 |
| Temporal / versioned | 20 | −0.05 (−0.30 to +0.20) | 3 / 4 / 13 |
| Tool-use diagnostic | 20 | 0.00 (−0.30 to +0.30) | 4 / 4 / 12 |
| Multi-source | 56 | **+0.25 (+0.09 to +0.41)** | 20 / 6 / 30 |
| Single-turn | 96 | **−0.23 (−0.34 to −0.11)** | 6 / 28 / 62 |
| Multi-turn | 144 | **+0.12 (+0.03 to +0.22)** | 36 / 18 / 90 |

Over the 212 cases Agentic answered, it passes more often than Hybrid: +0.10 (+0.03 to +0.17), 42 / 20 / 150. On
the 68 single-turn cases among them, no difference is shown: +0.06 (−0.01 to +0.15).

### Agentic against Naive

| Questions | Cases | Difference | Better / worse / same |
|---|---|---|---|
| All | 240 | +0.06 (−0.01 to +0.14) | 53 / 38 / 149 |
| Simple retrieval | 56 | **−0.18 (−0.32 to −0.04)** | 4 / 14 / 38 |
| Multi-document | 40 | −0.15 (−0.35 to +0.05) | 6 / 12 / 22 |
| Multi-hop | 48 | **+0.21 (+0.06 to +0.35)** | 13 / 3 / 32 |
| Temporal / versioned | 20 | **+0.35 (+0.10 to +0.60)** | 8 / 1 / 11 |
| Tool-use diagnostic | 20 | +0.15 (−0.10 to +0.40) | 5 / 2 / 13 |
| Multi-source | 56 | **+0.20 (+0.04 to +0.36)** | 17 / 6 / 33 |
| Single-turn | 96 | **−0.17 (−0.28 to −0.05)** | 10 / 26 / 60 |
| Multi-turn | 144 | **+0.22 (+0.12 to +0.31)** | 43 / 12 / 89 |

## Answers

Means over the answered cases. The pass rate here is of the answered cases only, so it differs from the tables above
for Agentic.

| Mode | Answered | Pass rate, answered | Faithfulness | Relevancy | Word overlap agrees |
|---|---|---|---|---|---|
| Naive | 240 | 0.53 | 0.89 | 0.79 | 0.77 |
| Hybrid | 240 | 0.60 | 0.92 | 0.85 | 0.77 |
| Agentic | 212 | 0.67 | 0.94 | 0.88 | 0.82 |

By question type:

| Questions | Naive faith. / rel. | Hybrid faith. / rel. | Agentic answered | Agentic pass, answered | Agentic faith. / rel. |
|---|---|---|---|---|---|
| Simple retrieval | 0.93 / 0.83 | 0.96 / 0.91 | 41 of 56 | 1.00 | 0.97 / 0.89 |
| Multi-document | 0.94 / 0.93 | 0.96 / 0.95 | 27 of 40 | 0.81 | 0.96 / 0.93 |
| Multi-hop | 0.88 / 0.75 | 0.92 / 0.76 | 48 of 48 | 0.56 | 0.94 / 0.85 |
| Temporal / versioned | 0.87 / 0.87 | 0.88 / 0.91 | 20 of 20 | 0.55 | 0.95 / 0.91 |
| Tool-use diagnostic | 0.81 / 0.75 | 0.85 / 0.79 | 20 of 20 | 0.35 | 0.94 / 0.90 |
| Multi-source | 0.85 / 0.67 | 0.90 / 0.79 | 56 of 56 | 0.59 | 0.91 / 0.88 |

- **Every unanswered case was single-turn:** 15 simple retrieval and 13 multi-document. On the multi-turn cases,
  Agentic played 0.94 to 1.00 turns with the simulated user on average, depending on the type, and no case ran out
  of turns.
- **Three of Agentic's answers are not text.** The model wrote its tool calls as markup in the reply instead of
  calling the tools, and that markup was stored as the answer and judged as it stands. Since 2.0.0 a chat asks
  such a reply again; evaluation runs still store it as written, so these figures stand
  ([ADR 106](../adr/v2/adr106_verification_fixes.md)).

## Agentic's tool use

Judged by rule over Agentic's answered cases. Naive and Hybrid have a fixed retrieval, so their tool use is not
measured.

| Questions | Required tools used | Expected steps done | Calls that found nothing new |
|---|---|---|---|
| All | 0.97 | 0.97 | 0.19 |
| Simple retrieval | 1.00 | 1.00 | 0.02 |
| Multi-document | 1.00 | 1.00 | 0.01 |
| Multi-hop | 0.93 | 0.94 | 0.28 |
| Temporal / versioned | 0.94 | 0.93 | 0.32 |
| Tool-use diagnostic | 0.98 | 0.97 | 0.31 |
| Multi-source | 0.95 | 0.94 | 0.32 |

- **Records are found now.** With the simulated user's facts, the records Agentic's tools returned hold 0.72 of the
  records a case expects (precision 0.49). In the earlier report, with no one to reply, they held 0.003.
- **No answer rests only on the support cases' knowledge base.**
- A step "done" counts a conclusion as done only when every required statement holds by word overlap, so the figure
  mixes tool use with the answer.

## How the runs ended

"Answered" includes the cases where the model ended the run itself after answering, which the application counts as
`TERMINATED`.

| Mode | Answered | Of which ended by the model | Asked the user | Cut off by a limit | Failed |
|---|---|---|---|---|---|
| Naive | 240 | 36 | 0 | 0 | 0 |
| Hybrid | 240 | 35 | 0 | 0 | 0 |
| Agentic | 212 | 19 | 28 | 0 | 0 |

## Cost

Means per case. The largest prompt is the most any single model call was sent. The cost in yuan is the drop in the
account's balance over each run, rounded.

| Mode | Model calls | Tool calls | Largest prompt, tokens | Total tokens | Run time | Cost |
|---|---|---|---|---|---|---|
| Naive | 1.6 | 1.1 | 2,075 | 3,650 | 13 min | ¥1.20 |
| Hybrid | 1.5 | 1.0 | 2,207 | 3,697 | 13 min | ¥0.82 |
| Agentic | 9.4 | 16.9 | 20,432 | 147,375 | 67 min | ¥9.06 |

Agentic's cost follows the question type: 33,592 tokens a case on simple retrieval and 49,503 on multi-document, but
181,945 to 264,461 on the four multi-turn types, which take one more turn and about 11 to 14 model calls over both.
No turn was cut off by its limits of 12 model calls and 30 tool calls.

## The judges

- **Every answer was judged:** 240 Naive, 240 Hybrid and 212 Agentic, with a verdict on each of 1,923 statements.
- **Word overlap** agreed with the final verdict on 0.77 of Naive's and Hybrid's required statements, and 0.82 of
  Agentic's.
- **A second judge decided** the required statements where word overlap and the first judge disagreed: 105 for
  Naive, 107 for Hybrid and 79 for Agentic, 291 in all. Of those, the second judge found 182 held.

## The cross-check

DeepEval scored a sample of the judged answers on a local model, so that a model of another family checks the
judges ([ADR 101](../adr/v2/adr101_mode_comparison.md)). The sample was 40 cases answered by all three modes, chosen
across question types by a fixed rule: 120 answers. The model was `qwen3:14b` through Ollama, with a 32k context,
temperature 0 and no thinking; the other settings are in
[eval-crosscheck/README.md](../../eval-crosscheck/README.md#what-the-script-sets). No answer failed as a whole. 15 Agentic answers
have more than 40,000 characters of sources, too many for the context, so they are left out of faithfulness only.
Three of them also have no relevancy, because the judge found no claims in their answers, so 117 answers are compared
on relevancy.

The settings changed during the run, as problems showed:

- **The repeat penalty** came last. Faithfulness and relevancy of 102 answers were scored without it, and of the
  other 18 with it, as was the faithfulness of 2 of the 102 whose faithfulness had failed. 10 of the 102, scored
  again with the penalty, changed by 0.02 on average in faithfulness and in relevancy, at most 0.08, so the 102 were
  kept.
- **The limit of 40 facts** came after about 37 Naive and Hybrid answers were scored. Their sources are at most 2,500
  characters, so it is unlikely to have mattered for them.
- **The statements** of all 120 were scored again after G-Eval's scale was fixed: the first scores read every
  statement as not made.

A score's agreement is the rank correlation (Spearman) and the mean absolute difference between the application's
score and DeepEval's. A statement's agreement is percent agreement and Cohen's kappa. A figure is poor when Spearman is
below 0.5, the difference above 0.15, or kappa below 0.6.

| Metric | Compared | Naive | Hybrid | Agentic | All | Poor |
|---|---|---|---|---|---|---|
| Faithfulness, Spearman / difference | 105 answers | 0.22 / 0.11 | 0.29 / 0.08 | −0.12 / 0.08 | 0.20 / 0.09 | yes |
| Relevancy, Spearman / difference | 117 answers | 0.07 / 0.18 | 0.06 / 0.15 | −0.20 / 0.14 | −0.03 / 0.16 | yes |
| Required statements, agree / kappa | 216 | 0.74 / 0.47 | 0.69 / 0.39 | 0.89 / 0.74 | 0.77 / 0.54 | yes |
| Forbidden statements, agree / kappa | 120 | 0.40 / 0.00 | 0.45 / 0.00 | 0.28 / −0.05 | 0.38 / −0.02 | yes |

Every metric agrees poorly overall, and in each case the cause shows on DeepEval's side:

- **DeepEval gives most answers full marks,** so its scores barely rank them. Its relevancy is 1.00 for 89 of 117
  answers, where the application's is 1.00 for 24. Its faithfulness is 1.00 for 66 of 105, the application's for 46.
  The mean difference in faithfulness is small (0.09), but a rank correlation needs scores that differ.
- **DeepEval reads many forbidden statements as made.** It says 74 of the 120 hold, where the judges say 1. A
  forbidden statement is usually a wrong version of a fact, and the local model seems to count an answer that only
  touches the fact as making the claim.
- **On required statements it is closest,** at 0.77 agreement and a kappa of 0.54, still under 0.6. On Agentic's
  alone it reaches 0.89 and 0.74.

A 14B model on a local GPU is a weaker judge than the judges it checks, so poor agreement shows that the two differ,
not that the application's metric is wrong. The metrics are kept as they are, and these figures are published with
their causes.

## What this does not show

- **How much the results change from run to run.** Each mode was run once. The intervals cover the choice of cases,
  not a repeated run.
- **Whether a judge is right.** The judges are models, checked only by word overlap, by each other and by DeepEval,
  and no person labelled the answers.
- **Faithfulness on the same footing.** Each mode is judged against the sources it saw, so a mode that retrieves less
  has fewer claims to support.
- **How Agentic would do with a reply to its single-turn questions,** or with a prompt that asks less often.
- **A comparison with the earlier Agentic report.** That run used another model, `deepseek-chat`, and had no
  simulated user.
