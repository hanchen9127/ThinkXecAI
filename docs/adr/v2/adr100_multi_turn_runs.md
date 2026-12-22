# ADR 100: Agents of every mode answer the cases, repeatedly, and a simulated user answers an Agentic agent's questions

- **Status:** Accepted, 2026-12-22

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

A model's answer varies between runs at the same temperature, so one run of a case says little about a mode.

## Options considered

- **Modes in a run:** one agent of any mode per run; several agents in one run.
- **Repeats:** inside a run, keyed by case and repeat; one run per repeat.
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
2. **Repeats are inside the run:** 1 to 5, 3 by default. Each case is asked that many times, each in its own session,
   at the agent's fixed temperature. Its results are kept per repeat, and the report gives the mean and the standard
   deviation.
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
10. **Phase 19 has two changes left, not three:** this one (runs, repeats, the simulated user, the screens) and the
    test runs with the cross-check and the published report.
11. **An agent run's kind is `AGENT`**, whatever the agent's mode, read from the run's stored agent. The stored
    `AGENTIC` runs are renamed; the API and the screens follow, before the 2.0.0 release.

## Trade-offs

- Three runs of the same cases cost three times the model calls, and repeats multiply that. The dev check comes with an
  estimate first.
- Keyword matching is crude: an agent that asks well but in other words gets no fact. It is the benchmark's own rule,
  so results stay comparable with it.
- A run with cases that hold facts back cannot start without the private file.
- A Naive or Hybrid agent cannot recover a fact it lacks, so those modes lose on cases that hold facts back. That is
  part of what the comparison should show.
- The trajectory compares Agentic runs only.
