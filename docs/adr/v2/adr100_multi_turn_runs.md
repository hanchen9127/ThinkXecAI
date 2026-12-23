# ADR 100: Agents of every mode answer the cases, and a simulated user answers an Agentic agent's questions

- **Status:** Accepted, 2026-12-22; amends ADR 097 and ADR 099

## Context

An evaluation run asks each case once of one agent in Agentic mode (ADR 097), and a scoring judges the answers it
stored (ADR 099). The three modes cannot be compared on answers yet: Naive and Hybrid agents are only measured on
retrieval, without an answer.

Every case comes with a conversation script. 120 of the 300 cases give every fact in the first message. The other 180
hold some facts back: a user gives them only when asked, in at most 2 to 4 clarification turns. In Phase 18 the
Agentic agent asked the user in 153 of the 240 test cases, and with no one to answer, those cases ended without an
answer.

The benchmark's own simulated user is deterministic. Each held-back fact has one of six categories, such as the
environment, the time or the ids. When the agent's question contains a keyword of a category, the user gives that
category's facts, each fact once; otherwise it answers that it does not have that yet. Each fact also lists trigger
words of its own, which differ from the implementation's keywords for every fact.

A model's answer varies between runs at the same temperature, so one run of a case cannot say how steady a mode is;
v2 accepts that (see 12).

## Options considered

- **Modes in a run:** one agent of any mode per run; several agents in one run.
- **Repeats:** inside a run, keyed by case and repeat; one run per repeat; none, each case once (chosen, see 12).
- **Which cases are conversations:** as each case defines; a run option.
- **The simulated user's rule:** the implementation's keywords; each fact's own triggers; either one.
- **When the turns are spent:** no answer; one last turn told to answer.
- **A Naive or Hybrid reply that asks:** always the answer; a reply ending in a question mark is a question.
- **The keywords:** in the code; in a private file.
- **What is scored in a conversation:** the last reply; every reply.
- **Naive and Hybrid faithfulness and trajectory:** against the retrieved sections and without a trajectory; the
  retrieval read as one search call.
- **The rest of Phase 19:** one change; two; three.
- **An agent run's kind:** `AGENT` with the mode in the agent; a kind per mode; `AGENTIC` for all.

## Decision

Owner, 2026-12-22.

1. **A run takes one agent, in any mode.** Comparing the modes means three runs on the same cases, compared in the
   report.
2. **Each case is asked once**, in its own session, at the agent's fixed temperature (owner, 2026-12-22, see 12).
3. **Conversations are played as each case defines them.** A case that holds facts back is played up to its turn
   limit; a case that gives every fact is asked once.
4. **The simulated user follows the benchmark implementation's keywords.** It is ported to Java and checked against
   that implementation's behaviour, so runs here and there are comparable.
5. **When the turns are spent** and the agent asks again, the case ends without an answer. Asking too much has a cost.
6. **A Naive or Hybrid reply is always the answer.** These modes have no tool to ask with; a rule on punctuation
   would be a guess.
7. **The keywords and the fallback reply are private:** read from a file named by a setting, never committed. Without
   it, a run with cases that hold facts back is refused by name. The tests use the project's own keywords.
8. **The last reply of a conversation is scored**, against every tool result of all its turns. Its trajectory counts
   all its turns' calls.
9. **For Naive and Hybrid**, faithfulness is checked against the sections the run retrieved, and the trajectory is not
   measured: a fixed pipeline has none.
10. **Phase 19 has two changes left, not three:** this one (runs, the simulated user, the screens) and the
    test runs with the cross-check and the published report.
11. **An agent run's kind is `AGENT`**, whatever the agent's mode, read from the run's stored agent. The stored
    `AGENTIC` runs are renamed; the API and the screens follow, before the 2.0.0 release.
12. **Consistency is not measured in v2** (owner, 2026-12-22). Repeats, 1 to 5 per run with the mean and standard
    deviation over them, were built first and then removed before release: each repeat costs one more answer from
    the agent's model and one more judgement, which v2's budget does not allow, not even on a small sample. A later
    version that measures consistency adds repeats back with a migration of its own.
