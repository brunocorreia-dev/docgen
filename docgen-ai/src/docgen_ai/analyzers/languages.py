"""Languages by file extension or well-known file name, with file and line counts."""

from collections import defaultdict
from collections.abc import Sequence
from pathlib import PurePosixPath

from docgen_ai.contract import ContextFile, LanguageStat

EXTENSIONS: dict[str, str] = {
    ".java": "Java",
    ".kt": "Kotlin",
    ".kts": "Kotlin",
    ".scala": "Scala",
    ".groovy": "Groovy",
    ".py": "Python",
    ".pyi": "Python",
    ".js": "JavaScript",
    ".mjs": "JavaScript",
    ".cjs": "JavaScript",
    ".jsx": "JavaScript",
    ".ts": "TypeScript",
    ".tsx": "TypeScript",
    ".go": "Go",
    ".rs": "Rust",
    ".c": "C",
    ".h": "C",
    ".cc": "C++",
    ".cpp": "C++",
    ".cxx": "C++",
    ".hpp": "C++",
    ".cs": "C#",
    ".rb": "Ruby",
    ".php": "PHP",
    ".swift": "Swift",
    ".dart": "Dart",
    ".sql": "SQL",
    ".sh": "Shell",
    ".bash": "Shell",
    ".ps1": "PowerShell",
    ".html": "HTML",
    ".htm": "HTML",
    ".css": "CSS",
    ".scss": "SCSS",
    ".vue": "Vue",
    ".svelte": "Svelte",
    ".xml": "XML",
    ".yml": "YAML",
    ".yaml": "YAML",
    ".json": "JSON",
    ".toml": "TOML",
    ".md": "Markdown",
    ".properties": "Properties",
    ".gradle": "Groovy",
}
FILE_NAMES: dict[str, str] = {
    "Dockerfile": "Dockerfile",
    "Makefile": "Makefile",
    "CMakeLists.txt": "CMake",
}


def language_of(path: str) -> str | None:
    name = PurePosixPath(path).name
    if name in FILE_NAMES:
        return FILE_NAMES[name]
    if name.startswith("Dockerfile."):
        return "Dockerfile"
    return EXTENSIONS.get(PurePosixPath(name).suffix.lower())


def count_lines(text: str) -> int:
    if not text:
        return 0
    return text.count("\n") + (0 if text.endswith("\n") else 1)


def language_stats(files: Sequence[ContextFile]) -> list[LanguageStat]:
    """Most lines first; ties by name. Files of unknown type are not counted."""
    file_counts: dict[str, int] = defaultdict(int)
    line_counts: dict[str, int] = defaultdict(int)
    for file in files:
        language = language_of(file.path)
        if language is None:
            continue
        file_counts[language] += 1
        line_counts[language] += count_lines(file.content)
    return sorted(
        (
            LanguageStat(name=name, files=file_counts[name], lines=line_counts[name])
            for name in file_counts
        ),
        key=lambda stat: (-stat.lines, stat.name),
    )
