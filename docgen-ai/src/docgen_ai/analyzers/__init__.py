"""Deterministic analyzers: facts extracted from the context package, never from the model.

They only read the text the Java application sent (D-05); nothing touches the disk, the network
or a subprocess. Malformed manifests are reported with an ``error`` instead of failing the
analysis.
"""

from collections.abc import Sequence

from docgen_ai.analyzers.languages import language_stats
from docgen_ai.analyzers.manifests import read_manifests
from docgen_ai.analyzers.technologies import detect_technologies
from docgen_ai.contract import ContextFile, ProjectFacts


def extract_facts(files: Sequence[ContextFile]) -> ProjectFacts:
    manifests = read_manifests(files)
    return ProjectFacts(
        languages=language_stats(files),
        manifests=manifests,
        technologies=detect_technologies(files, manifests),
    )


__all__ = ["extract_facts"]
