"""Tests for release.py. Run: python3 -m unittest discover -s infrastructure/scripts/tests"""

from __future__ import annotations

import contextlib
import io
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import release

PARENT_POM = """<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <parent>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-parent</artifactId>
    <version>9.9.9</version>
  </parent>
  <groupId>io.github.brunocorreiadev</groupId>
  <artifactId>docgen</artifactId>
  <version>{version}</version>
  <modules>
    <module>docgen-backend</module>
    <module>docgen-desktop</module>
    <module>docgen-added-later</module>
  </modules>
</project>
"""

MODULE_POM = """<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <parent>
    <groupId>io.github.brunocorreiadev</groupId>
    <artifactId>docgen</artifactId>
    <version>{version}</version>
  </parent>
  <artifactId>{module}</artifactId>
</project>
"""

CHANGELOG = """# Changelog

Text before the first entry.

## [Não publicado]

- Something after the release.

## [0.2.0] - 2027-01-10

### Adicionado

- A feature, see [the guide](docs/usuario/guia.md) and [the ADR](docs/adr/0010.md#context).
- A link that stays: [site](https://example.com) and [section](#notes).

## [0.1.0] - 2026-12-17

- The first one.

[0.2.0]: https://github.com/owner/repo/releases/tag/v0.2.0
[0.1.0]: https://github.com/owner/repo/releases/tag/v0.1.0
"""


LOCK = """version = 1

[[package]]
name = "annotated-types"
version = "0.7.0"

[[package]]
name = "docgen-ai"
version = "{version}"
source = {{ editable = "." }}
"""


def repository(
    root: Path,
    version: str = "0.2.0",
    backend: str | None = None,
    added_later: str | None = None,
    engine: str | None = None,
    lock: str | None = None,
    changelog: str = CHANGELOG,
) -> Path:
    """A repository with the files release.py reads, every version set to `version` unless an
    argument names another one."""
    (root / "pom.xml").write_text(PARENT_POM.format(version=version), encoding="utf-8")
    for module, value in (
        ("docgen-backend", backend or version),
        ("docgen-desktop", version),
        ("docgen-added-later", added_later or version),
    ):
        (root / module).mkdir()
        (root / module / "pom.xml").write_text(
            MODULE_POM.format(version=value, module=module), encoding="utf-8"
        )
    (root / "docgen-ai/src/docgen_ai").mkdir(parents=True)
    (root / "docgen-ai/pyproject.toml").write_text(
        f'[project]\nname = "docgen-ai"\nversion = "{version}"\n', encoding="utf-8"
    )
    (root / "docgen-ai/uv.lock").write_text(LOCK.format(version=lock or version), encoding="utf-8")
    (root / "docgen-ai/src/docgen_ai/__init__.py").write_text(
        f'"""Engine."""\n\nENGINE_VERSION = "{engine or version}"\nCONTRACT_VERSION = "1.4"\n',
        encoding="utf-8",
    )
    (root / "CHANGELOG.md").write_text(changelog, encoding="utf-8")
    (root / "docs/releases").mkdir(parents=True)
    for suffix in (".md", ".pt-BR.md"):
        name = version.removesuffix("-SNAPSHOT") + suffix
        (root / "docs/releases" / name).write_text("# Notes\n", encoding="utf-8")
    return root


class ReleaseTest(unittest.TestCase):
    def setUp(self) -> None:
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)


