# eval-crosscheck

Checks the application's judges against DeepEval on a local model (ADR 101). It is run by hand, outside the
application: it is not built, shipped or run in CI.

For a sample of answers judged in every export, it scores faithfulness and answer relevancy with DeepEval, and each
required and forbidden statement with a G-Eval, on a model served by Ollama, never the model under test. It reports
Spearman's correlation and the mean absolute difference for each score, and percent agreement and Cohen's kappa for
the statements. A metric agrees poorly when Spearman is below 0.5, the difference above 0.15 or kappa below 0.6; a poor
figure is recorded with its cause, not by itself a reason to change the application's metric (ADR 101).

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

A local model is slower and more easily caught in a loop than a hosted one, so the script sets:

- **Temperature 0, no thinking,** at most 4,096 tokens a reply and a repeat penalty of 1.1, so each reply is only the
  JSON DeepEval asked for and a repeating list cannot crowd it out.
- **Faithfulness lists at most 40 facts from the sources,** so on long sources it can be generous: a claim the listed
  facts do not cover is not counted against the answer.
- **Faithfulness reads at most 40,000 characters of sources;** an answer with longer sources is left out of
  faithfulness as "too long", while its relevancy and statements are still scored.
- **About 15 minutes a model call,** tried once more if it runs out, instead of DeepEval's 90 seconds.
- **A statement that holds scores 10,** since G-Eval scores out of 10.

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

- `--cases 40` takes the same 40 cases from each export, spread across question types by a fixed rule.
- A run can be stopped and run again: answers already scored are skipped, and failed ones are tried again.
- The summary reads the latest line of each answer; answers still failed are counted and left out of the figures.
- An export's `leftOut` (judged answers whose sessions were deleted) is warned of and kept in `summary.json`.
- Results from older versions of the script are refused; to start afresh, move the whole output folder aside.

## Test

```
.venv\Scripts\python -m pytest
```

The tests use made-up exports and a fake judge in place of DeepEval; they call no model.
