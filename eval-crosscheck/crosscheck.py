"""Cross-check the application's judges with DeepEval on a local model (ADR 101).

Run by hand, outside the application; never in CI. Exports come from GET /api/eval/scorings/{id}/export and hold the
benchmark's text, so they and the results stay in a private folder outside the repository.

    python crosscheck.py run EXPORT.json [EXPORT.json ...] --out PRIVATE_DIR [--model qwen3:14b] [--cases 40]
                         [--limit N]
    python crosscheck.py summarize PRIVATE_DIR

``run`` appends one line per answer to PRIVATE_DIR/results.jsonl and skips answers already judged there, so it can be
stopped and run again; an answer that failed, or whose faithfulness failed, is tried again. It also writes each export's count of judged answers it
left out to PRIVATE_DIR/left-out.json, and warns when one is above 0. ``summarize`` keeps the latest line of each
answer, writes PRIVATE_DIR/summary.json with those counts and prints it: figures only.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from pathlib import Path
from typing import Callable

import agreement

REPOSITORY = Path(__file__).resolve().parent.parent
RESULTS = "results.jsonl"
SUMMARY = "summary.json"
LEFT_OUT = "left-out.json"
CONTEXT = 32768
REPLY = 4096  # tokens: a reply DeepEval asks for is short JSON; the cap ends a model caught in a loop
# Characters of sources faithfulness may read: about 0.5 tokens each, so they leave room in CONTEXT for DeepEval's
# instructions and a reply. An answer with more is left out of faithfulness only, and counted.
SOURCE_CHARS = 40000
# Facts faithfulness lists from the sources: without a limit, a local model listing long sources can repeat itself
# until the reply cap and so give no JSON. A claim the listed facts do not cover is not counted against the answer.
TRUTHS = 40
# Discourages the model repeating itself: at temperature 0 it can loop on a list, as relevancy did on long answers.
REPEAT_PENALTY = 1.1
# Seconds DeepEval may spend on one model call, retries included; see deepeval_environment.
TIME_BUDGET = "1800"


def load(path: Path) -> dict:
    """An export as the API gives it, with or without its response envelope; refused when it holds no export.

    A response saved from a refused request (a 409 while answers wait, say) has ``data: null`` and its reason.
    """
    body = json.loads(path.read_text(encoding="utf-8"))
    export = body.get("data") if "cases" not in body else body
    if not isinstance(export, dict) or not isinstance(export.get("cases"), list):
        reason = body.get("message") or "no cases"
        raise SystemExit(f"{path} holds no export: {reason}.")
    return export


def private(out: Path) -> Path:
    """``out``, refused when it is inside the repository: the results must never be committed."""
    resolved = out.resolve()
    if resolved == REPOSITORY or REPOSITORY in resolved.parents:
        raise SystemExit(f"--out must be outside the repository ({REPOSITORY}).")
    return resolved


def items(exports: list[dict], chosen: list[str]) -> list[dict]:
    """Each chosen case of each export, in the order chosen, then by export, with its export's mode and scoring."""
    wanted = set(chosen)
    by_export = [{case["caseId"]: case for case in export["cases"] if case["caseId"] in wanted} for export in exports]
    return [dict(by_export[i][case_id], mode=exports[i]["ragMode"], scoringId=exports[i]["scoringId"])
            for case_id in chosen for i in range(len(exports))]


def key(row: dict) -> tuple:
    """One answer: its case in its scoring, so two exports of one mode never mix."""
    return row["scoringId"], row["caseId"]


def rows(path: Path) -> list[dict]:
    """The lines of a results file; refused when one was written before answers were known by their scoring."""
    found = [json.loads(line) for line in path.read_text(encoding="utf-8").splitlines()]
    if any("scoringId" not in row for row in found):
        raise SystemExit(f"{path} was written before answers were known by their scoring; move the output folder aside "
                         "and run again.")
    return found


def latest(path: Path) -> dict[tuple, dict]:
    """Each answer's latest line: a later line, after a retry, replaces the earlier. Refused when an answer's latest
    line was written before statements had their kind and were scored out of 10."""
    found = {}
    for row in rows(path):
        found[key(row)] = row
    if any(not row["failed"] and "kinds" not in row for row in found.values()):
        raise SystemExit(f"{path} was written before statements had their kind and were scored out of 10; move the "
                         "output folder aside and run again.")
    return found


