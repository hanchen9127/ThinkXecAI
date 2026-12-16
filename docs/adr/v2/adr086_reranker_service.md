# ADR 086: The re-ranker is bge-reranker-v2-m3 on Text Embeddings Inference, on an NVIDIA GPU

- **Status:** Accepted, 2026-12-15. Amended by ADR 090: the re-ranker reads a section's heading path and text, and
  Hybrid can run without it.

## Context

Hybrid retrieval ends with a cross-encoder: it reads the question together with each candidate section and
scores how well the section answers it. The plan was Hugging Face Text Embeddings Inference (TEI) serving
`BAAI/bge-reranker-v2-m3` (Apache-2.0, multilingual, 2.3 GB of weights) on the CPU. Everything except the chat
models runs locally, so a hosted re-ranker is not an option.

Measured before choosing, on one laptop (Core Ultra 9 275HX, GeForce RTX 5080 Laptop with 16 GB, Docker limited
to 7.6 GB of memory), TEI 1.9.4, four tokenizer workers, made-up Chinese and English text, median of five
requests:

| Candidates | Characters each | CPU | GPU |
|---|---|---|---|
| 10 | 250 | 2.40 s | 0.04 s |
| 20 | 250 | 4.60 s | 0.06 s |
| 30 | 250 | 7.01 s | 0.07 s |
| 50 | 250 | 12.10 s | 0.11 s |
| 10 | 650 | 8.37 s | 0.06 s |
| 20 | 650 | 18.18 s | 0.11 s |
| 30 | 650 | 26.07 s | 0.15 s |
| 50 | 650 | not measured | 0.22 s |

- **Scores:** the GPU runs in half precision. Its scores were within about 0.001 of the CPU's.
- **Memory:** TEI starts one tokenizer worker per processor core, 23 here. With that default the GPU container
  ran out of Docker's memory while starting; with four workers it uses about 2 GB, plus about 1.4 GB on the GPU.
  Loading the embedding model beside it on the same GPU did not slow it.
  The CPU container, also with four workers, held about 3.5 GB and was measured with a batch limit of 2,048
  tokens; with TEI's default limits and 23 workers it ran out of memory too.
- **Starting:** about 2.5 minutes when the weights are read from disk, 7 s when they are still in memory. With
  the model downloaded, it starts without a network connection.
- **Downloading:** a connection that drops can end the container; started again, it goes on and completes.
- **Limits:** a request takes at most 32 texts by default, and longer inputs than 8,192 tokens are cut.
  A request over 2 MB is refused.

## Options considered

- **Hardware:** the CPU image as the base with a GPU override file (runs anywhere, two images to keep in step),
  the GPU image only, or the CPU image only (runs anywhere, but each answer waits seconds, which would keep the
  number of candidates near 10 to 20).
- **TEI version:** 1.9.4 (2026-09-15); 1.10.0 (2026-11-25), which has breaking changes and was patched a week
  later; or 1.10.1 (2026-12-02), not yet 14 days old (ADR 051).

## Decision

1. **The GPU image only:** `ghcr.io/huggingface/text-embeddings-inference:cuda-1.9.4`, a `reranker` service in
   `docker-compose.yml`. Its entry point picks the build for the installed card.
2. **The model is pinned too:** `BAAI/bge-reranker-v2-m3` at revision
   `953dc6f6f85a1b2dbfca4c34a2796e7dde08d41e`, so an upstream change cannot alter results. The files are kept in
   a named volume.
3. **Settings:** four tokenizer workers, and at most 128 texts in a request, enough for two lists of 50 that
   share nothing.
4. **It starts with the database** and restarts by itself, on `127.0.0.1:8081` only. The backend does not wait
   for it. CI starts only the database and never calls the re-ranker.
5. **The call:** connect timeout 5 s, read timeout 10 s (`thinkxecai.rerank.read-timeout`), no retry. Any failure
   fails the retrieval; the fused order is never returned in its place.

## Trade-offs

- Without an NVIDIA card and GPU support in Docker, the `reranker` service does not start, and Hybrid does not
  work. The rest can be started without it by naming the services to start; `--scale reranker=0` would still
  download the image. The same model runs on the CPU image, but slowly, and that setup is not maintained.
- Very long sections can fail a search. TEI refuses a request over 2 MB, and 50 Chinese sections of 8,000
  characters took about 9 s, close to the read timeout (4,000 characters: about 3 s). Uploads do not limit a
  section's length. This is documented rather than prevented: a cut short enough to rule it out, such as
  4,000 characters, would drop text the model can still read.
- TEI calls its support for this card generation (Blackwell) experimental. The measurements above ran on it.
- The image is about 3 GB to download and 8 GB on disk, and the first start also downloads the model.
- The service keeps about 1.4 GB of GPU memory while it runs.
- Right after a start, searches that need the re-ranker fail until the model is loaded.
- The speed and score comparisons are from one machine and made-up text. What re-ranking does for quality, and how
  many candidates it gets, is measured separately once Hybrid exists.
