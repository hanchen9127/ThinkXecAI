"""Agreement between the application's scores and DeepEval's (ADR 101). Pure functions, no model and no I/O."""

from __future__ import annotations

import hashlib
import math
from collections import defaultdict

SPEARMAN_POOR = 0.5
GAP_POOR = 0.15
KAPPA_POOR = 0.6


def sample(exports: list[dict], cases: int) -> list[str]:
    """The ids of ``cases`` cases judged in every export, by a fixed rule.

    Each question type gets cases in proportion to its share of the shared cases (largest remainder, ties to the type
    named first in alphabetical order); within a type, cases are taken in the order of the SHA-256 of their id.
    """
    if not exports:
        return []
    shared = set.intersection(*({case["caseId"] for case in export["cases"]} for export in exports))
    types = {case["caseId"]: case["questionType"] for case in exports[0]["cases"] if case["caseId"] in shared}
    by_type: dict[str, list[str]] = defaultdict(list)
    for case_id, question_type in types.items():
        by_type[question_type].append(case_id)
    for ids in by_type.values():
        ids.sort(key=lambda case_id: hashlib.sha256(case_id.encode("utf-8")).hexdigest())
    take = min(cases, len(shared))
    quotas = {question_type: take * len(ids) / len(shared) for question_type, ids in by_type.items()}
    counts = {question_type: math.floor(quota) for question_type, quota in quotas.items()}
    left = take - sum(counts.values())
    for question_type in sorted(quotas, key=lambda t: (-(quotas[t] - counts[t]), t))[:left]:
        counts[question_type] += 1
    chosen: list[str] = []
    for question_type in sorted(by_type):
        chosen.extend(by_type[question_type][: counts[question_type]])
    return chosen


def ranks(values: list[float]) -> list[float]:
    """1-based ranks, ties given the mean of the ranks they span."""
    order = sorted(range(len(values)), key=lambda i: values[i])
    result = [0.0] * len(values)
    i = 0
    while i < len(order):
        j = i
        while j + 1 < len(order) and values[order[j + 1]] == values[order[i]]:
            j += 1
        for k in range(i, j + 1):
            result[order[k]] = (i + j) / 2 + 1
        i = j + 1
    return result


def spearman(xs: list[float], ys: list[float]) -> float | None:
    """Spearman's rank correlation: Pearson's on the ranks. None when either side is constant or n < 2."""
    if len(xs) != len(ys):
        raise ValueError("paired lists differ in length")
    if len(xs) < 2:
        return None
    rx, ry = ranks(xs), ranks(ys)
    mx, my = sum(rx) / len(rx), sum(ry) / len(ry)
    sx = math.sqrt(sum((x - mx) ** 2 for x in rx))
    sy = math.sqrt(sum((y - my) ** 2 for y in ry))
    if sx == 0 or sy == 0:
        return None
    return sum((x - mx) * (y - my) for x, y in zip(rx, ry)) / (sx * sy)


def mean_gap(xs: list[float], ys: list[float]) -> float | None:
    """The mean absolute difference of paired scores; None when there is no pair."""
    if len(xs) != len(ys):
        raise ValueError("paired lists differ in length")
    return sum(abs(x - y) for x, y in zip(xs, ys)) / len(xs) if xs else None


def kappa(xs: list[bool], ys: list[bool]) -> float | None:
    """Cohen's kappa of two raters' yes or no. None without pairs, or when chance agreement is 1."""
    if len(xs) != len(ys):
        raise ValueError("paired lists differ in length")
    n = len(xs)
    if n == 0:
        return None
    observed = sum(x == y for x, y in zip(xs, ys)) / n
    px, py = sum(xs) / n, sum(ys) / n
    chance = px * py + (1 - px) * (1 - py)
    if chance == 1:
        return None
    return (observed - chance) / (1 - chance)


def percent(xs: list[bool], ys: list[bool]) -> float | None:
    """The share of pairs that agree; None without pairs."""
    if len(xs) != len(ys):
        raise ValueError("paired lists differ in length")
    return sum(x == y for x, y in zip(xs, ys)) / len(xs) if xs else None


def _rounded(value: float | None) -> float | None:
    return None if value is None else round(value, 4)


def score_figures(pairs: list[tuple[float, float]]) -> dict:
    """n, Spearman and the mean gap of (application, DeepEval) pairs, and whether they agree poorly."""
    xs, ys = [p[0] for p in pairs], [p[1] for p in pairs]
    rho, gap = spearman(xs, ys), mean_gap(xs, ys)
    poor = (rho is not None and rho < SPEARMAN_POOR) or (gap is not None and gap > GAP_POOR)
    return {"n": len(pairs), "spearman": _rounded(rho), "meanGap": _rounded(gap), "poor": poor}


def statement_figures(pairs: list[tuple[bool, bool]]) -> dict:
    """n, percent agreement and Cohen's kappa of (final verdict, DeepEval) pairs, and whether they agree poorly."""
    xs, ys = [p[0] for p in pairs], [p[1] for p in pairs]
    k = kappa(xs, ys)
    return {"n": len(pairs), "percent": _rounded(percent(xs, ys)), "kappa": _rounded(k),
            "poor": k is not None and k < KAPPA_POOR}


def summary(results: list[dict]) -> dict:
    """Figures only, overall and per mode, from per-answer results; no text of any answer is copied.

    A result is ``{mode, failed, faithfulness: [app, deepeval] | None, relevancy: ..., statements: [[final, deepeval],
    ...], kinds: [REQUIRED | FORBIDDEN, ...]}``, with ``faithfulnessOut`` when faithfulness was left out; a failed one is counted and left out of every
    figure, and an answer left out of faithfulness is counted by reason.
    """
    def figures(of: list[dict]) -> dict:
        kept = [r for r in of if not r["failed"]]
        return {
            "answers": len(of),
            "failed": len(of) - len(kept),
            "faithfulness": score_figures([tuple(r["faithfulness"]) for r in kept if r["faithfulness"]]),
            "faithfulnessOut": {reason: sum(r.get("faithfulnessOut") == reason for r in kept)
                                for reason in sorted({r["faithfulnessOut"] for r in kept if r.get("faithfulnessOut")})},
            "relevancy": score_figures([tuple(r["relevancy"]) for r in kept if r["relevancy"]]),
            "statements": statement_figures([tuple(s) for r in kept for s in r["statements"]]),
            "statementsByKind": {kind: statement_figures([tuple(s) for r in kept
                                                          for s, k in zip(r["statements"], r.get("kinds") or [])
                                                          if k == kind])
                                 for kind in ("REQUIRED", "FORBIDDEN")},
        }

    modes = sorted({r["mode"] for r in results})
    overall = figures(results)
    poor = [metric for metric in ("faithfulness", "relevancy", "statements") if overall[metric]["poor"]]
    return {"overall": overall, "byMode": {mode: figures([r for r in results if r["mode"] == mode])
                                           for mode in modes}, "poorOverall": poor}
