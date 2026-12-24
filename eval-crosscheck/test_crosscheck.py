"""The cross-check's run, with a fake judge in place of DeepEval: no model is called."""

import json

import pytest

import crosscheck


def case(case_id, holds=(True, False), faithfulness=0.5):
    return {"caseId": case_id, "externalId": case_id, "questionType": "MULTI_HOP", "difficulty": 2,
            "question": "MADE-UP QUESTION", "answer": "MADE-UP ANSWER", "sources": ["MADE-UP SOURCE"],
            "statements": [{"kind": "REQUIRED", "position": i, "text": "MADE-UP STATEMENT", "holds": held}
                           for i, held in enumerate(holds)],
            "faithfulness": None if faithfulness is None else {"counted": 1, "total": 2, "share": faithfulness},
            "relevancy": {"counted": 2, "total": 2, "share": 1.0}}


def export(mode, *cases):
    return {"scoringId": "s-" + mode, "runId": "r-" + mode, "ragMode": mode, "cases": list(cases)}


def agreeing(item):
    return {"faithfulness": 0.4, "relevancy": 1.0, "statements": [s["holds"] for s in item["statements"]]}


def test_each_answer_is_judged_once_and_kept_without_text(tmp_path):
    exports = [export("NAIVE", case("a"), case("b")), export("AGENTIC", case("a"), case("b"))]
    seen = []

    judged = crosscheck.run(exports, 2, tmp_path, lambda item: seen.append(item["mode"]) or agreeing(item))

    assert judged == 4
    rows = [json.loads(line) for line in (tmp_path / crosscheck.RESULTS).read_text().splitlines()]
    assert sorted((r["mode"], r["caseId"]) for r in rows) == [("AGENTIC", "a"), ("AGENTIC", "b"), ("NAIVE", "a"),
                                                              ("NAIVE", "b")]
    assert rows[0]["faithfulness"] == [0.5, 0.4]
    assert rows[0]["statements"] == [[True, True], [False, False]]
    assert "MADE-UP" not in (tmp_path / crosscheck.RESULTS).read_text()
    assert crosscheck.run(exports, 2, tmp_path, lambda item: pytest.fail("judged again")) == 0


def test_a_failed_answer_is_kept_as_failed_with_only_the_kind_of_error(tmp_path):
    def failing(item):
        raise ValueError("MADE-UP prompt text in the message")

    crosscheck.run([export("HYBRID", case("a"))], 1, tmp_path, failing)

    row = json.loads((tmp_path / crosscheck.RESULTS).read_text())
    assert row["failed"] is True
    assert row["error"] == "ValueError"
    assert "MADE-UP" not in json.dumps(row)


def test_a_failed_answer_is_tried_again_and_its_latest_line_counts(tmp_path):
    exports = [export("HYBRID", case("a"), case("b"))]

    def down(item):
        raise ConnectionError("the local model is not running")

    assert crosscheck.run(exports, 2, tmp_path, down) == 2
    assert crosscheck.summarize(tmp_path)["overall"]["failed"] == 2

    assert crosscheck.run(exports, 2, tmp_path, agreeing) == 2
    summary = crosscheck.summarize(tmp_path)
    assert summary["overall"]["answers"] == 2
    assert summary["overall"]["failed"] == 0
    assert crosscheck.run(exports, 2, tmp_path, lambda item: pytest.fail("judged again")) == 0


def test_two_exports_of_one_mode_are_kept_apart(tmp_path):
    first = export("AGENTIC", case("a"))
    second = dict(export("AGENTIC", case("a")), scoringId="s-AGENTIC-2")

    assert crosscheck.run([first, second], 1, tmp_path, agreeing) == 2
    rows = [json.loads(line) for line in (tmp_path / crosscheck.RESULTS).read_text().splitlines()]
    assert sorted(r["scoringId"] for r in rows) == ["s-AGENTIC", "s-AGENTIC-2"]
    assert crosscheck.run([first, second], 1, tmp_path, agreeing) == 0
    assert crosscheck.summarize(tmp_path)["overall"]["answers"] == 2


def test_a_limit_stops_the_run_and_the_next_run_goes_on(tmp_path):
    exports = [export("NAIVE", case("a"), case("b"), case("c"))]

    assert crosscheck.run(exports, 3, tmp_path, agreeing, limit=1) == 1
    assert crosscheck.run(exports, 3, tmp_path, agreeing) == 2


def test_waiting_statements_and_missing_scores_are_left_out_of_the_pairs():
    item = dict(case("a", holds=(True, None), faithfulness=None), mode="NAIVE", scoringId="s-NAIVE")

    row = crosscheck.result(item, {"faithfulness": 0.9, "relevancy": None, "statements": [False, True]})

    assert row["statements"] == [[True, False]]
    assert row["faithfulness"] is None
    assert row["relevancy"] is None