13. **The DeepSeek chat model is named `deepseek-flash`** (owner, 2026-12-23), in the app as well as in what is sent
    to DeepSeek. DeepSeek now lists `deepseek-flash` and `deepseek-v4-pro`; `deepseek-chat` still answers, as
    `deepseek-flash`, but it is an alias DeepSeek may point at another model, so a rerun could ask a different one.
    `V22` moves stored agents to the new name; a run's stored agent keeps the name it was asked under, so the
    Phase 18 runs still say `deepseek-chat`. The dev check of this change is answered by `deepseek-flash`.
    `deepseek-flash` thinks unless told not to, and `deepseek-chat` did not (a test call: 7 of 9 output tokens were
    reasoning), so every DeepSeek request is sent with thinking disabled (owner, 2026-12-23): the agent answers as
    before, and no reasoning tokens are billed at the output rate. With thinking off, DeepSeek ignores top-p.

## Trade-offs

- Three runs of the same cases cost three times the model calls. The dev check comes with an estimate first.
- With one answer per case, the report cannot say whether a pass was luck: v2 shows how good the answers are, not how
  steady.
- Keyword matching is crude: an agent that asks well but in other words gets no fact. It is the benchmark's own rule,
  so results stay comparable with it.
- A run with cases that hold facts back cannot start without the private file.
- A Naive or Hybrid agent cannot recover a fact it lacks, so those modes lose on cases that hold facts back. That is
  part of what the comparison should show.
- The trajectory compares Agentic runs only.
- The Phase 18 figures were answered under the alias `deepseek-chat`, at a time it may have meant another model, so
  they are not strictly comparable with runs on `deepseek-flash`.

## Measured, 2026-12-23

The 60 dev cases were asked of a Naive, a Hybrid and an Agentic agent with the same model (`deepseek-flash`, thinking
off), the same knowledge bases, temperature and system prompt. Each run was scored by rule, then judged outside the
application.

- **Simulated user.** Played against the benchmark's own implementation on the dev cases' recorded questions: 5,760
  replies (80 questions, 36 cases, one at a time and in sequence), all identical.
- **A setting was wrong.** The first Agentic run failed 33 of its 60 cases: the private data-tool retention setting
  named plans the records do not hold, so every lookup by plan broke. The setting was corrected and Agentic rerun, with
  no case failed. Earlier Agentic runs used the same setting, so their record lookups by plan may have broken too.
- **Cost.** About ¥4.4 of DeepSeek for the four runs, the failed one included. Per case, Naive used 1.8 model calls and
  about 4,000 tokens, Hybrid 1.6 and about 3,800, Agentic 11.0 calls, 19.5 tool calls and about 125,000 tokens.
- **Judging.** 22 judges and 3 second judges, with no judgement refused. Word overlap and the judge disagreed on about a
  third of the required statements in every mode: 38 of 106 for Naive, 39 of 106 for Hybrid, 33 of 92 for Agentic; the
  second judge held 9, 14 and 24 of them.

| Mode | Answered | Passed | Pass rate (all 60) | Faithfulness | Relevancy | Tools used | Steps | Wasted calls |
|---|---|---|---|---|---|---|---|---|
| Naive | 60 | 18 | 0.300 (0.300) | 0.855 | 0.803 | – | – | – |
| Hybrid | 60 | 22 | 0.367 (0.367) | 0.883 | 0.854 | – | – | – |
| Agentic | 50 | 38 | 0.760 (0.633) | 0.961 | 0.886 | 0.994 | 0.989 | 0.208 |

- **Reading it.** Agentic answers the multi-hop, temporal and multi-source types far more often (0.60 to 0.79 against
  at most 0.21 for the others); on simple retrieval Hybrid does at least as well (0.93 against 0.88). Agentic's 10 cases without
  an answer ended asking the user. No mode made a forbidden statement, and no Agentic answer rested only
  on support cases. A Naive or Hybrid case that ended with the terminate tool counts as answered.
- **Caveats.** 60 cases, one answer each, so differences of a few cases are noise. The judges are not yet checked
  against hand labels. A review found that a later turn loaded only the agent's last 10 messages, so in the Agentic
  run a case played with the simulated user could lose its question and earlier evidence from turn 2 on; a later turn
  now loads the whole session. The Agentic figures for those cases may therefore understate it.
