"""Tests for security_report.py. Run: python3 -m unittest discover -s infrastructure/security/tests"""

import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import security_report as sr  # noqa: E402

OSV = {
    "results": [
        {
            "source": {"path": "/github/workspace/pom.xml", "type": "lockfile"},
            "packages": [
                {
                    "package": {"name": "org.yaml:snakeyaml", "version": "1.0", "ecosystem": "Maven"},
                    "vulnerabilities": [
                        {
                            "id": "GHSA-aaaa-bbbb-cccc",
                            "aliases": ["CVE-2099-0001"],
                            "summary": "Remote code execution | via @someone",
                            "affected": [
                                {
                                    "package": {"name": "org.yaml:snakeyaml"},
                                    "ranges": [{"events": [{"introduced": "0"}, {"fixed": "2.0"}]}],
                                }
                            ],
                        }
                    ],
                    "groups": [{"ids": ["GHSA-aaaa-bbbb-cccc"], "max_severity": "9.8"}],
                },
                {
                    "package": {"name": "org.slf4j:slf4j-api", "version": "2.0.20", "ecosystem": "Maven"},
                    "vulnerabilities": [],
                    "groups": [],
                },
            ],
        }
    ]
}

SARIF = {
    "runs": [
        {
            "tool": {
                "driver": {
                    "rules": [
                        {"id": "java/path-injection", "properties": {"security-severity": "7.5"}},
                        {"id": "java/unused", "defaultConfiguration": {"level": "note"}},
                    ]
                }
            },
            "results": [
                {
                    "ruleId": "java/path-injection",
                    "message": {"text": "Path depends on [user input](1)."},
                    "locations": [
                        {
                            "physicalLocation": {
                                "artifactLocation": {"uri": "src/Main.java"},
                                "region": {"startLine": 42},
                            }
                        }
                    ],
                },
                {"ruleId": "java/unused", "message": {"text": "unused"}, "locations": []},
            ],
        }
    ]
}

GITLEAKS = [
    {
        "RuleID": "generic-api-key",
        "Description": "Generic API Key",
        "File": "config.yml",
        "StartLine": 3,
        "Commit": "0123456789abcdef",
        "Secret": "REDACTED",
        "Match": "api_key: REDACTED",
    }
]


class ParsersTest(unittest.TestCase):
    def test_osv_findings_carry_severity_fix_and_package_count(self):
        findings, packages = sr.parse_osv(OSV)
        self.assertEqual(packages, 2)
        self.assertEqual(len(findings), 1)
        finding = findings[0]
        self.assertEqual(finding.severity, "critical")
        self.assertEqual(finding.location, "org.yaml:snakeyaml@1.0")
        self.assertIn("corrigido em 2.0", finding.detail)

    def test_osv_falls_back_to_database_severity(self):
        data = json.loads(json.dumps(OSV))
        package = data["results"][0]["packages"][0]
        package["groups"][0]["max_severity"] = ""
        package["vulnerabilities"][0]["database_specific"] = {"severity": "MODERATE"}
        findings, _ = sr.parse_osv(data)
        self.assertEqual(findings[0].severity, "medium")

    def test_sarif_uses_security_severity_then_level(self):
        findings = sr.parse_sarif(SARIF)
        by_rule = {f.title: f for f in findings}
        self.assertEqual(by_rule["java/path-injection"].severity, "high")
        self.assertEqual(by_rule["java/path-injection"].location, "src/Main.java:42")
        self.assertEqual(by_rule["java/unused"].severity, "low")

    def test_gitleaks_never_includes_the_secret(self):
        findings = sr.parse_gitleaks(GITLEAKS)
        self.assertEqual(findings[0].severity, "critical")
        text = repr(findings)
        self.assertNotIn("api_key:", text)
        self.assertIn("config.yml:3", findings[0].location)

    def test_severity_buckets(self):
        self.assertEqual(sr.severity_from_score(9.0), "critical")
        self.assertEqual(sr.severity_from_score(7.0), "high")
        self.assertEqual(sr.severity_from_score(4.0), "medium")
        self.assertEqual(sr.severity_from_score(0.1), "low")
        self.assertEqual(sr.severity_from_score(None), "unknown")


