# eval-crosscheck

Checks the application's judges against DeepEval on a local model (ADR 101). It is run by hand, outside the
application: it is not built, shipped or run in CI.

For a sample of answers judged in every export, it scores each answer with DeepEval's faithfulness and answer
relevancy, and each required and forbidden statement with a G-Eval, on a model served by Ollama. It then gives the
agreement with the application: for each score, Spearman's rank correlation and the mean absolute difference; for the
statements, percent agreement and Cohen's kappa, over all statements and for required and forbidden ones apart. A
metric agrees poorly when Spearman is below 0.5, the mean difference is above 0.15, or kappa is below 0.6. A poor
figure is recorded with its cause; it is not by itself a reason to change the application's metric (ADR 101).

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

Serve the model with one request at a time, so each request has the whole context. With two or more, Ollama divides
the context between them and cuts long prompts. Quit the Ollama app first, then:

```
set OLLAMA_NUM_PARALLEL=1
set OLLAMA_CONTEXT_LENGTH=32768
ollama serve
```

Add `set OLLAMA_MODELS=<folder>` first if the app keeps its models somewhere other than the default.

DeepEval's telemetry is turned off by the script before it loads DeepEval. Keep `DEEPEVAL_TELEMETRY_OPT_OUT=YES` set
when using DeepEval's own commands too.

## What the script sets

A local model is slower and more easily caught in a loop than a hosted one, so the script sets the following:

- **Temperature 0, no thinking:** each reply is only the JSON that DeepEval asked for.
- **At most 4,096 tokens a reply, and a repeat penalty of 1.1:** at temperature 0 the model can repeat a list until
  the reply is cut and no JSON is left. The penalty stops that, and the cap ends any loop that remains.
- **Faithfulness lists at most 40 facts from the sources,** for the same reason. A claim the listed facts do not cover
  is not counted against the answer, so on long sources DeepEval's faithfulness can be generous.
- **Faithfulness reads at most 40,000 characters of sources,** about 20,000 tokens, which leaves room in the context
  for DeepEval's instructions and the reply. An answer with more sources is left out of faithfulness and counted as
  "too long". Its relevancy and statements are still scored.
- **About 15 minutes a model call, tried once more if it runs out,** not DeepEval's default of about 90 seconds. With
  metrics measured one at a time, DeepEval limits each model call, not the metric, and a long answer takes longer on
  a local GPU. A metric that makes several calls can take longer than that.
- **A statement that holds scores 10:** G-Eval scores out of 10, so a score of 1 would read as 0.1, under the 0.5
  threshold.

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
on, or whose faithfulness it failed on, is tried again. Each answer is known by its scoring and case, so two exports
of one mode never mix, and the summary reads the latest line of each answer. An answer still failed is counted as
failed and left out of the figures; one left out of faithfulness only is counted by its reason, as `faithfulnessOut`.
An export's `leftOut`, judged answers whose sessions were deleted, is warned of, merged into `left-out.json` across
runs and kept in `summary.json`. Results written before answers were known by their scoring, or before statements
had their kind and were scored out of 10, are refused; to start afresh, move the whole output folder aside, so old
`leftOut` counts go with the old results.

## Test

```
.venv\Scripts\python -m pytest
```

The tests use made-up exports and a fake judge in place of DeepEval; they call no model.
