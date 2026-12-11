#!/usr/bin/env python3
"""Builds the DocGen security report from the scanner outputs of the security workflow.

Inputs (any may be missing; a missing input is reported as a scanner failure):
  --osv       OSV-Scanner JSON (dependency vulnerabilities)
  --sarif     CodeQL SARIF files (static analysis), may be repeated
  --gitleaks  Gitleaks JSON (secrets in the git history)

Outputs:
  --markdown  report for the GitHub issue and the job summary
  --summary   machine-readable counts, fingerprint and gate decision

The repository is public, so by default both outputs carry counts only: no package, rule,
file or advisory. The details stay in the repository's Security tab, which only people with
write access can see, so a vulnerability is not announced before it is fixed. --details adds
them, for a private channel only.

Standard library only, so it runs on any GitHub runner without installing anything.
Every value taken from a scanner is treated as untrusted text: it is escaped before it
goes into Markdown, so a crafted file name or advisory cannot inject links or mentions.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
from dataclasses import dataclass
from pathlib import Path

SEVERITIES = ("critical", "high", "medium", "low", "unknown")
BLOCKING = {"critical", "high"}
MAX_TEXT = 160


@dataclass(frozen=True)
class Finding:
    category: str  # dependency | code | secret
    severity: str
    title: str
    location: str
    detail: str
    key: str  # stable identity used for the fingerprint


def severity_from_score(score: float | None) -> str:
    """CVSS-style score (0-10) to a severity bucket."""
    if score is None:
        return "unknown"
    if score >= 9.0:
        return "critical"
    if score >= 7.0:
        return "high"
    if score >= 4.0:
        return "medium"
    return "low"


def _score(value: object) -> float | None:
    try:
        return float(value)  # type: ignore[arg-type]
    except (TypeError, ValueError):
        return None


def md(text: object, limit: int = MAX_TEXT) -> str:
    """Escapes untrusted text for a single Markdown table cell."""
    value = " ".join(str(text if text is not None else "").split())
    if len(value) > limit:
        value = value[: limit - 1] + "…"
    for char in ("\\", "|", "`", "*", "_", "[", "]", "<", ">", "#"):
        value = value.replace(char, "\\" + char)
    # Break @mentions and #references so the report cannot notify people or link issues.
    return value.replace("@", "@\u200b")


# --- OSV-Scanner -----------------------------------------------------------------------------


def parse_osv(data: dict) -> tuple[list[Finding], int]:
    findings: list[Finding] = []
    packages_seen: set[str] = set()
    for result in data.get("results") or []:
        for entry in result.get("packages") or []:
            package = entry.get("package") or {}
            name = package.get("name", "?")
            version = package.get("version", "?")
            packages_seen.add(f"{package.get('ecosystem', '?')}:{name}@{version}")
            vulns = {v.get("id"): v for v in entry.get("vulnerabilities") or []}
            for group in entry.get("groups") or []:
                ids = sorted(group.get("ids") or [])
                if not ids:
                    continue
                severity = severity_from_score(_score(group.get("max_severity")))
                if severity == "unknown":
                    severity = _database_severity(vulns, ids)
                summary = next((vulns[i].get("summary") for i in ids if vulns.get(i)), "")
                fixed = sorted(
                    {f for i in ids if vulns.get(i) for f in _fixed_versions(vulns[i], name)}
                )
                findings.append(
                    Finding(
                        category="dependency",
                        severity=severity,
                        title=", ".join(ids),
                        location=f"{name}@{version}",
                        detail=(summary or "")
                        + (f" (corrigido em {', '.join(fixed)})" if fixed else " (sem versão corrigida)"),
                        key=f"dep:{name}@{version}:{','.join(ids)}",
                    )
                )
    return findings, len(packages_seen)


def _database_severity(vulns: dict, ids: list[str]) -> str:
    for vuln_id in ids:
        label = str((vulns.get(vuln_id) or {}).get("database_specific", {}).get("severity", ""))
        label = label.lower()
        if label == "moderate":
            return "medium"
        if label in SEVERITIES:
            return label
    return "unknown"


def _fixed_versions(vuln: dict, package_name: str) -> list[str]:
    fixed: list[str] = []
    for affected in vuln.get("affected") or []:
        if (affected.get("package") or {}).get("name") != package_name:
            continue
        for rng in affected.get("ranges") or []:
            for event in rng.get("events") or []:
                if "fixed" in event:
                    fixed.append(str(event["fixed"]))
    return fixed


# --- CodeQL SARIF ----------------------------------------------------------------------------


def parse_sarif(data: dict) -> list[Finding]:
    findings: list[Finding] = []
    for run in data.get("runs") or []:
        rules = {}
        driver = (run.get("tool") or {}).get("driver") or {}
        for rule in driver.get("rules") or []:
            rules[rule.get("id")] = rule
        for result in run.get("results") or []:
            rule_id = result.get("ruleId") or (result.get("rule") or {}).get("id") or "?"
            rule = rules.get(rule_id) or {}
            score = _score((rule.get("properties") or {}).get("security-severity"))
            severity = severity_from_score(score)
            if severity == "unknown":
                severity = {"error": "high", "warning": "medium", "note": "low"}.get(
                    result.get("level") or rule.get("defaultConfiguration", {}).get("level"),
                    "unknown",
                )
            location = _sarif_location(result)
            message = (result.get("message") or {}).get("text", "")
            findings.append(
                Finding(
                    category="code",
                    severity=severity,
                    title=rule_id,
                    location=location,
                    detail=message,
                    key=f"code:{rule_id}:{location}",
                )
            )
    return findings


def _sarif_location(result: dict) -> str:
    for loc in result.get("locations") or []:
        physical = loc.get("physicalLocation") or {}
        uri = (physical.get("artifactLocation") or {}).get("uri", "?")
        line = (physical.get("region") or {}).get("startLine")
        return f"{uri}:{line}" if line else uri
    return "?"


# --- Gitleaks --------------------------------------------------------------------------------


def parse_gitleaks(data: list) -> list[Finding]:
    findings: list[Finding] = []
    for leak in data or []:
        location = f"{leak.get('File', '?')}:{leak.get('StartLine', '?')}"
        commit = str(leak.get("Commit", ""))[:12]
        findings.append(
            Finding(
                category="secret",
                severity="critical",
                title=str(leak.get("RuleID", "?")),
                location=location,
                # Never the secret itself: only what kind it is and where.
                detail=f"{leak.get('Description', '')} (commit {commit})",
                key=f"secret:{leak.get('RuleID')}:{location}:{commit}",
            )
        )
    return findings


# --- Report ----------------------------------------------------------------------------------


def fingerprint(findings: list[Finding], details: bool = False) -> str:
    """Identifies a set of findings, to tell whether a new run found something new.

    With details it hashes the finding keys. Without, it hashes only the counts: the finding
    keys (advisory and package names) are few and guessable, so their hash in a public report
    would reveal which vulnerabilities are present.
    """
    if details:
        material = "\n".join(sorted(f.key for f in findings))
    else:
        material = json.dumps(counts(findings), sort_keys=True)
    return hashlib.sha256(material.encode("utf-8")).hexdigest()


def counts(findings: list[Finding]) -> dict[str, dict[str, int]]:
    table = {c: {s: 0 for s in SEVERITIES} for c in ("dependency", "code", "secret")}
    for f in findings:
        table[f.category][f.severity] += 1
    return table


def render(
    findings: list[Finding],
    scanners: dict[str, str],
    packages_scanned: int | None,
    context: dict[str, str],
    details: bool = False,
) -> str:
    table = counts(findings)
    order = {s: i for i, s in enumerate(SEVERITIES)}
    lines = [
        f"# Relatório de segurança — {context.get('date', '')}",
        "",
        f"Commit `{md(context.get('commit', '')[:12])}` · execução: {context.get('run_url', '')}",
        "",
        "## Resumo",
        "",
        "| Categoria | Crítica | Alta | Média | Baixa | Sem classificação |",
        "|---|---|---|---|---|---|",
    ]
    names = {"dependency": "Dependências", "code": "Código (CodeQL)", "secret": "Segredos"}
    for category, label in names.items():
        row = table[category]
        lines.append(
            f"| {label} | {row['critical']} | {row['high']} | {row['medium']} | {row['low']} "
            f"| {row['unknown']} |"
        )
    lines += ["", "## Scanners", "", "| Scanner | Situação |", "|---|---|"]
    for scanner, status in scanners.items():
        lines.append(f"| {md(scanner)} | {md(status)} |")
    if packages_scanned is not None:
        lines += ["", f"Pacotes analisados pelo OSV-Scanner: {packages_scanned}."]

    if not details:
        lines += [
            "",
            "## Detalhes",
            "",
            "Não são publicados aqui: o repositório é público. Estão na aba *Security* do",
            "repositório, visível só para quem tem acesso de escrita.",
        ]
    for category, label in names.items() if details else ():
        items = sorted(
            (f for f in findings if f.category == category),
            key=lambda f: (order[f.severity], f.location, f.title),
        )
        lines += ["", f"## {label}", ""]
        if not items:
            lines.append("Nenhum achado.")
            continue
        lines += ["| Severidade | Identificação | Local | Detalhe |", "|---|---|---|---|"]
        for f in items:
            lines.append(
                f"| {f.severity} | {md(f.title)} | {md(f.location)} | {md(f.detail)} |"
            )

    lines += [
        "",
        "---",
        "Gerado pelo workflow `security`. Achados de ferramentas precisam de triagem humana:",
        "falsos positivos são registrados e justificados, não ignorados em silêncio.",
        "",
        f"<!-- fingerprint: {fingerprint(findings, details)} -->",
    ]
    return "\n".join(lines) + "\n"


def load_json(path: str | None) -> tuple[object | None, str]:
    if not path:
        return None, "não executado"
    file = Path(path)
    if not file.is_file():
        return None, "falhou: saída ausente"
    try:
        return json.loads(file.read_text(encoding="utf-8")), "ok"
    except (OSError, json.JSONDecodeError) as error:
        return None, f"falhou: saída inválida ({type(error).__name__})"


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--osv")
    parser.add_argument("--sarif", action="append", default=[])
    parser.add_argument("--gitleaks")
    parser.add_argument("--markdown", required=True)
    parser.add_argument("--summary", required=True)
    parser.add_argument("--date", default="")
    parser.add_argument("--commit", default="")
    parser.add_argument("--run-url", default="")
    parser.add_argument(
        "--details",
        action="store_true",
        help="include each finding; only for a private channel, never a public issue",
    )
    args = parser.parse_args(argv)

    findings: list[Finding] = []
    scanners: dict[str, str] = {}
    packages_scanned: int | None = None

    osv, status = load_json(args.osv)
    if isinstance(osv, dict):
        found, packages_scanned = parse_osv(osv)
        findings += found
        if packages_scanned == 0:
            status = "falhou: nenhum pacote analisado"
    scanners["OSV-Scanner (dependências)"] = status

    if not args.sarif:
        scanners["CodeQL"] = "não executado"
    for sarif_path in args.sarif:
        sarif, status = load_json(sarif_path)
        if isinstance(sarif, dict):
            findings += parse_sarif(sarif)
        scanners[f"CodeQL ({Path(sarif_path).stem})"] = status

    leaks, status = load_json(args.gitleaks)
    if isinstance(leaks, list):
        findings += parse_gitleaks(leaks)
    elif leaks is not None:
        status = "falhou: formato inesperado"
    scanners["Gitleaks (segredos)"] = status

    context = {"date": args.date, "commit": args.commit, "run_url": args.run_url}
    Path(args.markdown).write_text(
        render(findings, scanners, packages_scanned, context, args.details), encoding="utf-8"
    )
    scanner_failed = any(not s.startswith("ok") for s in scanners.values())
    blocking = [
        f for f in findings if f.severity in BLOCKING or f.category == "secret"
    ]
    summary = {
        "fingerprint": fingerprint(findings, args.details),
        "counts": counts(findings),
        "total": len(findings),
        "blocking": len(blocking),
        "scanner_failed": scanner_failed,
        "packages_scanned": packages_scanned,
    }
    Path(args.summary).write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main())
