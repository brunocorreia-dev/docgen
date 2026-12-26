"""The settings of the uploader."""

import json
from dataclasses import dataclass
from pathlib import Path


@dataclass(frozen=True)
class Settings:
    server: str
    chunk_kb: int = 256
    timeout: int = 30
    retries: int = 2

    def __post_init__(self):
        _between("chunk_kb", self.chunk_kb, 1, 1024)
        _between("timeout", self.timeout, 1, 300)
        _between("retries", self.retries, 0, 5)


def _between(name, value, lowest, highest):
    if not isinstance(value, int) or not lowest <= value <= highest:
        raise ValueError(f"{name} goes from {lowest} to {highest}")


def load(path):
    """Reads the settings from a JSON file."""
    return Settings(**json.loads(Path(path).read_text(encoding="utf-8")))
