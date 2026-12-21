# Agentic against Hybrid on the test split

Agentic against [Hybrid](hybrid-vs-naive.md) and the [Naive baseline](naive-baseline.md): the evidence it found, how its
runs ended and what they cost. Measured on 2026-12-21.

**This report does not measure whether the answers are right.** Recall and precision show which evidence reached the
model, not what it made of it. The answers of all three modes are measured in Phase 19.

## In short

- **Agentic's first 10 sections hold less of the evidence than Hybrid's:** 0.403 of it on average against 0.530, 0.127
  less (95% interval 0.069 to 0.186). All four metrics are lower. Against Naive no difference is shown over all questions.
- **The gap comes from what the agent searched for first.** Its first 10 sections always come from its first search, which
  is Hybrid's search with a text the agent wrote. What its other searches found does not count there.
- **By the end of a run it has found most of the evidence:** 0.812 of it (0.774 to 0.847), among 53 sections on average.
  This cannot be compared with Hybrid's 0.530, which is over 10 sections; Hybrid was not measured with as many.
- **Single-turn questions lose the most recall.** Recall is clearly lower for simple retrieval and multi-document questions
  than Hybrid's. For multi-hop, temporal, tool-use and multi-source questions no difference in recall is shown.
- **Most multi-turn cases ended with a question.** 131 of 144 asked the user, which nothing answers here. No record of an
  account was looked up in any case, so this run does not test the tools that do that.
- **It also asked in 22 of the 96 single-turn cases,** which have no further message to give.
- **Cost:** 51,378 tokens, 5.5 model calls and 9.0 tool calls a case on average. No case was cut off by a limit.

## Setup

- **Agentic:** one agent on `deepseek-chat`, temperature 0.3, with the five knowledge bases and the `payment_platform`
  data tools, at most 12 model calls and 30 tool calls a case. Its search tool runs the Hybrid search below.
- **Hybrid:** 50 sections from each search, 20 re-ranked, the default. **Naive:** vector search only. Both search once with
  the question as written and call no chat model; their figures come from the runs of 2026-12-17.
- **Corpus, cases and scoring** are those of the earlier reports: 813 sections and 240 test cases, 96 single-turn and 144
  multi-turn. Agentic gets each case's opening message only. A case's date is the run's clock.
- **Measured:** 238 cases. One has no expected section, and one failed because the model's reply broke off.
  The figures below for Hybrid and Naive are over the same 238, so they differ slightly from the earlier reports.
- **One run.** Agentic does not give the same result twice. The intervals cover the choice of questions, not how much a
  repeated run would differ.
- **An earlier run was stopped** after 120 of these cases because of its token use. The prompts were then shortened
  ([ADR 098](../adr/v2/adr098_agentic_prompt_size.md)) and checked on the dev split. The changes were
  chosen from the run's token use and from what filled its prompts, not from its recall or precision. Its results are
  not used here.

## How to read the ranking