def share(value: dict | None) -> float | None:
    return None if value is None else value.get("share")


def statement_steps(text: str) -> list[str]:
    """G-Eval's steps for one statement. G-Eval scores out of 10 and divides by 10, so "holds" must score 10: a score
    of 1 would come out as 0.1, under the 0.5 threshold, and read as "does not hold"."""
    return [
        "Read this statement: " + text,
        "Decide whether the actual output states it, in any wording, as an answer to the input.",
        "Score 10 if it does and 0 if it does not, or the output contradicts it.",
    ]


def fits(sources: list[str] | None) -> bool:
    """Whether faithfulness can read these sources within the model's context."""
    return sum(len(source) for source in sources or []) <= SOURCE_CHARS


def retried(row: dict) -> bool:
    """Whether a later run tries this answer again: it failed, or its faithfulness did (not for being too long)."""
    return row["failed"] or row.get("faithfulnessOut") not in (None, "too long")


def result(item: dict, verdicts: dict) -> dict:
    """What is kept of one answer: its mode, scoring and case, and paired scores; no text.

    ``verdicts`` is ``{faithfulness, relevancy, statements}`` from DeepEval: two scores (or None) and, for each of the
    case's statements in order, whether it holds by DeepEval; with ``faithfulnessOut``, why faithfulness has no score
    ("too long" or the kind of error), when it was left out.
    """
    app_faith, app_relevancy = share(item.get("faithfulness")), share(item.get("relevancy"))
    kept = [(statement, held) for statement, held in zip(item["statements"], verdicts["statements"])
            if statement["holds"] is not None and held is not None]
    statements = [[statement["holds"], held] for statement, held in kept]
    return {
        "mode": item["mode"], "scoringId": item["scoringId"], "caseId": item["caseId"], "failed": False,
        "faithfulness": None if app_faith is None or verdicts["faithfulness"] is None
        else [app_faith, verdicts["faithfulness"]],
        "relevancy": None if app_relevancy is None or verdicts["relevancy"] is None
        else [app_relevancy, verdicts["relevancy"]],
        "statements": statements,
        "kinds": [statement["kind"] for statement, _ in kept],
        **({"faithfulnessOut": verdicts["faithfulnessOut"]} if verdicts.get("faithfulnessOut") else {}),
    }


def run(exports: list[dict], cases: int, out: Path, judge: Callable[[dict], dict],
        limit: int | None = None) -> int:
    """Judges each chosen answer not yet judged in the results with ``judge`` and appends it; returns how many it tried.

    An answer ``judge`` fails on is kept as failed, with only the kind of error, so it is counted and left out; the
    next run tries it again, and ``summarize`` keeps its latest line.
    """
    out = private(out)
    out.mkdir(parents=True, exist_ok=True)
    path = out / RESULTS
    done = {answer for answer, row in latest(path).items() if not retried(row)} if path.exists() else set()
    left_out = {export["scoringId"]: export.get("leftOut", 0) for export in exports}
    known = json.loads((out / LEFT_OUT).read_text(encoding="utf-8")) if (out / LEFT_OUT).exists() else {}
    (out / LEFT_OUT).write_text(json.dumps(known | left_out, indent=2), encoding="utf-8")
    for scoring, count in left_out.items():
        if count:
            print(f"warning: the export of scoring {scoring} left out {count} judged answers whose sessions were "
                  "deleted; the sample is drawn from fewer answers", file=sys.stderr)
    judged = 0
    with path.open("a", encoding="utf-8") as results:
        for item in items(exports, agreement.sample(exports, cases)):
            if key(item) in done:
                continue
            if limit is not None and judged >= limit:
                break
            try:
                row = result(item, judge(item))
            except Exception as error:  # noqa: BLE001 - any failure of the local model counts the answer as failed
                row = {"mode": item["mode"], "scoringId": item["scoringId"], "caseId": item["caseId"], "failed": True,
                       "error": type(error).__name__, "faithfulness": None, "relevancy": None, "statements": []}
            results.write(json.dumps(row) + "\n")
            results.flush()
            judged += 1
    return judged


def summarize(out: Path) -> dict:
    out = private(out)
    summary = agreement.summary(list(latest(out / RESULTS).values()))
    left_out = out / LEFT_OUT
    summary["leftOut"] = json.loads(left_out.read_text(encoding="utf-8")) if left_out.exists() else {}
    (out / SUMMARY).write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return summary


