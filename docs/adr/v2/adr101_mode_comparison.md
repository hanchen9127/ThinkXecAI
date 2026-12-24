# ADR 101: The three modes are compared on shared cases, and DeepEval on a local model cross-checks the judges

- **Status:** Accepted, 2026-12-23; decision 4 amended, 2026-12-24

## Context

A scoring judges one agent run's answers (ADR 099), and an agent run can be of any mode (ADR 100). Each scoring is read
on its own, so the modes are compared by hand. The judges are models working outside the application. Word overlap and
a second judge check the statement verdicts, but nothing checks the faithfulness and relevancy scores, and every check
so far is either a model of the same kind or a coarse rule.

The plan was to check the judges three ways: against word overlap, against DeepEval, and against the owner's own labels
on a fixed sample.

## Options considered

1. **The comparison:** read three scoring reports side by side by hand; or an API and a page that compare two or three
   scorings. If their runs asked different cases: refuse, or compare over the cases all of them scored.
2. **DeepEval's model:** the answering model, DeepSeek; a hosted model of another provider; or a local model.
3. **What DeepEval checks:** the faithfulness and relevancy scores only; or the statements as well, with G-Eval.
4. **Agreement:** each score split into good or not and compared with Cohen's kappa; the rank correlation and the mean
   gap between the scores; or figures with no threshold.
5. **Hand labels:** the owner labels a sample of statements; or none.

## Decision

1. **A comparison of two or three completed scorings** of one dataset, over the cases all of them scored; the count of
   shared cases is shown. For each scoring, over all cases, by question type and by difficulty: retrieval, answers,
   trajectory and cost. A trajectory of Naive or Hybrid is not measured (ADR 100).
2. **DeepEval on a local model** through Ollama, `qwen3:14b` with a 32k context, or `qwen3:8b` if that does not fit.
   Never the model under test: a model tends to rate its own answers too kindly.
3. **DeepEval checks faithfulness, answer relevancy and each required and forbidden statement** (G-Eval), on 120
   answers: 40 cases answered by all three modes, spread across question types, chosen by a fixed rule.
4. **Agreement:** for each score, Spearman correlation and the mean absolute difference; poor if Spearman is below
   0.5 or the difference above 0.15. For the statements, Cohen's kappa; poor if below 0.6. A metric that agrees poorly
   is fixed or removed before 2.0.0. *Amended below: a poor figure is published with its cause.* Word overlap's
   agreement with the final verdicts is in every scoring's report.
5. **No hand labels.** The judges are checked by word overlap, the second judge and DeepEval.
6. **The export** of a completed scoring holds the benchmark's text, so it is kept in a private folder and never
   committed; only the agreement figures are published.

## Consequences

- One page and one write-up compare the three modes on the same cases.
- DeepEval costs no tokens; a run of 120 answers takes a few hours on the GPU.
- The pass rate is checked by a model of another family, not only by the judges.

## Trade-offs

- Without hand labels, every check is a model or a rule. If all of them share a mistake, nothing here finds it. The
  mission's promise of agreement with the owner's labels is dropped.
- A local 14B model is a weaker judge than the judges outside the application. Poor agreement may say more about it than about the judges,
  so a poor figure is read case by case before a metric is fixed or removed.
- DeepEval's claims are its own, not the judge's, so faithfulness is compared as scores, not claim by claim.
- 40 cases per mode give agreement figures overall and per mode, not per question type.

## Amendment, 2026-12-24

Measured, every metric of the cross-check agrees poorly overall, and each time the cause shows on DeepEval's side. On a local 14B
model, DeepEval gives most answers full marks, so its scores do not rank them, and it reads most forbidden statements
as made. A metric is therefore not fixed or removed because of a poor figure. The figures are published with their
causes, and the cross-check is read as a limited check. Changing a metric until a weaker model agrees with it would
make the check worthless.

To run at all on a local GPU, the cross-check also:

- serves the model with one request at a time, so each has the whole 32k context;
- caps each reply at 4,096 tokens, with a repeat penalty of 1.1, because at temperature 0 the model looped on lists;
- lists at most 40 facts from the sources for faithfulness, for the same reason;
- leaves out of faithfulness an answer with more than 40,000 characters of sources, which do not fit the context.
  That left out 15 of the 40 Agentic answers, over a third of Agentic's sample, so its faithfulness figure
  rests on 25 answers.

## Measured

On the 240 test cases ([the report](../../evaluation/three-modes.md)):

- **Pass rate over all cases:** Naive 0.53, Hybrid 0.60, Agentic 0.59. Hybrid against Naive +0.08 (95% interval
  +0.03 to +0.13). Agentic against Hybrid −0.02 (−0.09 to +0.06): +0.12 (+0.03 to +0.22) on the 144 multi-turn
  cases, −0.23 (−0.34 to −0.11) on the 96 single-turn ones, where it asked the user in 28 and so gave no answer.
- **Cost:** 3,650, 3,697 and 147,375 tokens a case.
- **The cross-check,** 120 answers, 40 per mode: faithfulness Spearman 0.20 and mean difference 0.09 over 105 answers;
  relevancy −0.03 and 0.16 over 117; required statements 0.77 agreement and kappa 0.54 over 216; forbidden statements
  0.38 and −0.02 over 120. All four are poor by decision 4, overall.
- **Word overlap** agreed with the final verdict on 0.77, 0.77 and 0.82 of the required statements.
