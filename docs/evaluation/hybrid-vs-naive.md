# Hybrid against Naive on the test split

Hybrid, with and without its re-ranker, against the [Naive baseline](naive-baseline.md). Measured on 2026-12-17.
Hybrid's settings and the default mode were chosen on the dev split only
([ADR 090](../adr/v2/adr090_hybrid_counts_and_default.md)), and the setups and the way to read the figures were
fixed before Hybrid was first run on the test split. No setting was changed afterwards.

## In short

- **Hybrid finds more than Naive.** Its first 10 sections hold, on average, 0.532 of a question's evidence against
  0.387: 0.145 more (95% interval 0.104 to 0.188). All four metrics rise.
- **The re-ranker adds to it.** With it, recall is 0.030 higher (0.006 to 0.054) than without it at the same setting,
  and 0.058 higher (0.027 to 0.090) than with 20 sections from each search, which had been nearly as good on dev.
- **Most of the gain comes from adding keyword search.** Without the re-ranker, Hybrid is still 0.115 (0.073 to 0.158)
  ahead of Naive.
- **Not every question type clearly gains.** Over Naive, no gain is shown for multi-document questions in any
  metric, nor for temporal ones in recall or precision. For simple retrieval no gain from the re-ranker is shown: it
  pushed the evidence of 3 of the 55 questions out of the first 10 sections.

## Setup

| Name | From each search | Re-ranked | Where it applies |
|---|---|---|---|
| Naive | vector search only | none | the Naive mode |
| Hybrid 50 / 20 | 50 | 20 | the Hybrid mode, the default |
| Hybrid 50, no re-ranking | 50 | none | Hybrid with `THINKXECAI_HYBRID_RERANK_CANDIDATES=0`, for machines without an NVIDIA GPU |
| Hybrid 20, no re-ranking | 20 | none | the best setup without re-ranking on dev |

- **Corpus, cases and scoring** are those of the baseline: 813 sections in five knowledge bases, `path-content`
  embeddings from bge-m3, 240 test cases of which 239 are measured, retrieval only, no metadata filter.
- **Runs:** each setup ran twice and gave the same rankings. Naive gave the baseline's figures for every question.
- **Time per question:** about 0.2 s with the re-ranker, on an RTX 5080 Laptop GPU, and 0.03 s without it or in Naive.

## Terms

- **k:** how many sections are returned; a question is scored on its first k. Both modes use 10.
- **Recall:** the part of a question's relevant sections that are among the first k.
- **Precision:** the part of the first k sections that are relevant.
- **MRR:** 1 divided by the rank of the first relevant section among the first k, 0 when there is none: 1 for first
  place, 0.5 for second.
- **nDCG:** how many of the relevant sections are among the first k and how high they stand; 1 when the first k are as
  good as they can be.
- **Dev and test split:** the benchmark's questions in two parts. Settings are chosen on the 60 dev questions and
  checked on the test questions.

Every figure is the mean over the questions, so each question counts the same however many relevant sections it has.

## Overall

### k = 3

| Setup | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|
| Naive | 0.1927 | 0.1130 | 0.2245 | 0.1739 |
| Hybrid 50 / 20 | 0.3341 | 0.2022 | 0.3877 | 0.3077 |
| Hybrid 50, no re-ranking | 0.2999 | 0.1813 | 0.3508 | 0.2780 |
| Hybrid 20, no re-ranking | 0.2941 | 0.1757 | 0.3403 | 0.2734 |

### k = 5

| Setup | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|
| Naive | 0.2583 | 0.0921 | 0.2476 | 0.2031 |
| Hybrid 50 / 20 | 0.4168 | 0.1548 | 0.4099 | 0.3433 |
| Hybrid 50, no re-ranking | 0.3981 | 0.1439 | 0.3740 | 0.3200 |
| Hybrid 20, no re-ranking | 0.3868 | 0.1389 | 0.3648 | 0.3125 |

### k = 10

