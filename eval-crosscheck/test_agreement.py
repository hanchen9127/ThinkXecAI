"""The cross-check's sample rule and agreement figures, worked out by hand on made-up exports. No model is called."""

import hashlib
import json

import pytest

import agreement


def export(mode, cases):
    return {"ragMode": mode, "cases": [{"caseId": case_id, "questionType": question_type,
                                        "question": "MADE-UP QUESTION TEXT", "answer": "MADE-UP ANSWER TEXT"}
                                       for case_id, question_type in cases]}


TYPES = [("a1", "MULTI_HOP"), ("a2", "MULTI_HOP"), ("a3", "MULTI_HOP"), ("b1", "SIMPLE"), ("c1", "TEMPORAL")]


def test_the_sample_is_of_shared_cases_in_proportion_and_by_hash():
    exports = [export("NAIVE", TYPES), export("AGENTIC", [case for case in TYPES if case[0] != "a3"])]

    chosen = agreement.sample(exports, 3)

    # shared: a1, a2 (multi-hop), b1, c1; quotas 1.5, 0.75, 0.75: floors 1, 0, 0; the remainder of 2 goes to the
    # largest fractions, 0.75 each, alphabetically: SIMPLE and TEMPORAL
    multi_hop = sorted(["a1", "a2"], key=lambda c: hashlib.sha256(c.encode()).hexdigest())
    assert chosen == [multi_hop[0], "b1", "c1"]
    assert agreement.sample(exports, 3) == chosen
    assert agreement.sample(list(reversed(exports)), 3) == chosen


def test_asking_for_more_than_are_shared_gives_them_all():
    exports = [export("NAIVE", TYPES), export("HYBRID", TYPES)]

    assert sorted(agreement.sample(exports, 40)) == ["a1", "a2", "a3", "b1", "c1"]
    assert agreement.sample([], 40) == []


def test_ties_take_the_mean_rank():
    assert agreement.ranks([0.5, 0.2, 0.5, 0.9]) == [2.5, 1.0, 2.5, 4.0]


def test_spearman_by_hand():
    # ranks 1 2 3 against 1 3 2: d = 0, 1, 1; rho = 1 - 6 * 2 / (3 * 8) = 0.5
    assert agreement.spearman([0.1, 0.2, 0.3], [0.1, 0.9, 0.5]) == pytest.approx(0.5)
    assert agreement.spearman([0.1, 0.2, 0.3], [0.3, 0.2, 0.1]) == pytest.approx(-1.0)
    assert agreement.spearman([0.4, 0.4], [0.1, 0.2]) is None
    assert agreement.spearman([0.4], [0.1]) is None


def test_mean_gap_by_hand():
    assert agreement.mean_gap([1.0, 0.5, 0.0], [0.8, 0.5, 0.3]) == pytest.approx((0.2 + 0 + 0.3) / 3)
    assert agreement.mean_gap([], []) is None


def test_kappa_by_hand():
    # 10 pairs: 4 yes-yes, 1 yes-no, 1 no-yes, 4 no-no; observed 0.8, chance 0.5 * 0.5 * 2 = 0.5; kappa 0.6
    xs = [True] * 5 + [False] * 5
    ys = [True] * 4 + [False] + [True] + [False] * 4
    assert agreement.kappa(xs, ys) == pytest.approx(0.6)
    assert agreement.percent(xs, ys) == pytest.approx(0.8)
    assert agreement.kappa([True, True], [True, True]) is None
    assert agreement.kappa([], []) is None


def test_poor_agreement_by_the_thresholds():
    # rho is exactly 0.5, not below it, but the mean gap, (0 + 0.7 + 0.2) / 3 = 0.3, is above 0.15
    assert agreement.score_figures([(0.1, 0.1), (0.2, 0.9), (0.3, 0.5)])["poor"] is True
    assert agreement.score_figures([(0.1, 0.1), (0.2, 0.9), (0.3, 0.5)])["meanGap"] == pytest.approx(0.3)
    assert agreement.score_figures([(1.0, 1.0), (0.5, 0.6), (0.0, 0.1)]) == {
        "n": 3, "spearman": 1.0, "meanGap": 0.0667, "poor": False}
    assert agreement.score_figures([(0.1, 0.3), (0.2, 0.1), (0.3, 0.2)])["poor"] is True
    xs = [True] * 5 + [False] * 5
    ys = [True] * 4 + [False] + [True] + [False] * 4
    assert agreement.statement_figures(list(zip(xs, ys)))["poor"] is False
    assert agreement.statement_figures([(True, False), (False, True), (True, True), (False, False)])["poor"] is True


def test_the_summary_holds_figures_and_no_text():
    results = [
        {"mode": "NAIVE", "failed": False, "faithfulness": [1.0, 0.9], "relevancy": [1.0, 1.0],
         "statements": [[True, True], [False, False]]},
        {"mode": "NAIVE", "failed": False, "faithfulness": [0.5, 0.4], "relevancy": None,
         "statements": [[True, False]]},
        {"mode": "AGENTIC", "failed": True, "faithfulness": None, "relevancy": None, "statements": []},
    ]

    summary = agreement.summary(results)

    assert summary["overall"]["answers"] == 3
    assert summary["overall"]["failed"] == 1
    assert summary["overall"]["faithfulness"]["n"] == 2
    assert summary["overall"]["relevancy"]["n"] == 1
    assert summary["overall"]["statements"]["n"] == 3
    assert list(summary["byMode"]) == ["AGENTIC", "NAIVE"]
    assert summary["byMode"]["AGENTIC"]["failed"] == 1
    assert "MADE-UP" not in json.dumps(summary)


def test_answers_left_out_of_faithfulness_are_counted_by_reason():
    results = [
        {"mode": "AGENTIC", "failed": False, "faithfulness": None, "faithfulnessOut": "too long",
         "relevancy": [1.0, 0.9], "statements": [[True, True]]},
        {"mode": "AGENTIC", "failed": False, "faithfulness": None, "faithfulnessOut": "ValidationError",
         "relevancy": [1.0, 0.9], "statements": []},
        {"mode": "AGENTIC", "failed": False, "faithfulness": None, "faithfulnessOut": "too long",
         "relevancy": None, "statements": []},
        {"mode": "NAIVE", "failed": False, "faithfulness": [0.5, 0.4], "relevancy": None, "statements": []},
    ]

    summary = agreement.summary(results)

    assert summary["overall"]["faithfulnessOut"] == {"ValidationError": 1, "too long": 2}
    assert summary["byMode"]["NAIVE"]["faithfulnessOut"] == {}
    assert summary["overall"]["faithfulness"]["n"] == 1
    assert summary["overall"]["relevancy"]["n"] == 2


def test_statements_are_also_summarized_by_kind():
    results = [
        {"mode": "NAIVE", "failed": False, "faithfulness": None, "relevancy": None,
         "statements": [[True, True], [False, False], [False, True]], "kinds": ["REQUIRED", "REQUIRED", "FORBIDDEN"]},
        {"mode": "NAIVE", "failed": False, "faithfulness": None, "relevancy": None,
         "statements": [[True, False]], "kinds": ["REQUIRED"]},
    ]

    by_kind = agreement.summary(results)["overall"]["statementsByKind"]

    assert by_kind["REQUIRED"]["n"] == 3
    assert by_kind["REQUIRED"]["percent"] == pytest.approx(2 / 3, abs=1e-4)
    assert by_kind["FORBIDDEN"]["n"] == 1
    assert by_kind["FORBIDDEN"]["percent"] == 0.0
