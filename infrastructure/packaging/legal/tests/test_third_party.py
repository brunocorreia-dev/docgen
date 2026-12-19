"""Tests for third_party.py.

Run: python3 -m unittest discover -s infrastructure/packaging/legal/tests

They cover the rules that decide what the notices say. The whole script runs in package.sh on
every installer build, against the real jars and the real engine.
"""

from __future__ import annotations

import email.message
import json
import os
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path, PurePosixPath
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import third_party as tp


def sbom_entry(licenses: list[dict[str, Any]], **extra: Any) -> dict[str, Any]:
    return {"group": "org.example", "name": "lib", "version": "1.0", "licenses": licenses, **extra}


class LicenseTest(unittest.TestCase):
    def test_ids_are_the_licenses_and_exceptions_of_an_expression(self) -> None:
        self.assertEqual(
            tp.ids("(EPL-2.0 OR GPL-2.0-only WITH Classpath-exception-2.0) AND MIT"),
            {"EPL-2.0", "GPL-2.0-only", "Classpath-exception-2.0", "MIT"},
        )

    def test_sbom_license_takes_the_spdx_id(self) -> None:
        self.assertEqual(tp.sbom_license(sbom_entry([{"license": {"id": "MIT"}}])), "MIT")

    def test_sbom_license_maps_a_known_name(self) -> None:
        entry = sbom_entry([{"license": {"name": "GPL-2.0-with-classpath-exception"}}])
        self.assertEqual(tp.sbom_license(entry), "GPL-2.0-only WITH Classpath-exception-2.0")

    def test_sbom_license_keeps_an_expression(self) -> None:
        entry = sbom_entry([{"expression": "Apache-2.0 OR MIT"}])
        self.assertEqual(tp.sbom_license(entry), "Apache-2.0 OR MIT")

    def test_several_licenses_are_a_choice(self) -> None:
        entry = sbom_entry(
            [
                {"license": {"id": "EPL-2.0"}},
                {"license": {"name": "GPL-2.0-with-classpath-exception"}},
            ]
        )
        self.assertEqual(
            tp.sbom_license(entry), "EPL-2.0 OR (GPL-2.0-only WITH Classpath-exception-2.0)"
        )

    def test_an_unknown_or_missing_license_stops_the_build(self) -> None:
        for licenses in ([{"license": {"name": "Some License"}}], []):
            with self.subTest(licenses=licenses), self.assertRaises(tp.LegalError):
                tp.sbom_license(sbom_entry(licenses))

    def test_mit_and_bsd_need_the_components_own_notice(self) -> None:
        self.assertTrue(tp.needs_copyright_file("MIT"))
        self.assertTrue(tp.needs_copyright_file("BSD-3-Clause OR MIT"))
        self.assertFalse(tp.needs_copyright_file("Apache-2.0"))
        # A choice that includes a license with a generic text needs no component file.
        self.assertFalse(tp.needs_copyright_file("MIT OR Apache-2.0"))

    def test_every_license_text_is_present(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            copied = tp.copy_license_texts(
                ["GPL-2.0-or-later WITH Bootloader-exception AND Apache-2.0"], out
            )
            # The exception's text is in PyInstaller's own COPYING.txt.
            self.assertEqual(copied, ["Apache-2.0", "GPL-2.0-or-later"])
            self.assertTrue((out / "licenses/Apache-2.0.txt").is_file())
            with self.assertRaises(tp.LegalError):
                tp.copy_license_texts(["No-Such-License-1.0"], out)


class JavaTest(unittest.TestCase):
    def test_jar_file_name_carries_the_classifier(self) -> None:
        entry = sbom_entry(
            [], purl="pkg:maven/org.openjfx/javafx-base@21?classifier=linux&type=jar"
        )
        entry.update(name="javafx-base", version="21")
        self.assertEqual(tp.jar_file_name(entry), "javafx-base-21-linux.jar")
        self.assertEqual(tp.jar_file_name(sbom_entry([])), "lib-1.0.jar")

    def test_legal_entries_are_license_files_at_the_root_and_in_meta_inf(self) -> None:
        accepted = [
            "LICENSE",
            "NOTICE.txt",
            "META-INF/LICENSE.md",
            "META-INF/NOTICE",
            "META-INF/licenses/LICENSE-EPL-2.0.txt",
            "licenses/LICENSE-BSD.txt",
            "about.html",
            "META-INF/THIRD-PARTY.txt",
        ]
        refused = [
            "org/example/License.class",
            "META-INF/MANIFEST.MF",
            "META-INF/maven/org.example/lib/LICENSE",
            "a/b/licenses/LICENSE",
            "licensed-feature.properties",
        ]
        for name in accepted:
            with self.subTest(name=name):
                self.assertTrue(tp.is_legal_entry(PurePosixPath(name)))
        for name in refused:
            with self.subTest(name=name):
                self.assertFalse(tp.is_legal_entry(PurePosixPath(name)))

    def test_source_links_open_the_repository(self) -> None:
        # Links as POMs give them (docgen-desktop's runtime SBOM, December 2026).
        cases = {
            "https://github.com/qos-ch/logback/logback-classic": "https://github.com/qos-ch/logback",
            "https://github.com/oshi/oshi.git/oshi-common": "https://github.com/oshi/oshi",
            "scm:git:git@github.com:lemire/javaewah.git": "https://github.com/lemire/javaewah",
            "http://github.com/FasterXML/jackson-core": "https://github.com/FasterXML/jackson-core",
            "https://github.com/jboss-logging/jboss-logging/tree/main/": (
                "https://github.com/jboss-logging/jboss-logging"
            ),
            "https://github.com/eclipse-ee4j/jaxb-ri.git/jaxb-runtime-parent/jaxb-runtime": (
                "https://github.com/eclipse-ee4j/jaxb-ri"
            ),
            "scm:git:ssh://git@github.com/owner/repo.git": "https://github.com/owner/repo",
            # Other hosts have no rule that finds the repository: kept as given.
            "https://gitbox.apache.org/repos/asf/commons-logging": (
                "https://gitbox.apache.org/repos/asf/commons-logging"
            ),
            "https://codeberg.org/snakeyaml/snakeyaml/src": (
                "https://codeberg.org/snakeyaml/snakeyaml/src"
            ),
        }
        for given, expected in cases.items():
            with self.subTest(given=given):
                self.assertEqual(tp.source_url(given), expected)

    def test_source_prefers_the_scm_link_then_the_website(self) -> None:
        both = sbom_entry(
            [],
            externalReferences=[
                {"type": "website", "url": "https://example.org"},
                {"type": "vcs", "url": "https://github.com/example/lib/lib-core"},
            ],
        )
        self.assertEqual(tp.source_of(both), "https://github.com/example/lib")
        website = sbom_entry([], externalReferences=[{"type": "website", "url": "https://x.org"}])
        self.assertEqual(tp.source_of(website), "https://x.org")
        self.assertEqual(tp.source_of(sbom_entry([])), "")

    def test_a_repaired_source_wins_over_the_pom(self) -> None:
        entry = {
            "group": "org.eclipse.jgit",
            "name": "org.eclipse.jgit",
            "externalReferences": [
                {
                    "type": "vcs",
                    "url": "https://eclipse.gerrithub.io/admin/repos/eclipse-jgit/jgit/org.eclipse.jgit",
                }
            ],
        }
        self.assertEqual(
            tp.source_of(entry), "https://eclipse.gerrithub.io/admin/repos/eclipse-jgit/jgit"
        )


class JavaComponentsTest(unittest.TestCase):
    """The desktop and the CLI share one jar folder in the package (D-43), with one SBOM each."""

    @staticmethod
    def write_sbom(path: Path, *components: dict[str, Any]) -> Path:
        path.write_text(json.dumps({"components": list(components)}), encoding="utf-8")
        return path

    @staticmethod
    def write_jar(path: Path, *entries: str) -> None:
        with zipfile.ZipFile(path, "w") as archive:
            archive.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n")
            for entry in entries:
                archive.writestr(entry, f"text of {entry}")

    def test_several_sboms_merge_and_the_first_entry_of_a_jar_wins(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            shared = sbom_entry([{"license": {"id": "Apache-2.0"}}])
            desktop = self.write_sbom(root / "desktop.json", shared)
            cli = self.write_sbom(
                root / "cli.json",
                {**shared, "licenses": [{"license": {"id": "MIT"}}]},
                sbom_entry(
                    [{"license": {"id": "Apache-2.0"}}], group="info.picocli", name="picocli"
                ),
            )
            by_file = tp.sbom_components([desktop, cli])
            self.assertEqual(sorted(by_file), ["lib-1.0.jar", "picocli-1.0.jar"])
            self.assertEqual(tp.sbom_license(by_file["lib-1.0.jar"]), "Apache-2.0")

    def test_lists_third_party_jars_and_skips_docgens_own(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            lib = root / "lib"
            lib.mkdir()
            for own in ("docgen-desktop.jar", "docgen-cli.jar", "docgen-backend-1.0.jar"):
                self.write_jar(lib / own)
            self.write_jar(lib / "picocli-1.0.jar")
            self.write_jar(lib / "lib-1.0.jar", "META-INF/LICENSE")
            desktop = self.write_sbom(
                root / "desktop.json",
                sbom_entry([{"license": {"id": "Apache-2.0"}}]),
                sbom_entry([], group="io.github.brunocorreiadev", name="docgen-backend"),
            )
            cli = self.write_sbom(
                root / "cli.json",
                sbom_entry(
                    [{"license": {"id": "Apache-2.0"}}], group="info.picocli", name="picocli"
                ),
            )
            out = root / "legal"
            components = tp.java_components([desktop, cli], [lib], "io.github.brunocorreiadev", out)
            self.assertEqual([c.name for c in components], ["lib", "picocli"])
            self.assertEqual(components[0].files, ["java/lib-1.0/META-INF/LICENSE"])

    def test_a_jar_in_no_sbom_stops_the_build(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            lib = root / "lib"
            lib.mkdir()
            self.write_jar(lib / "picocli-1.0.jar")
            desktop = self.write_sbom(root / "desktop.json")
            with self.assertRaisesRegex(tp.LegalError, "picocli-1.0.jar .* none of the SBOMs"):
                tp.java_components([desktop], [lib], "io.github.brunocorreiadev", root / "legal")


class KeepTest(unittest.TestCase):
    def test_writes_the_file_and_lists_it(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            component = tp.Component("org.example", "lib", "1.0", "MIT")
            tp.keep(component, out, "java/lib-1.0/META-INF/LICENSE", b"MIT text")
            self.assertEqual((out / "java/lib-1.0/META-INF/LICENSE").read_bytes(), b"MIT text")
            self.assertEqual(component.files, ["java/lib-1.0/META-INF/LICENSE"])

    def test_never_overwrites_another_license_file(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            component = tp.Component("org.example", "lib", "1.0", "MIT")
            tp.keep(component, out, "java/lib-1.0/LICENSE", b"from the jar")
            with self.assertRaises(tp.LegalError):
                tp.keep(component, out, "java/lib-1.0/LICENSE", b"vendored copy")
            self.assertEqual((out / "java/lib-1.0/LICENSE").read_bytes(), b"from the jar")


class PythonTest(unittest.TestCase):
    def test_toc_sources_skip_entries_without_a_file(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            build = Path(directory)
            # The three tables of contents, in the shapes PyInstaller 6 writes them.
            (build / "PYZ-00.toc").write_text(
                "('/b/PYZ-00.pyz', [('anyio', '/sp/anyio/__init__.py', 'PYMODULE'), "
                "('opentelemetry', '-', 'PYMODULE')])",
                encoding="utf-8",
            )
            (build / "PKG-00.toc").write_text(
                "('/b/PKG-00.pkg', {'cipher': None}, [('entry', '/repo/entry.py', 'PYSOURCE'), "
                "('pyi-python-flag', '', 'OPTION'), ('u', None, 'OPTION')], 'x', True, False)",
                encoding="utf-8",
            )
            (build / "COLLECT-00.toc").write_text(
                "([('libgcc_s.so.1', '/lib/libgcc_s.so.1', 'BINARY')],)", encoding="utf-8"
            )
            self.assertEqual(
                tp.toc_sources(build),
                [Path("/sp/anyio/__init__.py"), Path("/repo/entry.py"), Path("/lib/libgcc_s.so.1")],
            )

    def test_a_table_of_contents_in_another_shape_stops_the_build(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            build = Path(directory)
            for name in ("PYZ-00.toc", "PKG-00.toc", "COLLECT-00.toc"):
                (build / name).write_text("('only', 'strings')", encoding="utf-8")
            with self.assertRaises(tp.LegalError):
                tp.toc_sources(build)

    def test_source_label_follows_pep_753(self) -> None:
        metadata = email.message.Message()
        metadata["Home-page"] = "https://example.org"
        metadata["Project-URL"] = "Code of Conduct, https://example.org/conduct"
        metadata["Project-URL"] = "Documentation, https://docs.example.org"
        self.assertEqual(tp.python_source(metadata), "https://example.org")
        metadata["Project-URL"] = "Source Code, https://github.com/example/lib"
        self.assertEqual(tp.python_source(metadata), "https://github.com/example/lib")

    def test_under_compares_whole_path_segments(self) -> None:
        sep = os.sep
        root = f"{sep}opt{sep}python"
        self.assertTrue(tp.under(root, root))
        self.assertTrue(tp.under(f"{root}{sep}lib{sep}x.py", root))
        self.assertFalse(tp.under(f"{root}3{sep}lib{sep}x.py", root))


if __name__ == "__main__":
    unittest.main()