The terms are explained in the [Hybrid report](hybrid-vs-naive.md#terms). One thing differs: Hybrid ranks its sections by
relevance, while Agentic's are ranked **in the order the agent first retrieved them**, over all its searches and reads.

One search returns 10 sections, and in every case the first sections came from a search. So the figures at k 3, 5 and
10 are those of **the agent's first search**, and evidence found later counts only in
[Evidence by the end of a run](#evidence-by-the-end-of-a-run).
That first search ran Hybrid's pipeline over the same five knowledge bases, in all but one case without a filter. What
differs from Hybrid is the search text, which was never the question as written. In 233 of the 240 cases the agent also
sent two searches at once, and only the first of them counts here. So the gap can come from rewording the question, from
splitting it between searches, or from both; this run cannot tell them apart.

## Overall

### k = 3

| Mode | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|
| Naive | 0.1936 | 0.1134 | 0.2255 | 0.1746 |
| Hybrid | 0.3334 | 0.2017 | 0.3880 | 0.3077 |
| Agentic | 0.2249 | 0.1457 | 0.2493 | 0.2044 |

### k = 5

| Mode | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|
| Naive | 0.2594 | 0.0924 | 0.2486 | 0.2039 |
| Hybrid | 0.4165 | 0.1546 | 0.4102 | 0.3435 |
| Agentic | 0.2963 | 0.1160 | 0.2743 | 0.2367 |

### k = 10

| Mode | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|
| Naive | 0.3845 | 0.0697 | 0.2671 | 0.2518 |
| Hybrid | 0.5303 | 0.1008 | 0.4257 | 0.3883 |
| Agentic | 0.4029 | 0.0794 | 0.2883 | 0.2783 |

### Recall at k = 10 by question type

| Questions | Measured | Naive | Hybrid | Agentic |
|---|---|---|---|---|
| All | 238 | 0.384 | 0.530 | 0.403 |
| Simple retrieval | 55 | 0.600 | 0.709 | 0.455 |
| Multi-document | 40 | 0.512 | 0.562 | 0.375 |
| Multi-hop | 48 | 0.312 | 0.490 | 0.427 |
| Temporal / versioned | 20 | 0.280 | 0.429 | 0.355 |
| Tool-use diagnostic | 20 | 0.229 | 0.450 | 0.352 |
| Multi-source | 55 | 0.233 | 0.430 | 0.387 |
| Single-turn | 95 | 0.563 | 0.647 | 0.421 |
| Multi-turn | 143 | 0.266 | 0.453 | 0.391 |

## Differences at k = 10

Each figure is the mean difference per question, Agentic minus the other mode, so a plus means that Agentic is better. Its
95% interval is in brackets (10,000 resamples of the questions). **Bold** marks an interval that does not include 0. Where
it does, no difference is shown: that is not proof that there is none.

Two question types have only 20 cases, so results by type are indications only. An interval that ends close to 0, such as
the MRR of multi-hop questions against Hybrid, could include it with another resampling.

### Agentic against Hybrid

| Questions | Measured | Recall | Precision | MRR | nDCG | Recall better / worse / same |
|---|---|---|---|---|---|---|
| All | 238 | **−0.127 (−0.186 to −0.069)** | **−0.021 (−0.032 to −0.010)** | **−0.137 (−0.191 to −0.085)** | **−0.110 (−0.152 to −0.068)** | 40 / 78 / 120 |
| Simple retrieval | 55 | **−0.255 (−0.400 to −0.109)** | **−0.025 (−0.040 to −0.011)** | **−0.121 (−0.222 to −0.017)** | **−0.155 (−0.259 to −0.051)** | 4 / 18 / 33 |
| Multi-document | 40 | **−0.188 (−0.275 to −0.100)** | **−0.038 (−0.055 to −0.020)** | **−0.155 (−0.269 to −0.039)** | **−0.143 (−0.212 to −0.072)** | 1 / 15 / 24 |
| Multi-hop | 48 | −0.062 (−0.188 to +0.062) | −0.013 (−0.037 to +0.013) | **−0.127 (−0.256 to −0.004)** | −0.080 (−0.178 to +0.012) | 9 / 11 / 28 |
| Temporal / versioned | 20 | −0.074 (−0.241 to +0.074) | −0.015 (−0.065 to +0.030) | −0.191 (−0.380 to +0.007) | −0.111 (−0.239 to +0.009) | 7 / 7 / 6 |
| Tool-use diagnostic | 20 | −0.098 (−0.292 to +0.102) | −0.025 (−0.070 to +0.020) | −0.176 (−0.383 to +0.035) | −0.116 (−0.286 to +0.064) | 5 / 9 / 6 |
| Multi-source | 55 | −0.043 (−0.155 to +0.073) | −0.015 (−0.044 to +0.013) | **−0.117 (−0.229 to −0.006)** | −0.065 (−0.145 to +0.016) | 14 / 18 / 23 |
| Single-turn | 95 | **−0.226 (−0.321 to −0.132)** | **−0.031 (−0.042 to −0.019)** | **−0.135 (−0.211 to −0.054)** | **−0.149 (−0.217 to −0.081)** | 5 / 33 / 57 |
| Multi-turn | 143 | −0.062 (−0.133 to +0.007) | −0.015 (−0.032 to +0.001) | **−0.139 (−0.211 to −0.067)** | **−0.084 (−0.138 to −0.030)** | 35 / 45 / 63 |

### Agentic against Naive

| Questions | Measured | Recall | Precision | MRR | nDCG | Recall better / worse / same |
|---|---|---|---|---|---|---|
| All | 238 | +0.018 (−0.040 to +0.075) | +0.010 (−0.001 to +0.021) | +0.021 (−0.029 to +0.071) | +0.027 (−0.014 to +0.067) | 68 / 51 / 119 |
| Simple retrieval | 55 | −0.145 (−0.291 to 0.000) | −0.015 (−0.029 to 0.000) | −0.003 (−0.091 to +0.089) | −0.036 (−0.129 to +0.056) | 5 / 13 / 37 |
| Multi-document | 40 | **−0.138 (−0.237 to −0.037)** | **−0.028 (−0.048 to −0.008)** | **−0.161 (−0.274 to −0.056)** | **−0.125 (−0.201 to −0.055)** | 3 / 13 / 24 |
| Multi-hop | 48 | +0.115 (0.000 to +0.229) | +0.023 (0.000 to +0.046) | **+0.123 (+0.026 to +0.222)** | **+0.112 (+0.031 to +0.194)** | 15 / 6 / 27 |
| Temporal / versioned | 20 | +0.075 (−0.068 to +0.204) | +0.020 (−0.030 to +0.060) | +0.006 (−0.215 to +0.222) | +0.029 (−0.099 to +0.144) | 11 / 5 / 4 |
| Tool-use diagnostic | 20 | +0.122 (−0.079 to +0.322) | +0.040 (−0.010 to +0.090) | +0.061 (−0.115 to +0.257) | +0.094 (−0.056 to +0.264) | 10 / 4 / 6 |
| Multi-source | 55 | **+0.154 (+0.046 to +0.264)** | **+0.035 (+0.011 to +0.060)** | +0.079 (−0.024 to +0.184) | **+0.100 (+0.023 to +0.180)** | 24 / 10 / 21 |
| Single-turn | 95 | **−0.142 (−0.237 to −0.047)** | **−0.020 (−0.032 to −0.008)** | −0.069 (−0.139 to 0.000) | **−0.074 (−0.136 to −0.012)** | 8 / 26 / 61 |
| Multi-turn | 143 | **+0.125 (+0.060 to +0.190)** | **+0.029 (+0.014 to +0.045)** | **+0.081 (+0.015 to +0.148)** | **+0.093 (+0.044 to +0.142)** | 60 / 25 / 58 |

## Evidence by the end of a run

Every section the agent retrieved in a case, however late:

| Questions | Measured | Recall | Precision | Sections retrieved |
|---|---|---|---|---|
| All | 238 | 0.812 (0.774 to 0.847) | 0.033 | 53.2 |
| Simple retrieval | 55 | 0.836 (0.727 to 0.927) | 0.026 | 40.4 |
| Multi-document | 40 | 0.800 (0.725 to 0.875) | 0.032 | 55.2 |
| Multi-hop | 48 | 0.792 (0.708 to 0.865) | 0.030 | 54.6 |
| Temporal / versioned | 20 | 0.744 (0.623 to 0.854) | 0.039 | 64.9 |
| Tool-use diagnostic | 20 | 0.815 (0.708 to 0.908) | 0.044 | 56.8 |
| Multi-source | 55 | 0.837 (0.764 to 0.905) | 0.039 | 57.6 |
| Single-turn | 95 | 0.821 (0.753 to 0.884) | 0.028 | 46.6 |
| Multi-turn | 143 | 0.806 (0.760 to 0.849) | 0.037 | 57.5 |

Business and runtime records, in the cases that expect any. All of them are multi-turn:

| Questions | Measured | Recall | Precision |
|---|---|---|---|
| Multi-hop | 48 | 0.003 (0.000 to 0.010) | 0.021 |
| Temporal / versioned | 20 | 0.000 (0.000 to 0.000) | 0.000 |
| Tool-use diagnostic | 20 | 0.008 (0.000 to 0.025) | 0.050 |
| Multi-source | 55 | 0.003 (0.000 to 0.009) | 0.018 |
| Multi-turn | 143 | 0.003 (0.000 to 0.008) | 0.021 |

The records are low by the design of this run. A tool that looks up an account's records is offered only once the user's
messages give the account and the environment, and no opening message led to such a lookup. The only data tool called was
the service status, which needs neither: 100 calls in 88 cases. So these figures follow from that rule. They do not show
whether the agent would guess an account, nor how well it uses records once it has the facts.

## How the runs ended

"Answered" includes one run that the agent ended itself after answering, which the application counts as `TERMINATED`. "Cut
off by a limit" is its `MODEL_CALLS` and `MAX_STEPS`.

| Questions | Cases | Answered | Asked the user | Cut off by a limit | Failed |
|---|---|---|---|---|---|
| All | 240 | 86 | 153 | 0 | 1 |
| Simple retrieval | 56 | 46 | 10 | 0 | 0 |
| Multi-document | 40 | 28 | 12 | 0 | 0 |
| Multi-hop | 48 | 8 | 40 | 0 | 0 |
| Temporal / versioned | 20 | 2 | 18 | 0 | 0 |
| Tool-use diagnostic | 20 | 0 | 20 | 0 | 0 |
| Multi-source | 56 | 2 | 53 | 0 | 1 |
| Single-turn | 96 | 74 | 22 | 0 | 0 |
| Multi-turn | 144 | 12 | 131 | 0 | 1 |

## Cost

Means per case, without the failed one. The largest prompt is the most one model call was sent.

| Questions | Model calls | Tool calls | Largest prompt, tokens | Total tokens | Tool results, characters |
|---|---|---|---|---|---|
| All | 5.5 | 9.0 | 13,602 | 51,378 | 24,047 |
| Simple retrieval | 4.3 | 6.4 | 11,083 | 35,670 | 18,579 |
| Multi-document | 5.7 | 8.8 | 13,994 | 55,063 | 25,025 |
| Multi-hop | 5.6 | 9.3 | 13,478 | 50,404 | 23,587 |
| Temporal / versioned | 6.5 | 11.6 | 16,451 | 69,571 | 30,614 |
| Tool-use diagnostic | 5.9 | 10.3 | 14,565 | 56,113 | 25,832 |
| Multi-source | 5.9 | 10.3 | 14,604 | 57,205 | 26,270 |
| Single-turn | 4.9 | 7.4 | 12,296 | 43,751 | 21,265 |
| Multi-turn | 5.9 | 10.2 | 14,479 | 56,499 | 25,915 |

- **In total:** 12.3 million tokens in 33 minutes, one case at a time, the failed case included. The
  call that reads a case's conditions before each run is not counted. Naive and Hybrid use no chat model tokens for retrieval.
- **Limits:** two cases used all 12 model calls. The last call is made without tools, so both answered from what they had
  found by then. The most tool calls in a case were 22 of 30, and the largest prompt was 29,136 tokens.

## What this does not show

- Whether an answer is correct, complete or faithful to its sources, in any mode.
- Whether the additional sections help the model or distract it: about 1 in 30 of those it retrieved is relevant.
- How a case goes on once the user replies, and with it how well the account's records are looked up and used.
- How much the results change from run to run.
