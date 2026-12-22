# ADR 099: Stored answers are scored by rule in the application and judged outside it, and a second judge settles disagreements

- **Status:** Accepted, 2026-12-22; amended the same day: the judge model is retired, and the judge works outside
  the application

## Context

An evaluation run stores an agent's answers, its trace and its cost (ADR 097), but nothing says whether an answer is
right. Each case lists the statements a right answer must support and a statement it must not make, the tools and steps
expected of the agent, and a reference answer.

A simple scorer exists for the required statements: a statement counts as supported when its text, or at least half of
its character pairs, is in the answer. Tried on the 300 cases' own reference answers, it supports 530 of 530 required
statements, and 5 of 530 against another case's answer. It also finds 16 of 300 forbidden statements in those right
answers, because a wrong statement shares its words with the right one. So word overlap can check the required
statements but not the forbidden ones.

## Options considered

- **The judge:** Qwen; Gemini; both on every answer; a judge outside the application.
- **An unusable reply, or a disagreement with word overlap:** one retry, then "not judged"; count as a fail; a second
  judge.
- **How the second judge's verdicts arrive:** two API calls; a file outside the application.
- **When answers are scored:** during the run; afterwards, from what the run stored.

## Decision

1. **The judge works outside the application**, as the second judge does. The judge model first chosen, Qwen, is
   retired: on the development answers each answer took about 30,000 tokens, its long calls timed out after
   2 minutes, and the tokens are not available (owner, 2026-12-22). The application calls no model to score.
2. **Scoring is a job of its own on a completed run.** It reads the stored answers and traces and never asks the agent
   again. It scores each case by rule and lists each answer for the judge; a run can have several scorings.
3. **What is judged.** The answer is the run's last reply. A run that ended asking the user has none; it is counted as
   "no answer" and is not judged. One API call lists the answers not yet judged, with their questions, statements and
   tool results, and another stores one judgement per answer, with the judge's name:
   - **Statements:** whether the answer supports each required statement and makes each forbidden one, each with a
     reason. A case passes when every required statement is supported and no forbidden one is made.
   - **Faithfulness** (RAGAS): the answer is split into claims; the score is the share that the tool results of its
     trace support.
   - **Answer relevancy** (DeepEval): the share of those claims that are relevant to the question.

   A judgement that leaves out a verdict, or gives one not asked for, is refused and stores nothing.
4. **The second judge** decides a required statement on which the judge and word overlap disagree. It is listed with
   the question, the answer and the statement only, without either verdict, and must not be the first judge. Its
   verdict is final. A case that waits is in no mean of what it waits for, and is counted.
5. **Trajectory, by rule.** No model is asked:
   - **Tools:** the share of the case's required tools that were used. A search tool of a corpus counts as used when a
     knowledge tool returned a section of that corpus; a data tool, when one of its operations returned.
   - **Steps:** the share of the case's expected steps completed: the searches, the lookups it names, and the conclusion,
     which is complete when every required statement is supported.
   - **Wasted calls:** the share of tool calls that repeated an earlier one, or returned no section or record that was
     new.
   - **Shortcuts:** an answer resting only on support cases is flagged. Which corpus holds them is a private setting,
     `THINKXECAI_SUPPORT_CORPUS`; without it the flag is not measured. Free SQL, hidden audit data and today's state
     for a past question cannot be reached in a run (ADR 092 to 094), so they are not measured.
6. **A scoring is complete** once every case is scored by rule; the report counts the answers whose pass still waits
   for a judge. A disputed statement of an answer that already fails is still listed for the second judge.

## Trade-offs

- The report is final only once the judges have judged every answer and settled every disagreement.
- Judging is not repeated by the application: rescoring a run with another judge means judging every answer again
  outside it. Each verdict keeps its judge's name, so the judges' results can be told apart.
- Case questions, answers and retrieved text go to whoever judges outside the application. The waiting list has no
  size limit: about 610,000 characters for the 26 dev answers, so several megabytes for a test run. A limit can come
  when that matters.
- The conclusion step repeats the statements' result, so steps and statements are not independent.
- "Nothing new" also counts a search that confirms what is known. It shows cost, not a mistake.
- Whether the judges are right is checked against hand labels before results are published.

## Measured, 2026-12-22

The last Agentic dev check's runs were scored on copies of their databases: 60 cases, 26 with an answer, 41 required
and 26 forbidden statements, about 610,000 characters of tool results.

- **Time.** Scoring by rule took 13 seconds for the three runs. Five judges, working at once, judged the 26 answers in
  under 4 minutes; three second judges settled the disputes in about 2 minutes. The judges used about 870,000 tokens
  in all. No judgement was refused.
- **Word overlap and the judge** disagreed on 11 of the 41 required statements (27%): 6 that overlap found and the
  judge did not, 5 the other way. The second judge sided with the judge on 10 of the 11. Word overlap is too coarse to
  decide a statement alone, so it only selects what a second judge reads.
- **Results.** 20 of the 26 answers pass (0.769; 0.333 over all 60 cases), and no forbidden statement was made.
  Faithfulness 0.960 and relevancy 0.904, as means per answer, over 493 claims. Tools used 0.947, steps 0.923, wasted
  calls 0.068. No answer rested only on support cases.
- **Caveats.** The judges' reading of tool results was garbled for part of one answer by the console's encoding, so
  one of its claims may be marked supported too generously; items are now read from a file. The figures are not yet
  checked against hand labels.