def test_results_are_never_written_inside_the_repository():
    with pytest.raises(SystemExit):
        crosscheck.run([export("NAIVE", case("a"))], 1, crosscheck.REPOSITORY / "eval-crosscheck", agreeing)


def test_an_export_is_read_with_or_without_its_envelope(tmp_path):
    body = export("NAIVE", case("a"))
    (tmp_path / "bare.json").write_text(json.dumps(body))
    (tmp_path / "wrapped.json").write_text(json.dumps({"code": 200, "message": "ok", "data": body}))

    assert crosscheck.load(tmp_path / "bare.json") == body
    assert crosscheck.load(tmp_path / "wrapped.json") == body


def test_a_saved_refusal_is_not_read_as_an_export(tmp_path):
    (tmp_path / "refused.json").write_text(json.dumps(
        {"code": 409, "message": "Answers still wait for a judge", "data": None}))

    with pytest.raises(SystemExit, match="refused.json holds no export: Answers still wait for a judge"):
        crosscheck.load(tmp_path / "refused.json")
    (tmp_path / "empty.json").write_text(json.dumps({"code": 200, "data": {"scoringId": "s-NAIVE", "mode": "NAIVE"}}))
    with pytest.raises(SystemExit, match="empty.json holds no export: no cases"):
        crosscheck.load(tmp_path / "empty.json")


def test_the_summary_is_written_beside_the_results(tmp_path):
    crosscheck.run([export("NAIVE", case("a"), case("b"))], 2, tmp_path, agreeing)

    summary = crosscheck.summarize(tmp_path)

    assert summary["overall"]["answers"] == 2
    assert json.loads((tmp_path / crosscheck.SUMMARY).read_text()) == summary


def test_importing_the_script_does_not_load_deepeval():
    # In a fresh process: DeepEval's pytest plugin has already loaded it into this one.
    import subprocess
    import sys
    loaded = subprocess.run([sys.executable, "-c", "import crosscheck, sys; print('deepeval' in sys.modules)"],
                            cwd=crosscheck.REPOSITORY / "eval-crosscheck", capture_output=True, text=True, check=True)
    assert loaded.stdout.strip() == "False"


def test_results_written_before_answers_had_a_scoring_are_refused(tmp_path):
    (tmp_path / crosscheck.RESULTS).write_text(json.dumps({"mode": "NAIVE", "caseId": "a", "failed": False}) + "\n")

    with pytest.raises(SystemExit, match="move the output folder aside"):
        crosscheck.run([export("NAIVE", case("a"))], 1, tmp_path, agreeing)
    with pytest.raises(SystemExit, match="move the output folder aside"):
        crosscheck.summarize(tmp_path)


def test_answers_an_export_left_out_are_warned_of_and_counted(tmp_path, capsys):
    exports = [dict(export("NAIVE", case("a")), leftOut=2), export("AGENTIC", case("a"))]

    crosscheck.run(exports, 1, tmp_path, agreeing)

    assert "scoring s-NAIVE left out 2" in capsys.readouterr().err
    assert crosscheck.summarize(tmp_path)["leftOut"] == {"s-NAIVE": 2, "s-AGENTIC": 0}


def test_sources_fit_up_to_the_limit():
    assert crosscheck.fits(None)
    assert crosscheck.fits(["x" * (crosscheck.SOURCE_CHARS - 1), "y"])
    assert not crosscheck.fits(["x" * crosscheck.SOURCE_CHARS, "y"])


def test_an_answer_left_out_of_faithfulness_keeps_its_other_checks_and_the_reason():
    item = dict(case("a"), mode="AGENTIC", scoringId="s-AGENTIC")

    row = crosscheck.result(item, {"faithfulness": None, "faithfulnessOut": "too long", "relevancy": 0.8,
                                   "statements": [True, False]})

    assert not row["failed"]
    assert row["faithfulness"] is None
    assert row["faithfulnessOut"] == "too long"
    assert row["relevancy"] == [1.0, 0.8]
    assert row["statements"] == [[True, True], [False, False]]
    assert "faithfulnessOut" not in crosscheck.result(item, agreeing(item))


def test_an_answer_whose_faithfulness_failed_is_tried_again_but_not_one_too_long(tmp_path):
    exports = [export("AGENTIC", case("a"), case("b"))]
    first = {"a": "ValidationError", "b": "too long"}
    crosscheck.run(exports, 2, tmp_path, lambda item: dict(agreeing(item), faithfulness=None,
                                                         faithfulnessOut=first[item["caseId"]]))
    again = []

    assert crosscheck.run(exports, 2, tmp_path, lambda item: again.append(item["caseId"]) or agreeing(item)) == 1
    assert again == ["a"]
    assert crosscheck.summarize(tmp_path)["overall"]["faithfulnessOut"] == {"too long": 1}