| Setup | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|
| Naive | 0.3870 | 0.0703 | 0.2666 | 0.2524 |
| Hybrid 50 / 20 | 0.5323 | 0.1013 | 0.4253 | 0.3889 |
| Hybrid 50, no re-ranking | 0.5023 | 0.0929 | 0.3917 | 0.3596 |
| Hybrid 20, no re-ranking | 0.4741 | 0.0879 | 0.3797 | 0.3466 |

## Differences at k = 10

Each figure is the mean difference per question, the first setup named minus the second, so a plus means that the first
is better. Its 95% interval is in brackets (both setups answer the same questions; 10,000 resamples of the questions).
The last column counts the questions whose recall is better, worse or the same with the first setup.

**Bold** marks an interval that does not include 0. Where it does, no difference is shown: that is not proof that there
is none.

### Hybrid 50 / 20 against Naive

| Questions | Measured | Recall | Precision | MRR | nDCG | Recall better / worse / same |
|---|---|---|---|---|---|---|
| All | 239 | **+0.145 (+0.104 to +0.188)** | **+0.031 (+0.022 to +0.040)** | **+0.159 (+0.116 to +0.201)** | **+0.136 (+0.106 to +0.166)** | 76 / 15 / 148 |
| Simple retrieval | 55 | **+0.109 (+0.018 to +0.200)** | **+0.011 (+0.002 to +0.020)** | **+0.118 (+0.054 to +0.182)** | **+0.118 (+0.059 to +0.178)** | 7 / 1 / 47 |
| Multi-document | 40 | +0.050 (−0.037 to +0.138) | +0.010 (−0.008 to +0.028) | −0.006 (−0.123 to +0.106) | +0.017 (−0.057 to +0.091) | 8 / 4 / 28 |
| Multi-hop | 48 | **+0.177 (+0.083 to +0.271)** | **+0.035 (+0.017 to +0.054)** | **+0.250 (+0.166 to +0.340)** | **+0.192 (+0.132 to +0.254)** | 16 / 2 / 30 |
| Temporal / versioned | 20 | +0.149 (−0.009 to +0.312) | +0.035 (−0.015 to +0.080) | **+0.197 (+0.026 to +0.366)** | **+0.140 (+0.012 to +0.272)** | 8 / 2 / 10 |
| Tool-use diagnostic | 20 | **+0.221 (+0.125 to +0.329)** | **+0.065 (+0.035 to +0.095)** | **+0.237 (+0.075 to +0.403)** | **+0.211 (+0.121 to +0.302)** | 11 / 0 / 9 |
| Multi-source | 56 | **+0.193 (+0.102 to +0.285)** | **+0.048 (+0.025 to +0.071)** | **+0.197 (+0.112 to +0.286)** | **+0.164 (+0.104 to +0.226)** | 26 / 6 / 24 |

### Hybrid without re-ranking against Naive

With 50 sections from each search:

| Questions | Measured | Recall | Precision | MRR | nDCG | Recall better / worse / same |
|---|---|---|---|---|---|---|
| All | 239 | **+0.115 (+0.073 to +0.158)** | **+0.023 (+0.014 to +0.031)** | **+0.125 (+0.085 to +0.164)** | **+0.107 (+0.080 to +0.135)** | 67 / 18 / 154 |
| Simple retrieval | 55 | **+0.164 (+0.055 to +0.273)** | **+0.016 (+0.005 to +0.027)** | **+0.139 (+0.079 to +0.201)** | **+0.146 (+0.091 to +0.201)** | 10 / 1 / 44 |
| Multi-document | 40 | 0.000 (−0.100 to +0.100) | 0.000 (−0.020 to +0.020) | +0.016 (−0.101 to +0.125) | +0.013 (−0.065 to +0.088) | 7 / 6 / 27 |
| Multi-hop | 48 | **+0.115 (+0.031 to +0.198)** | **+0.023 (+0.006 to +0.040)** | **+0.169 (+0.101 to +0.245)** | **+0.132 (+0.081 to +0.187)** | 11 / 2 / 35 |
| Temporal / versioned | 20 | +0.137 (−0.013 to +0.295) | +0.030 (−0.020 to +0.075) | +0.116 (−0.039 to +0.267) | +0.106 (−0.015 to +0.230) | 8 / 2 / 10 |
| Tool-use diagnostic | 20 | **+0.146 (+0.062 to +0.242)** | **+0.045 (+0.020 to +0.070)** | +0.128 (−0.016 to +0.277) | **+0.114 (+0.043 to +0.180)** | 8 / 0 / 12 |
| Multi-source | 56 | **+0.132 (+0.054 to +0.210)** | **+0.034 (+0.014 to +0.054)** | **+0.153 (+0.071 to +0.240)** | **+0.113 (+0.060 to +0.169)** | 23 / 7 / 26 |

