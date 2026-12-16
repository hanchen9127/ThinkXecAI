# ADR 085: The BM25 index splits text with the ICU tokenizer

- **Status:** Accepted, 2026-12-12. Amended by ADR 089 (a vacuum does not always remove deleted rows from the
  statistics; a rebuilt index does).

## Context

Hybrid retrieval adds a BM25 keyword index on each section's title and text (`pg_search`, ADR 084). How the
text is split into tokens decides what a keyword search can match. The sections are Chinese text with English
terms, field names, version numbers and error codes mixed in: on the evaluation benchmark about 30% of a
section's characters are Chinese on average, 702 of 813 sections contain English words and 429 contain code-like
tokens. The questions are about 79% Chinese, and 24 of the 60 development questions contain English words.

`pg_search` 0.27.2 offers these tokenizers: `unicode_words` (its default), `simple`, `whitespace`, `icu`,
`chinese_compatible`, `jieba`, `lindera` (with a Chinese dictionary), `ngram`, `edge_ngram`, `source_code`,
`regex_pattern` and `literal`. On a sentence such as "退款失败，错误码 ERR_4012：请检查 refund_status 字段":

- `simple` and `source_code` keep each run of Chinese between punctuation as one token, so a search for a
  single word inside it finds nothing.
- `unicode_words` and `chinese_compatible` split Chinese into single characters.
- `icu` splits Chinese into dictionary words (退款, 失败, 检查) and keeps `err_4012`, `refund_status` and `v2.3`
  whole.
- `lindera` splits Chinese into words like `icu` and splits codes into their parts (`err`, `_`, `4012`).
- `jieba` returns overlapping words and both the parts and the whole of a code, and also indexes punctuation
  and spaces.
- `ngram(2,2)` indexes every pair of characters.

`whitespace`, `edge_ngram`, `regex_pattern` and `literal` were not measured: they split only at spaces, only by
prefixes, only by a fixed pattern, or not at all, so none of them can split Chinese text, which has no spaces.
The other eight were measured, `ngram` in two sizes.

Each candidate was measured on the development split (60 cases) as keyword-only retrieval over all five
knowledge bases, with the evaluation's metrics, and again fused with the dense list of the current Naive results
by reciprocal rank fusion (`k = 60`):

| Tokenizer | Recall@3 | Recall@10 | MRR@10 | nDCG@10 | Fused recall@3 | Fused recall@10 | Fused MRR@10 |
|---|---|---|---|---|---|---|---|
| `icu` | 0.2903 | 0.4375 | 0.3631 | 0.3311 | 0.2583 | 0.4472 | 0.3152 |
| `ngram(2,2)` | 0.2500 | 0.4347 | 0.2899 | 0.2952 | 0.2125 | 0.4139 | 0.3040 |
| `lindera` (Chinese) | 0.2472 | 0.4097 | 0.3320 | 0.3065 | 0.2333 | 0.4278 | 0.3342 |
| `ngram(2,3)` | 0.1958 | 0.4014 | 0.2786 | 0.2714 | not measured | not measured | not measured |
| `jieba` | 0.2486 | 0.3861 | 0.3055 | 0.2875 | 0.2097 | 0.3819 | 0.2872 |
| `chinese_compatible` | 0.1806 | 0.3556 | 0.2299 | 0.2352 | 0.2083 | 0.3667 | 0.2854 |
| `unicode_words` | 0.1708 | 0.3472 | 0.2177 | 0.2263 | 0.2083 | 0.3750 | 0.2858 |
| `simple` | 0.0917 | 0.1417 | 0.1182 | 0.1104 | not measured | not measured | not measured |
| `source_code` | 0.0750 | 0.1417 | 0.1140 | 0.1070 | not measured | not measured | not measured |
| Dense only (Naive) | 0.1528 | 0.2986 | 0.2512 | 0.2171 | | | |

On the 24 questions with English words, keyword-only recall@10 was 0.5625 for `icu` and `ngram(2,2)`, 0.4583
for `jieba` and 0.4375 for `lindera`. Only 5 development questions contain a code; fused recall@10 on them was
0.6 for `lindera` and 0.4 for `icu`, a difference of one question. All indexes were 3.1 to 3.7 MB.

## Options considered

1. `icu`: best keyword-only and fused figures on nearly every metric; no extra dictionary to configure.
2. `lindera` with its Chinese dictionary: close second, best fused MRR, and partial codes match.
3. `ngram(2,2)`: needs no dictionary and tolerates unknown words, but is weaker at k 3 and when fused, and its
   matches are fuzzier.
4. `jieba`: behind the two above here, and indexes punctuation.

## Decision

1. The BM25 index on `chunk_bge_m3` splits `title` and `content` with `pdb.icu`.
2. A keyword query is split with the same tokenizer, by the field it searches.

## Trade-offs

- A code joined by underscores or dots is one token, so a search for part of it (`4012` for `err_4012`) does not
  match it. The dense search and the re-ranker remain for those questions. A hyphen splits instead: `E-1001` is
  indexed as `e` and `1001`, so `1001` matches it, and so does a lone `e`.
- BM25 statistics cover the whole index: every knowledge base, and deleted or rolled-back rows until the table
  is vacuumed. A section's score, and its rank among sections of close scores, can therefore change when other
  data changes, also in an evaluation run. The score is used only to order one search's results.
- The development split is small: a gap of 0.02 to 0.03 is one or two questions, and the code questions are too
  few to separate the tokenizers. The test-split comparison of Hybrid against Naive (Phase 17) shows whether the
  choice holds.
- The figures are keyword retrieval and fusion without the re-ranker; the re-ranker can change which tokenizer
  helps most. Changing the tokenizer later means rebuilding the index, with no migration of data.
