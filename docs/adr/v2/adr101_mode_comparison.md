# ADR 101: The three modes are compared on shared cases, and DeepEval on a local model cross-checks the judges

- **Status:** Accepted, 2026-12-23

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
   is fixed or removed before 2.0.0. Word overlap's agreement with the final verdicts is in every scoring's report.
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