### What the re-ranker adds

Hybrid 50 / 20 against Hybrid 50, no re-ranking. Only the re-ranker differs:

| Questions | Measured | Recall | Precision | MRR | nDCG | Recall better / worse / same |
|---|---|---|---|---|---|---|
| All | 239 | **+0.030 (+0.006 to +0.054)** | **+0.008 (+0.004 to +0.013)** | **+0.034 (+0.011 to +0.057)** | **+0.029 (+0.013 to +0.045)** | 24 / 5 / 210 |
| Simple retrieval | 55 | −0.055 (−0.127 to 0.000) | −0.005 (−0.013 to 0.000) | −0.021 (−0.054 to +0.006) | **−0.027 (−0.059 to −0.001)** | 0 / 3 / 52 |
| Multi-document | 40 | **+0.050 (+0.013 to +0.100)** | **+0.010 (+0.003 to +0.020)** | −0.022 (−0.099 to +0.050) | +0.004 (−0.037 to +0.044) | 4 / 0 / 36 |
| Multi-hop | 48 | **+0.062 (+0.010 to +0.125)** | **+0.013 (+0.002 to +0.025)** | **+0.080 (+0.030 to +0.140)** | **+0.060 (+0.025 to +0.100)** | 5 / 0 / 43 |
| Temporal / versioned | 20 | +0.013 (−0.037 to +0.067) | +0.005 (−0.010 to +0.020) | **+0.080 (+0.004 to +0.165)** | +0.034 (−0.017 to +0.088) | 2 / 1 / 17 |
| Tool-use diagnostic | 20 | **+0.075 (+0.017 to +0.150)** | **+0.020 (+0.005 to +0.040)** | **+0.109 (+0.038 to +0.191)** | **+0.096 (+0.048 to +0.151)** | 4 / 0 / 16 |
| Multi-source | 56 | **+0.061 (+0.015 to +0.110)** | **+0.014 (+0.004 to +0.025)** | **+0.043 (+0.012 to +0.082)** | **+0.051 (+0.025 to +0.078)** | 9 / 1 / 46 |

Hybrid 50 / 20 against Hybrid 20, no re-ranking:

| Questions | Measured | Recall | Precision | MRR | nDCG | Recall better / worse / same |
|---|---|---|---|---|---|---|
| All | 239 | **+0.058 (+0.027 to +0.090)** | **+0.013 (+0.007 to +0.021)** | **+0.046 (+0.017 to +0.075)** | **+0.042 (+0.021 to +0.063)** | 40 / 14 / 185 |
| Simple retrieval | 55 | +0.018 (−0.036 to +0.073) | +0.002 (−0.004 to +0.007) | −0.009 (−0.044 to +0.023) | −0.002 (−0.036 to +0.033) | 2 / 1 / 52 |
| Multi-document | 40 | +0.013 (−0.050 to +0.075) | +0.003 (−0.010 to +0.015) | −0.037 (−0.112 to +0.032) | −0.017 (−0.061 to +0.025) | 4 / 3 / 33 |
| Multi-hop | 48 | **+0.083 (+0.010 to +0.156)** | **+0.015 (+0.002 to +0.027)** | **+0.110 (+0.043 to +0.190)** | **+0.077 (+0.029 to +0.129)** | 9 / 2 / 37 |
| Temporal / versioned | 20 | +0.081 (−0.021 to +0.199) | +0.030 (−0.005 to +0.070) | +0.088 (−0.033 to +0.225) | +0.056 (−0.037 to +0.165) | 5 / 2 / 13 |
| Tool-use diagnostic | 20 | **+0.083 (+0.025 to +0.158)** | **+0.025 (+0.010 to +0.045)** | **+0.109 (+0.036 to +0.195)** | **+0.103 (+0.053 to +0.157)** | 5 / 0 / 15 |
| Multi-source | 56 | **+0.092 (+0.014 to +0.173)** | **+0.021 (+0.004 to +0.039)** | **+0.065 (+0.012 to +0.122)** | **+0.072 (+0.028 to +0.116)** | 15 / 6 / 35 |