class MarkdownTest(unittest.TestCase):
    def test_untrusted_text_cannot_inject_markdown_or_mentions(self):
        escaped = sr.md("a | b [x](http://evil) @user <img> `c`\nnew line")
        self.assertNotIn("\n", escaped)
        self.assertIn("\\|", escaped)
        self.assertIn("\\[x\\]", escaped)
        self.assertIn("@\u200buser", escaped)
        self.assertIn("\\<img\\>", escaped)

    def test_long_text_is_truncated(self):
        self.assertLessEqual(len(sr.md("x" * 500)), sr.MAX_TEXT)

    def test_fingerprint_ignores_order_and_changes_with_findings(self):
        findings, _ = sr.parse_osv(OSV)
        code = sr.parse_sarif(SARIF)
        both = findings + code
        self.assertEqual(sr.fingerprint(both, True), sr.fingerprint(code + findings, True))
        self.assertNotEqual(sr.fingerprint(findings, True), sr.fingerprint(both, True))
        self.assertNotEqual(sr.fingerprint(findings), sr.fingerprint(both))

    def test_public_fingerprint_depends_only_on_counts(self):
        # The advisory and package names are guessable: their hash must not be public.
        dep = sr.parse_osv(OSV)[0][0]
        other = sr.Finding("dependency", dep.severity, "GHSA-other", "x:y", "", "other-key")
        self.assertEqual(sr.fingerprint([dep]), sr.fingerprint([other]))
        self.assertNotEqual(sr.fingerprint([dep], True), sr.fingerprint([other], True))


class MainTest(unittest.TestCase):
    def run_main(self, details=False, **inputs):
        tmp = Path(tempfile.mkdtemp())
        args = ["--markdown", str(tmp / "r.md"), "--summary", str(tmp / "s.json")]
        if details:
            args.append("--details")
        for name, content in inputs.items():
            path = tmp / f"{name}.json"
            if content is not None:
                path.write_text(json.dumps(content), encoding="utf-8")
            flag = "--sarif" if name.startswith("sarif") else f"--{name}"
            args += [flag, str(path)]
        self.assertEqual(sr.main(args), 0)
        return (tmp / "r.md").read_text(encoding="utf-8"), json.loads((tmp / "s.json").read_text())

    def test_full_report_counts_and_blocks_on_critical_and_secrets(self):
        report, summary = self.run_main(osv=OSV, sarif_java=SARIF, gitleaks=GITLEAKS)
        self.assertEqual(summary["total"], 4)
        self.assertEqual(summary["blocking"], 3)  # critical dep, high code, secret
        self.assertFalse(summary["scanner_failed"])
        self.assertIn("| Dependências | 1 | 0 | 0 | 0 | 0 |", report)
        self.assertIn("<!-- fingerprint:", report)
        self.assertNotIn("@someone", report)

    def test_public_report_names_no_package_rule_file_or_advisory(self):
        report, summary = self.run_main(osv=OSV, sarif_java=SARIF, gitleaks=GITLEAKS)
        published = report + json.dumps(summary)
        for detail in (
            "snakeyaml", "GHSA-aaaa", "CVE-2099", "Remote code execution",
            "path-injection", "Main.java", "generic-api-key", "config.yml", "0123456789",
        ):
            self.assertNotIn(detail, published)
        self.assertIn("aba *Security*", report)

    def test_details_mode_lists_each_finding_escaped(self):
        report, _ = self.run_main(details=True, osv=OSV, sarif_java=SARIF, gitleaks=GITLEAKS)
        self.assertIn("GHSA-aaaa-bbbb-cccc", report)
        self.assertIn("src/Main.java:42", report)
        self.assertNotIn("@someone", report)

    def test_clean_run_has_no_findings(self):
        report, summary = self.run_main(
            details=True,
            osv={"results": [{"packages": [OSV["results"][0]["packages"][1]]}]},
            sarif_java={"runs": []},
            gitleaks=[],
        )
        self.assertEqual(summary["total"], 0)
        self.assertEqual(summary["blocking"], 0)
        self.assertIn("Nenhum achado.", report)

    def test_missing_scanner_output_is_a_failure_not_a_clean_result(self):
        _, summary = self.run_main(osv=None, sarif_java={"runs": []}, gitleaks=[])
        self.assertTrue(summary["scanner_failed"])

    def test_zero_packages_scanned_is_a_failure(self):
        _, summary = self.run_main(osv={"results": []}, sarif_java={"runs": []}, gitleaks=[])
        self.assertTrue(summary["scanner_failed"])


if __name__ == "__main__":
    unittest.main()
