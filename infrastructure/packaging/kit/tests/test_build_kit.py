"""Tests for build_kit.py and for what goes into the kit.

Run: python3 -m unittest discover -s infrastructure/packaging/kit/tests

They build the kit from the real sources, with a stand-in for the package and the installer. What
the scripts of the kit do is tested in Test-DocGenKit.ps1, on Windows, with the installed product.
"""

from __future__ import annotations

import hashlib
import re
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import build_kit

KIT = Path(__file__).resolve().parents[1]

COMMIT = "0123456789abcdef0123456789abcdef01234567"


class BuildKitTest(unittest.TestCase):
    def setUp(self) -> None:
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.work = Path(folder.name)
        self.image = self.work / "DocGen"
        self.describe_build(f"version=0.1.0\ncommit={COMMIT}\nbuilt-at=2026-12-29T15:00:00Z\n")
        self.installer = self.work / "DocGen-0.1.0.msi"
        self.installer.write_bytes(b"installer")

    def describe_build(self, text: str) -> None:
        file = self.image / "app" / "docgen-build.properties"
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(text, encoding="utf-8")

    def build(self) -> Path:
        return build_kit.build(self.image, self.installer, self.work / "kit")

    def test_has_what_the_first_page_promises(self) -> None:
        kit = self.build()

        for name in (
            "DocGen.cmd",
            "LICENSE",
            "NOTICE",
            "installer/DocGen-0.1.0.msi",
            "windows/Start-DocGen.ps1",
            "examples/sample-project/horta.py",
            "documentation/primeiros-passos.md",
            "documentation/0.1.0.md",
            "documentation/0.1.0.pt-BR.md",
        ):
            self.assertTrue((kit / name).is_file(), name)
        first = (kit / "README-FIRST.md").read_text("utf-8")
        self.assertIn("DocGen 0.1.0, commit `0123456789ab`, gerado em 2026-12-29T15:00:00Z", first)
        self.assertIn(r"installer\DocGen-0.1.0.msi", first)
        self.assertNotRegex(first, r"@[A-Z_]+@")

    def test_every_file_has_its_checksum(self) -> None:
        kit = self.build()

        lines = (kit / "checksums" / "SHA256SUMS").read_text("utf-8").splitlines()
        listed = {name: digest for digest, name in (line.split("  ", 1) for line in lines)}
        found = {
            file.relative_to(kit).as_posix(): hashlib.sha256(file.read_bytes()).hexdigest()
            for file in kit.rglob("*")
            if file.is_file() and file.name != "SHA256SUMS"
        }
        self.assertEqual(listed, found)

    def test_scripts_are_written_as_windows_reads_them(self) -> None:
        kit = self.build()

        scripts = sorted((kit / "windows").glob("*.ps1"))
        self.assertGreater(len(scripts), 5)
        for script in scripts:
            content = script.read_bytes()
            self.assertTrue(content.startswith(build_kit.BOM), script.name)
            self.assertEqual(content.count(b"\n"), content.count(b"\r\n"), script.name)
        command = (kit / "DocGen.cmd").read_bytes()
        self.assertTrue(command.isascii())
        self.assertEqual(command.count(b"\n"), command.count(b"\r\n"))

    def test_no_source_holds_the_mark_that_the_kit_needs(self) -> None:
        for script in KIT.rglob("*.ps1"):
            self.assertNotIn(build_kit.BOM, script.read_bytes(), script.name)

    def test_scripts_that_run_from_the_repository_need_no_mark(self) -> None:
        scripts = sorted((KIT / "tests").glob("*.ps1"))
        self.assertEqual(len(scripts), 2)
        for script in scripts:
            self.assertTrue(script.read_bytes().isascii(), script.name)

    def test_the_example_is_the_one_of_the_repository(self) -> None:
        cache = KIT / "sample-project" / "packages" / "__pycache__"
        cache.mkdir(exist_ok=True)
        self.addCleanup(cache.rmdir)
        self.addCleanup((cache / "x.pyc").unlink)
        (cache / "x.pyc").write_bytes(b"x")

        kit = self.build()

        listed = subprocess.run(
            ["git", "ls-files", "--cached", "--others", "--exclude-standard", "-z", "."],  # noqa: S607
            cwd=KIT / "sample-project",
            capture_output=True,
            check=True,
        ).stdout.decode("utf-8")
        copied = kit / "examples" / "sample-project"
        self.assertEqual(
            sorted(
                file.relative_to(copied).as_posix() for file in copied.rglob("*") if file.is_file()
            ),
            sorted(name for name in listed.split("\0") if name),
        )

    def test_says_when_the_commit_is_not_known(self) -> None:
        self.describe_build("version=0.1.0\nbuilt-at=2026-12-29T15:00:00Z\n")

        kit = self.build()

        self.assertIn("commit `desconhecido`", (kit / "README-FIRST.md").read_text("utf-8"))

    def test_stops_without_what_it_needs(self) -> None:
        self.build()
        with self.assertRaisesRegex(build_kit.KitError, "already exists"):
            self.build()
        with self.assertRaisesRegex(build_kit.KitError, "no installer"):
            build_kit.build(self.image, self.work / "other.msi", self.work / "kit-2")
        self.describe_build("version=0.1.0\n")
        with self.assertRaisesRegex(build_kit.KitError, "built-at"):
            build_kit.build(self.image, self.installer, self.work / "kit-3")
        self.describe_build("version=9.9.9\nbuilt-at=2026-12-29T15:00:00Z\n")
        with self.assertRaisesRegex(build_kit.KitError, "no notes"):
            build_kit.build(self.image, self.installer, self.work / "kit-5")
        with self.assertRaisesRegex(build_kit.KitError, "which build it is"):
            build_kit.build(self.work / "nothing", self.installer, self.work / "kit-4")