### 20 or 50 sections without re-ranking

Hybrid 20 against Hybrid 50, both without re-ranking:

| Questions | Measured | Recall | Precision | MRR | nDCG | Recall better / worse / same |
|---|---|---|---|---|---|---|
| All | 239 | −0.028 (−0.061 to +0.004) | −0.005 (−0.012 to +0.002) | −0.012 (−0.026 to +0.002) | −0.013 (−0.028 to +0.002) | 23 / 33 / 183 |

## By question type

### k = 3

| Question type | Measured | Setup | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|---|---|
| Simple retrieval | 55 | Naive | 0.3273 | 0.1091 | 0.2030 | 0.2348 |
| Simple retrieval | 55 | Hybrid 50 / 20 | 0.4909 | 0.1636 | 0.3242 | 0.3673 |
| Simple retrieval | 55 | Hybrid 50, no re-ranking | 0.4727 | 0.1576 | 0.3333 | 0.3693 |
| Simple retrieval | 55 | Hybrid 20, no re-ranking | 0.4727 | 0.1576 | 0.3333 | 0.3693 |
| Multi-document | 40 | Naive | 0.3000 | 0.1917 | 0.4292 | 0.3089 |
| Multi-document | 40 | Hybrid 50 / 20 | 0.3625 | 0.2333 | 0.4250 | 0.3307 |
| Multi-document | 40 | Hybrid 50, no re-ranking | 0.3375 | 0.2167 | 0.4500 | 0.3344 |
| Multi-document | 40 | Hybrid 20, no re-ranking | 0.3625 | 0.2333 | 0.4667 | 0.3497 |
| Multi-hop | 48 | Naive | 0.0938 | 0.0625 | 0.1042 | 0.0800 |
| Multi-hop | 48 | Hybrid 50 / 20 | 0.3021 | 0.1875 | 0.3681 | 0.2769 |
| Multi-hop | 48 | Hybrid 50, no re-ranking | 0.2708 | 0.1736 | 0.2674 | 0.2315 |
| Multi-hop | 48 | Hybrid 20, no re-ranking | 0.2500 | 0.1597 | 0.2500 | 0.2171 |
| Temporal / versioned | 20 | Naive | 0.1517 | 0.1500 | 0.3000 | 0.1724 |
| Temporal / versioned | 20 | Hybrid 50 / 20 | 0.2600 | 0.2333 | 0.5083 | 0.2943 |
| Temporal / versioned | 20 | Hybrid 50, no re-ranking | 0.2492 | 0.2167 | 0.4417 | 0.2698 |
| Temporal / versioned | 20 | Hybrid 20, no re-ranking | 0.2325 | 0.2000 | 0.4417 | 0.2735 |
| Tool-use diagnostic | 20 | Naive | 0.1375 | 0.1333 | 0.2750 | 0.1592 |
| Tool-use diagnostic | 20 | Hybrid 50 / 20 | 0.3042 | 0.2833 | 0.5083 | 0.3546 |
| Tool-use diagnostic | 20 | Hybrid 50, no re-ranking | 0.2208 | 0.2167 | 0.4083 | 0.2546 |
| Tool-use diagnostic | 20 | Hybrid 20, no re-ranking | 0.2417 | 0.2333 | 0.3917 | 0.2700 |
| Multi-source | 56 | Naive | 0.1033 | 0.0833 | 0.1577 | 0.1039 |
| Multi-source | 56 | Hybrid 50 / 20 | 0.2244 | 0.1905 | 0.3542 | 0.2470 |
| Multi-source | 56 | Hybrid 50, no re-ranking | 0.1744 | 0.1607 | 0.3155 | 0.1991 |
| Multi-source | 56 | Hybrid 20, no re-ranking | 0.1485 | 0.1369 | 0.2798 | 0.1743 |

