"""Whether what an agent answered in a step is right (plan, section 8.3).

A program decides, and no model judges another. Whether a note is worth keeping is what no program
can tell, so it waits for a person.
"""

import re
import unicodedata
from collections import Counter
from collections.abc import Mapping, Sequence
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

from docgen_eval.answers import clean_path, planned
from docgen_eval.manifest import Manifest
from docgen_eval.steps import StepCase

SERIOUS = "high"
"""What DocGen asks to solve before the change is used. The other findings are advice."""


@dataclass(frozen=True)
class Grade:
    right: bool | None
    """None is for a person to tell."""
    about: Mapping[str, Any] = field(default_factory=dict)
    """Counts, and names of files of the case. The words of the model are not here."""
    judgement: Mapping[str, Any] | None = None
    """Of what the agent left, when the checks of the case are who decides."""

    def verdict(self, ended: str = "finished") -> dict[str, Any]:
        """What the record says of it. As in a task, a model that had no time to answer was
        stopped by the hardware."""
        origin = None if self.right is not False else "hardware" if ended == "time" else "model"
        return {"grade": dict(self.about), "success": self.right, "origin": origin}


def plain(text: str) -> str:
    """Without capitals and accents: the case says which words it looks for in this form."""
    letters = unicodedata.normalize("NFKD", text.lower())
    return "".join(letter for letter in letters if not unicodedata.combining(letter))


def grade_plan(step: StepCase, start: Manifest, request: str, plan: Mapping[str, Any]) -> Grade:
    about = planned(step.case, start, request, plan)
    right = about["neededCited"] == about["needed"] and not about["unknown"]
    return Grade(right, about)


def grade_review(step: StepCase, review: Mapping[str, Any]) -> Grade:
    findings: Sequence[Mapping[str, Any]] = review.get("findings") or ()
    severities = Counter(finding["severity"] for finding in findings)
    about: dict[str, Any] = {"findings": dict(sorted(severities.items()))}
    if not step.expected:
        # A finding that is advice does not ask the user for another round.
        return Grade(not severities[SERIOUS], {"planted": False, **about})
    found = [
        finding["severity"]
        for finding in findings
        if clean_path(finding.get("path") or "") == step.expected["path"]
        and _says(step, finding["message"], finding.get("suggestion"))
    ]
    return Grade(bool(found), {"planted": True, **about, "foundAs": found})


def grade_cause(step: StepCase, diagnosis: Mapping[str, Any]) -> Grade:
    correction = diagnosis.get("correction") or {}
    files = {clean_path(path) for path in correction.get("files") or ()}
    says = _says(step, diagnosis["cause"], correction.get("title"), correction.get("description"))
    return Grade(
        says and step.expected["path"] in files,
        {"says": says, "file": step.expected["path"] in files, "corrects": bool(correction)},
    )


def grade_change(about: Mapping[str, Any], judgement: Mapping[str, Any]) -> Grade:
    """Of what an executor changed, for the case or to correct what a debugger found.

    It comes from what the record says, so a judgement that is made again gives another grade.
    """
    if "causeRight" not in about:
        return Grade(judgement["right"] and not about["outside"], about, judgement)
    # The correction has to make the tests pass that did not. DocGen knows of no other check.
    tests = judgement["tests"].values()
    passes = bool(tests) and all(outcome == "passed" for outcome in tests)
    return Grade(about["causeRight"] and passes, {**about, "passes": passes}, judgement)


def grade_documentation(step: StepCase, done: Sequence[tuple[str, str]], tree: Path) -> Grade:
    """``done`` is what the documenter changed, already written in ``tree``."""
    due = bool(step.expected)
    about: dict[str, Any] = {"due": due, "files": len(done)}
    if not due or not done:
        return Grade(due == bool(done), about)
    path = step.expected["path"]
    # The one who was asked to document may have removed it.
    text = (tree / path).read_text(encoding="utf-8") if (tree / path).is_file() else ""
    says = all(part in text for part in step.expected["has"]) and not any(
        part in text for part in step.expected.get("lacks", ())
    )
    only = done == [("modify", path)]
    return Grade(says and only, {**about, "says": says, "only": only})


def grade_notes(notes: Sequence[Mapping[str, Any]]) -> Grade:
    return Grade(None, {"notes": dict(sorted(Counter(n["category"] for n in notes).items()))})


def _says(step: StepCase, *texts: str | None) -> bool:
    said = plain(" ".join(text for text in texts if text))
    return re.search(step.expected["says"], said) is not None
