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


def test_a_limit_stops_the_run_and_the_next_run_goes_on(tmp_path):
    exports = [export("NAIVE", case("a"), case("b"), case("c"))]

    assert crosscheck.run(exports, 3, tmp_path, agreeing, limit=1) == 1
    assert crosscheck.run(exports, 3, tmp_path, agreeing) == 2


def test_waiting_statements_and_missing_scores_are_left_out_of_the_pairs():
    item = dict(case("a", holds=(True, None), faithfulness=None), mode="NAIVE")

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