### k = 5

| Question type | Measured | Setup | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|---|---|
| Simple retrieval | 55 | Naive | 0.4182 | 0.0836 | 0.2230 | 0.2716 |
| Simple retrieval | 55 | Hybrid 50 / 20 | 0.6182 | 0.1236 | 0.3552 | 0.4213 |
| Simple retrieval | 55 | Hybrid 50, no re-ranking | 0.6364 | 0.1273 | 0.3706 | 0.4365 |
| Simple retrieval | 55 | Hybrid 20, no re-ranking | 0.6182 | 0.1236 | 0.3661 | 0.4287 |
| Multi-document | 40 | Naive | 0.3625 | 0.1400 | 0.4517 | 0.3406 |
| Multi-document | 40 | Hybrid 50 / 20 | 0.4250 | 0.1650 | 0.4463 | 0.3617 |
| Multi-document | 40 | Hybrid 50, no re-ranking | 0.4250 | 0.1650 | 0.4787 | 0.3793 |
| Multi-document | 40 | Hybrid 20, no re-ranking | 0.4625 | 0.1800 | 0.4942 | 0.3998 |
| Multi-hop | 48 | Naive | 0.1667 | 0.0625 | 0.1302 | 0.1137 |
| Multi-hop | 48 | Hybrid 50 / 20 | 0.3854 | 0.1458 | 0.3816 | 0.3187 |
| Multi-hop | 48 | Hybrid 50, no re-ranking | 0.3438 | 0.1333 | 0.2976 | 0.2689 |
| Multi-hop | 48 | Hybrid 20, no re-ranking | 0.3021 | 0.1167 | 0.2687 | 0.2435 |
| Temporal / versioned | 20 | Naive | 0.1767 | 0.1100 | 0.3200 | 0.1810 |
| Temporal / versioned | 20 | Hybrid 50 / 20 | 0.3508 | 0.2000 | 0.5333 | 0.3371 |
| Temporal / versioned | 20 | Hybrid 50, no re-ranking | 0.2925 | 0.1600 | 0.4417 | 0.2829 |
| Temporal / versioned | 20 | Hybrid 20, no re-ranking | 0.2758 | 0.1500 | 0.4417 | 0.2855 |
| Tool-use diagnostic | 20 | Naive | 0.2125 | 0.1200 | 0.3000 | 0.1905 |
| Tool-use diagnostic | 20 | Hybrid 50 / 20 | 0.3750 | 0.2200 | 0.5308 | 0.3777 |
| Tool-use diagnostic | 20 | Hybrid 50, no re-ranking | 0.2917 | 0.1700 | 0.4083 | 0.2777 |
| Tool-use diagnostic | 20 | Hybrid 20, no re-ranking | 0.2583 | 0.1500 | 0.4042 | 0.2594 |
| Multi-source | 56 | Naive | 0.1509 | 0.0750 | 0.1818 | 0.1266 |
| Multi-source | 56 | Hybrid 50 / 20 | 0.2786 | 0.1464 | 0.3747 | 0.2647 |
| Multi-source | 56 | Hybrid 50, no re-ranking | 0.2673 | 0.1393 | 0.3315 | 0.2356 |
| Multi-source | 56 | Hybrid 20, no re-ranking | 0.2637 | 0.1357 | 0.3119 | 0.2240 |

### k = 10

