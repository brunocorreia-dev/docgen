"""What many executions share is written once (plan, section 7.6)."""

from pathlib import Path

import pytest
from docgen_eval.facts import Facts
from docgen_eval.journal import Journal

ONE = {"model": {"name": "a", "bytes": 1}, "machine": {"cores": 4}}


def test_the_same_facts_have_the_same_name(tmp_path: Path) -> None:
    journal = Journal(tmp_path / "facts.jsonl")
    facts = Facts(journal)
    name = facts.add(ONE)
    # The order of the fields is not a difference.
    assert facts.add({"machine": {"cores": 4}, "model": {"bytes": 1, "name": "a"}}) == name
    other = facts.add({**ONE, "machine": {"cores": 8}})
    assert other != name
    assert len(list(journal)) == 2

    read = Facts(Journal(tmp_path / "facts.jsonl"))
    assert read[name] == ONE
    assert other in read
    assert "another" not in read
    with pytest.raises(KeyError):
        read["another"]
