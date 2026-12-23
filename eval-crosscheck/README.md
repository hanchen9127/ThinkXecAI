# eval-crosscheck

Checks the application's judges against DeepEval on a local model (ADR 101). It is run by hand, outside the
application: it is not built, shipped or run in CI.

For a sample of answers judged in every export, it scores each answer with DeepEval's faithfulness and answer
relevancy, and each required and forbidden statement with a G-Eval, on a model served by Ollama. It then gives the
agreement with the application: for each score, Spearman's rank correlation and the mean absolute difference; for the
statements, percent agreement and Cohen's kappa. A metric agrees poorly when Spearman is below 0.5, the mean
difference is above 0.15, or kappa is below 0.6.

The model is never the one under test: a model tends to rate its own answers too kindly.

## Keep it private

An export holds the benchmark's questions, answers and sources. Save exports, results and the summary only in a
folder outside the repository; the script refuses an output folder inside it. Only the summary's figures may be
published.

## Set up

Python 3.12 and [Ollama](https://ollama.com), with a model that reads the cases' language and holds a 32k context:

```
ollama pull qwen3:14b
py -m venv .venv
.venv\Scripts\python -m pip install -r requirements.txt
```

DeepEval's telemetry is turned off by the script before it loads DeepEval. Keep `DEEPEVAL_TELEMETRY_OPT_OUT=YES` set
when using DeepEval's own commands too.

## Run

Export each completed scoring with nothing waiting, one per mode, to the private folder:

```
curl -s http://localhost:8080/api/eval/scorings/<scoringId>/export -o <private>/naive.json
```

Then score a sample, first one answer to check that the model fits on the GPU:

```
.venv\Scripts\python crosscheck.py run <private>/naive.json <private>/hybrid.json <private>/agentic.json ^
    --out <private>/crosscheck --cases 40 --limit 1
.venv\Scripts\python crosscheck.py run <private>/naive.json <private>/hybrid.json <private>/agentic.json ^
    --out <private>/crosscheck --cases 40
.venv\Scripts\python crosscheck.py summarize <private>/crosscheck
```

`--cases 40` takes 40 cases judged in every export, the same for each mode, spread across question types by a fixed
rule. A run can be stopped and run again: answers already in the results are skipped, and an answer the model failed
on is tried again. Each answer is known by its scoring and case, so two exports of one mode never mix, and the summary
reads the latest line of each answer. An answer still failed is counted as failed and left out of the figures. An
export's `leftOut`, judged answers whose sessions were deleted, is warned of and kept in `summary.json`; results
written before answers were known by their scoring are refused, to be moved aside.

## Test

```
.venv\Scripts\python -m pytest
```

The tests use made-up exports and a fake judge in place of DeepEval; they call no model.