def test_a_statement_that_holds_scores_the_top_of_g_evals_scale():
    steps = crosscheck.statement_steps("MADE-UP STATEMENT")

    assert "MADE-UP STATEMENT" in steps[0]
    assert "Score 10 if it does and 0 if it does not" in steps[-1]


def test_each_kept_statement_records_its_kind():
    item = dict(case("a", holds=(True, None, False)), mode="NAIVE", scoringId="s-NAIVE")
    item["statements"][2]["kind"] = "FORBIDDEN"

    row = crosscheck.result(item, {"faithfulness": 0.4, "relevancy": 1.0, "statements": [True, True, True]})

    assert row["statements"] == [[True, True], [False, True]]
    assert row["kinds"] == ["REQUIRED", "FORBIDDEN"]


def test_faithfulness_is_measured_only_when_there_are_sources_that_fit():
    never = lambda: pytest.fail("measured")  # noqa: E731

    assert crosscheck.measured_faithfulness({"sources": None}, never) == (None, None)
    assert crosscheck.measured_faithfulness({"sources": []}, never) == (None, None)
    too_long = {"sources": ["x" * (crosscheck.SOURCE_CHARS + 1)]}
    assert crosscheck.measured_faithfulness(too_long, never) == (None, "too long")
    assert crosscheck.measured_faithfulness({"sources": ["MADE-UP SOURCE"]}, lambda: 0.7) == (0.7, None)


def test_a_faithfulness_failure_is_recorded_not_raised():
    def failing():
        raise ValueError("MADE-UP")

    assert crosscheck.measured_faithfulness({"sources": ["MADE-UP SOURCE"]}, failing) == (None, "ValueError")


def test_the_local_models_settings_are_pinned(monkeypatch):
    monkeypatch.delenv("DEEPEVAL_PER_TASK_TIMEOUT_SECONDS_OVERRIDE", raising=False)
    monkeypatch.delenv("DEEPEVAL_TELEMETRY_OPT_OUT", raising=False)

    crosscheck.deepeval_environment()

    assert crosscheck.model_options() == {"num_ctx": 32768, "num_predict": 4096, "repeat_penalty": 1.1}
    assert crosscheck.faithfulness_options() == {"truths_extraction_limit": 40}
    assert crosscheck.SOURCE_CHARS == 40000
    import os
    assert os.environ["DEEPEVAL_TELEMETRY_OPT_OUT"] == "YES"
    assert os.environ["DEEPEVAL_PER_TASK_TIMEOUT_SECONDS_OVERRIDE"] == "1800"


def test_results_written_before_statements_had_their_kind_are_refused(tmp_path):
    row = {"mode": "NAIVE", "scoringId": "s-NAIVE", "caseId": "a", "failed": False, "faithfulness": None,
           "relevancy": None, "statements": [[True, False]]}
    (tmp_path / crosscheck.RESULTS).write_text(json.dumps(row) + "\n")

    with pytest.raises(SystemExit, match="had their kind.*output folder aside"):
        crosscheck.run([export("NAIVE", case("a"))], 1, tmp_path, agreeing)
    with pytest.raises(SystemExit, match="had their kind.*output folder aside"):
        crosscheck.summarize(tmp_path)


def test_a_later_run_of_some_exports_keeps_the_others_left_out_counts(tmp_path):
    crosscheck.run([dict(export("NAIVE", case("a")), leftOut=2), export("AGENTIC", case("a"))], 1, tmp_path, agreeing)

    crosscheck.run([dict(export("AGENTIC", case("a")), leftOut=1)], 1, tmp_path, agreeing)

    assert crosscheck.summarize(tmp_path)["leftOut"] == {"s-NAIVE": 2, "s-AGENTIC": 1}


def test_an_old_line_without_kinds_is_accepted_once_a_later_line_replaces_it(tmp_path):
    old = {"mode": "NAIVE", "scoringId": "s-NAIVE", "caseId": "a", "failed": False, "faithfulness": None,
           "relevancy": None, "statements": [[True, False]]}
    (tmp_path / crosscheck.RESULTS).write_text(json.dumps(old) + "\n" + json.dumps(dict(old, kinds=["REQUIRED"])) + "\n")

    assert crosscheck.run([export("NAIVE", case("a"))], 1, tmp_path, lambda item: pytest.fail("judged again")) == 0
    assert crosscheck.summarize(tmp_path)["overall"]["statementsByKind"]["REQUIRED"]["n"] == 1