class LinksTest(unittest.TestCase):
    def test_a_page_outside_the_kit_becomes_a_link_to_github(self) -> None:
        text = (
            "[CLI](../cli/README.md#6-uma-instância) [pasta](../adr) [guia](instalacao.md#2-x) "
            "[aqui](#fim) [Ollama](https://ollama.com)"
        )

        self.assertEqual(
            build_kit.with_working_links(text, "docs/usuario/instalacao.md", "abc"),
            f"[CLI]({build_kit.REPOSITORY}/blob/abc/docs/cli/README.md#6-uma-instância) "
            f"[pasta]({build_kit.REPOSITORY}/tree/abc/docs/adr) [guia](instalacao.md#2-x) "
            "[aqui](#fim) [Ollama](https://ollama.com)",
        )

    def test_guides_and_notes_are_in_one_folder(self) -> None:
        self.assertEqual(
            build_kit.with_working_links(
                "[a](../usuario/instalacao.md#7-atualizar) [b](0.1.0.pt-BR.md) [c](../../LICENSE)",
                "docs/releases/0.1.0.md",
                "abc",
            ),
            "[a](instalacao.md#7-atualizar) [b](0.1.0.pt-BR.md) "
            f"[c]({build_kit.REPOSITORY}/blob/abc/LICENSE)",
        )

    def test_a_link_to_nothing_stops_the_build(self) -> None:
        with self.assertRaisesRegex(build_kit.KitError, "nada.md"):
            build_kit.with_working_links("[x](nada.md)", "docs/usuario/instalacao.md", "abc")


class SampleProjectTest(unittest.TestCase):
    """The example keeps what the demonstration and the guides say about it."""

    SAMPLE = KIT / "sample-project"

    def run_sample(self, *arguments: str) -> subprocess.CompletedProcess[str]:
        return subprocess.run(  # noqa: S603
            [sys.executable, "-B", *arguments],
            cwd=self.SAMPLE,
            capture_output=True,
            text=True,
            encoding="utf-8",
            env={"PYTHONUTF8": "1"},
            check=False,
        )

    def test_its_own_tests_pass(self) -> None:
        result = self.run_sample("run_tests.py")

        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertRegex(result.stderr, r"Ran 1\d tests")

    def test_the_planted_defect_is_still_there(self) -> None:
        at_the_limit = self.run_sample("horta.py", "hoje", "--data", "2026-03-10", "--chuva", "5")
        above = self.run_sample("horta.py", "hoje", "--data", "2026-03-10", "--chuva", "5.1")

        self.assertIn("Total: 17 L", at_the_limit.stdout)
        self.assertIn("Nenhum canteiro precisa de água.", above.stdout)

    def test_has_requests_ready_to_copy(self) -> None:
        requests = (self.SAMPLE / "docs" / "pedidos.md").read_text("utf-8")

        self.assertEqual(len(re.findall(r"^> \S", requests, re.MULTILINE)) >= 3, True)
        self.assertIn("RF-03", requests)


if __name__ == "__main__":
    unittest.main()