| Question type | Measured | Setup | Recall | Precision | MRR | nDCG |
|---|---|---|---|---|---|---|
| Simple retrieval | 55 | Naive | 0.6000 | 0.0600 | 0.2491 | 0.3322 |
| Simple retrieval | 55 | Hybrid 50 / 20 | 0.7091 | 0.0709 | 0.3671 | 0.4506 |
| Simple retrieval | 55 | Hybrid 50, no re-ranking | 0.7636 | 0.0764 | 0.3880 | 0.4781 |
| Simple retrieval | 55 | Hybrid 20, no re-ranking | 0.6909 | 0.0691 | 0.3758 | 0.4522 |
| Multi-document | 40 | Naive | 0.5125 | 0.1000 | 0.4755 | 0.3999 |
| Multi-document | 40 | Hybrid 50 / 20 | 0.5625 | 0.1100 | 0.4698 | 0.4173 |
| Multi-document | 40 | Hybrid 50, no re-ranking | 0.5125 | 0.1000 | 0.4918 | 0.4132 |
| Multi-document | 40 | Hybrid 20, no re-ranking | 0.5500 | 0.1075 | 0.5072 | 0.4346 |
| Multi-hop | 48 | Naive | 0.3125 | 0.0583 | 0.1435 | 0.1688 |
| Multi-hop | 48 | Hybrid 50 / 20 | 0.4896 | 0.0938 | 0.3932 | 0.3604 |
| Multi-hop | 48 | Hybrid 50, no re-ranking | 0.4271 | 0.0813 | 0.3128 | 0.3006 |
| Multi-hop | 48 | Hybrid 20, no re-ranking | 0.4062 | 0.0792 | 0.2828 | 0.2837 |
| Temporal / versioned | 20 | Naive | 0.2800 | 0.0950 | 0.3450 | 0.2352 |
| Temporal / versioned | 20 | Hybrid 50 / 20 | 0.4292 | 0.1300 | 0.5417 | 0.3756 |
| Temporal / versioned | 20 | Hybrid 50, no re-ranking | 0.4167 | 0.1250 | 0.4613 | 0.3416 |
| Temporal / versioned | 20 | Hybrid 20, no re-ranking | 0.3483 | 0.1000 | 0.4538 | 0.3195 |
| Tool-use diagnostic | 20 | Naive | 0.2292 | 0.0650 | 0.3000 | 0.1954 |
| Tool-use diagnostic | 20 | Hybrid 50 / 20 | 0.4500 | 0.1300 | 0.5371 | 0.4061 |
| Tool-use diagnostic | 20 | Hybrid 50, no re-ranking | 0.3750 | 0.1100 | 0.4282 | 0.3097 |
| Tool-use diagnostic | 20 | Hybrid 20, no re-ranking | 0.3667 | 0.1050 | 0.4280 | 0.3028 |
| Multi-source | 56 | Naive | 0.2467 | 0.0625 | 0.2002 | 0.1669 |
| Multi-source | 56 | Hybrid 50 / 20 | 0.4399 | 0.1107 | 0.3967 | 0.3309 |
| Multi-source | 56 | Hybrid 50, no re-ranking | 0.3789 | 0.0964 | 0.3535 | 0.2800 |
| Multi-source | 56 | Hybrid 20, no re-ranking | 0.3482 | 0.0893 | 0.3319 | 0.2591 |

## Reading the figures

- **Most of the gain is already in the first 3 sections.** Recall at 3 rises from 0.193 to 0.334, nearly as much as
  recall at 10 does.
- **The gain is largest where Naive is weak.** Recall at 10 rises most for tool-use diagnostic (0.229 to 0.450),
  multi-source (0.247 to 0.440) and multi-hop questions (0.313 to 0.490).
- **The re-ranker can push an answer out.** At k 10 it lost the evidence of 3 of the 55 simple-retrieval questions and
  gained none there. Across all questions recall rises for 24, falls for 5 and stays the same for 210.
- **The dev result holds.** Hybrid's lead over Naive was 0.179 on dev and is 0.145 here, inside the interval that dev
  gave (0.09 to 0.27). On dev the interval of the re-ranker's gain over 20 sections without it
  included 0 (−0.06 to 0.08); here it does not (0.027 to 0.090).
- **Results by question type are indications only.** Two types have 20 questions, and with this many comparisons a few
  intervals leave out 0 by chance. Some bold figures rest on only 4 or 5 questions that changed, such as the re-ranker's
  recall for multi-document, multi-hop and tool-use diagnostic questions: too few for a reliable interval.
- **On average, nearly half of a question's evidence is still missed** at k 10. These figures cover
  document search only: evidence in records is not scored, and neither is the answer a model would write.