class CheckTest(ReleaseTest):
    def test_accepts_a_tag_that_matches_every_version(self) -> None:
        repository(self.root)
        self.assertEqual(release.check(self.root, "v0.2.0"), [])

    def test_a_candidate_tag_names_the_same_version(self) -> None:
        repository(self.root)
        self.assertEqual(release.check(self.root, "v0.2.0-rc.1"), [])

    def test_reads_the_project_version_not_the_spring_boot_parent(self) -> None:
        repository(self.root)
        self.assertEqual(release.pom_versions(self.root)["pom.xml"], "0.2.0")

    def test_names_each_file_whose_version_differs(self) -> None:
        repository(self.root, backend="0.2.0-SNAPSHOT", engine="0.1.9")
        problems = release.check(self.root, "v0.2.0")
        self.assertEqual(len(problems), 2)
        self.assertIn("docgen-backend/pom.xml (parent) is '0.2.0-SNAPSHOT'", problems[0])
        self.assertIn("ENGINE_VERSION is '0.1.9'", problems[1])

    def test_checks_every_module_that_the_build_has(self) -> None:
        repository(self.root, added_later="0.1.0")
        self.assertEqual(
            release.check(self.root, "v0.2.0"),
            ["docgen-added-later/pom.xml (parent) is '0.1.0', the tag names '0.2.0'"],
        )

    def test_the_lock_file_names_the_version_of_the_engine(self) -> None:
        repository(self.root, lock="0.1.0")
        self.assertEqual(
            release.check(self.root, "v0.2.0"),
            ["docgen-ai/uv.lock is '0.1.0', the tag names '0.2.0'"],
        )

    def test_a_snapshot_is_never_released(self) -> None:
        repository(self.root, version="0.2.0-SNAPSHOT")
        self.assertEqual(len(release.check(self.root, "v0.2.0")), 7)

    def test_needs_a_changelog_entry(self) -> None:
        repository(self.root, version="0.3.0")
        self.assertEqual(
            release.check(self.root, "v0.3.0"), ["CHANGELOG.md has no entry '## [0.3.0]'"]
        )

    def test_only_the_final_version_needs_a_date(self) -> None:
        repository(
            self.root,
            changelog=CHANGELOG.replace("[0.2.0] - 2027-01-10", "[0.2.0] - em preparação"),
        )
        self.assertEqual(release.check(self.root, "v0.2.0-rc.1"), [])
        self.assertEqual(
            release.check(self.root, "v0.2.0"),
            ["CHANGELOG.md: the entry '## [0.2.0]' has no date"],
        )

    def test_needs_the_notes_in_both_languages(self) -> None:
        repository(self.root)
        (self.root / "docs/releases/0.2.0.md").unlink()
        self.assertEqual(
            release.check(self.root, "v0.2.0-rc.1"), ["docs/releases/0.2.0.md does not exist"]
        )

    def test_rejects_tags_that_are_not_releases(self) -> None:
        repository(self.root)
        for tag in ("0.2.0", "v0.2", "v0.2.0.1", "v0.2.0+build.5", "v0.2.0-", "release-0.2.0"):
            with self.subTest(tag=tag):
                problems = release.check(self.root, tag)
                self.assertEqual(len(problems), 1)
                self.assertIn("is not v<MAJOR>.<MINOR>.<PATCH>", problems[0])


class ThisRepositoryTest(unittest.TestCase):
    def test_could_have_a_candidate_now(self) -> None:
        root = Path(__file__).resolve().parents[3]
        version = release.code_versions(root)["pom.xml"]
        self.assertEqual(release.check(root, f"v{version}-rc.1"), [])


class NotesTest(ReleaseTest):
    def test_holds_only_the_entry_of_the_tag(self) -> None:
        repository(self.root)
        text = release.notes(self.root, "v0.2.0")
        self.assertTrue(text.startswith("### Adicionado\n"))
        self.assertNotIn("## [0.2.0]", text)
        self.assertNotIn("The first one", text)
        self.assertNotIn("after the release", text)
        self.assertNotIn("releases/tag", text)

    def test_the_last_entry_ends_before_the_link_definitions(self) -> None:
        repository(self.root, version="0.1.0")
        self.assertEqual(release.notes(self.root, "v0.1.0"), "- The first one.\n")

    def test_relative_links_point_to_the_files_of_the_tag(self) -> None:
        repository(self.root)
        text = release.notes(self.root, "v0.2.0", "owner/repo")
        base = "https://github.com/owner/repo/blob/v0.2.0/"
        self.assertIn(f"[the guide]({base}docs/usuario/guia.md)", text)
        self.assertIn(f"[the ADR]({base}docs/adr/0010.md#context)", text)
        self.assertIn("[site](https://example.com)", text)
        self.assertIn("[section](#notes)", text)

    def test_without_a_repository_links_stay_relative(self) -> None:
        repository(self.root)
        self.assertIn("(docs/usuario/guia.md)", release.notes(self.root, "v0.2.0"))

    def test_a_candidate_says_so_first(self) -> None:
        repository(self.root)
        text = release.notes(self.root, "v0.2.0-rc.2")
        self.assertTrue(text.startswith("**Versão candidata (v0.2.0-rc.2).**"))
        self.assertIn("### Adicionado", text)

    def test_refuses_a_version_without_an_entry(self) -> None:
        repository(self.root, version="0.3.0")
        with self.assertRaises(SystemExit):
            release.notes(self.root, "v0.3.0")


class MainTest(ReleaseTest):
    def test_usage_errors_exit_64(self) -> None:
        for argv in (["release.py"], ["release.py", "check"], ["release.py", "publish", "v1.0.0"]):
            with self.subTest(argv=argv), contextlib.redirect_stderr(io.StringIO()) as err:
                self.assertEqual(release.main(argv), 64)
                self.assertIn("Usage:", err.getvalue())


if __name__ == "__main__":
    unittest.main()