def deepeval_environment() -> None:
    """DeepEval's telemetry off, and its time limit raised for a local model, before DeepEval is loaded.

    With metrics measured one at a time, DeepEval limits each model call, not a metric: this budget, less its backoff,
    is shared by two attempts, so a call may take about 15 minutes and is tried once more. Its default allows about
    90 seconds a call, too little for a long answer on a local GPU.
    """
    os.environ["DEEPEVAL_TELEMETRY_OPT_OUT"] = "YES"
    os.environ.setdefault("DEEPEVAL_PER_TASK_TIMEOUT_SECONDS_OVERRIDE", TIME_BUDGET)


def model_options() -> dict:
    """What every request to the local model is sent, besides temperature 0."""
    return {"num_ctx": CONTEXT, "num_predict": REPLY, "repeat_penalty": REPEAT_PENALTY}


def faithfulness_options() -> dict:
    """DeepEval's faithfulness settings, besides the model."""
    return {"truths_extraction_limit": TRUTHS}


def measured_faithfulness(item: dict, measure: Callable[[], float]) -> tuple[float | None, str | None]:
    """Faithfulness of one answer, and why it has none when it was left out ("too long" or the kind of error).

    An answer without sources has neither. One whose sources do not fit is not measured. One ``measure`` fails on is
    recorded as left out, so its relevancy and statements still count, and a later run tries it again.
    """
    if not item["sources"]:
        return None, None
    if not fits(item["sources"]):
        return None, "too long"
    try:
        return measure(), None
    except Exception as error:  # noqa: BLE001 - the answer's other checks still count
        return None, type(error).__name__


def deepeval_judge(model_name: str) -> Callable[[dict], dict]:
    """DeepEval's faithfulness, answer relevancy and a G-Eval per statement, on ``model_name`` through Ollama."""
    deepeval_environment()
    from deepeval.metrics import AnswerRelevancyMetric, FaithfulnessMetric, GEval
    from deepeval.models import OllamaModel
    from deepeval.test_case import LLMTestCase, SingleTurnParams

    class WithoutThinking:
        """An Ollama client whose chats never think, so a reply is only the JSON DeepEval asked for."""

        def __init__(self, client):
            self._client = client

        def chat(self, **kwargs):
            return self._client.chat(think=False, **kwargs)

    class LocalModel(OllamaModel):
        def load_model(self, async_mode: bool = False):
            return WithoutThinking(super().load_model(async_mode=False))

    model = LocalModel(model=model_name, temperature=0, generation_kwargs=model_options())

    def judge(item: dict) -> dict:
        case = LLMTestCase(input=item["question"], actual_output=item["answer"],
                           retrieval_context=item["sources"] or [""])

        def measure() -> float:
            faithfulness = FaithfulnessMetric(model=model, async_mode=False, include_reason=False,
                                              **faithfulness_options())
            faithfulness.measure(case, _show_indicator=False)
            return faithfulness.score

        faith, out = measured_faithfulness(item, measure)
        relevancy = AnswerRelevancyMetric(model=model, async_mode=False, include_reason=False)
        relevancy.measure(case, _show_indicator=False)
        held = []
        for statement in item["statements"]:
            stated = GEval(name="Statement", model=model, async_mode=False, threshold=0.5,
                           evaluation_params=[SingleTurnParams.INPUT, SingleTurnParams.ACTUAL_OUTPUT],
                           evaluation_steps=statement_steps(statement["text"]))
            stated.measure(case, _show_indicator=False)
            held.append(stated.score >= 0.5)
        return {"faithfulness": faith, "faithfulnessOut": out, "relevancy": relevancy.score, "statements": held}

    return judge


def main(argv: list[str]) -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    start = commands.add_parser("run")
    start.add_argument("exports", nargs="+", type=Path)
    start.add_argument("--out", type=Path, required=True)
    start.add_argument("--model", default="qwen3:14b")
    start.add_argument("--cases", type=int, default=40)
    start.add_argument("--limit", type=int)
    report = commands.add_parser("summarize")
    report.add_argument("out", type=Path)
    args = parser.parse_args(argv)
    if args.command == "run":
        judged = run([load(path) for path in args.exports], args.cases, args.out, deepeval_judge(args.model),
                     args.limit)
        print(f"judged {judged} answers")
    else:
        print(json.dumps(summarize(args.out), indent=2))


if __name__ == "__main__":
    main(sys.argv[1:])
