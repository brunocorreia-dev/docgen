// @vitest-environment node
import { describe, expect, it } from 'vitest';
import { formatNpmAuditMarkdown, parseNpmAuditJson } from './runNpmAudit.mjs';

describe('runNpmAudit (P1-01 dependency security audit parser and formatter)', () => {
  it('parses a clean 0-vulnerability npm audit JSON payload', () => {
    const res = parseNpmAuditJson(
      JSON.stringify({
        metadata: {
          vulnerabilities: { info: 0, low: 0, moderate: 0, high: 0, critical: 0, total: 0 },
          dependencies: { prod: 42, dev: 292, total: 334 },
        },
      }),
      0,
    );

    expect(res.ok).toBe(true);
    if (res.ok) {
      expect(res.blocking).toBe(0);
      expect(res.counts.total).toBe(0);
      expect(res.dependencies.prod).toBe(42);
    }
  });

  it('counts high and critical vulnerabilities as blocking while reporting all severities', () => {
    const res = parseNpmAuditJson(
      JSON.stringify({
        metadata: {
          vulnerabilities: { info: 0, low: 1, moderate: 5, high: 3, critical: 2, total: 11 },
          dependencies: { prod: 42, dev: 408, total: 450 },
        },
      }),
      1,
    );

    expect(res.ok).toBe(true);
    if (res.ok) {
      expect(res.blocking).toBe(5);
      expect(res.counts).toEqual({ info: 0, low: 1, moderate: 5, high: 3, critical: 2, total: 11 });
    }
  });

  it('never classifies registry outages, empty output, or malformed JSON as zero vulnerabilities', () => {
    const registryDown = parseNpmAuditJson(
      JSON.stringify({
        error: { code: 'ENOTFOUND', summary: 'request to registry failed' },
      }),
      1,
    );
    expect(registryDown.ok).toBe(false);
    if (!registryDown.ok) {
      expect(registryDown.reason).toBe('AUDIT_SERVICE_UNAVAILABLE');
    }

    const empty = parseNpmAuditJson('', 1);
    expect(empty.ok).toBe(false);

    const malformed = parseNpmAuditJson('{not-json', 1);
    expect(malformed.ok).toBe(false);

    const missingMeta = parseNpmAuditJson(JSON.stringify({ vulnerabilities: {} }), 0);
    expect(missingMeta.ok).toBe(false);
  });

  it('formats a readable counts-only markdown table distinguishing production and all scopes', () => {
    const prod = parseNpmAuditJson(
      JSON.stringify({
        metadata: { vulnerabilities: { info: 0, low: 0, moderate: 0, high: 0, critical: 0, total: 0 } },
      }),
      0,
    );
    const all = parseNpmAuditJson(
      JSON.stringify({
        metadata: { vulnerabilities: { info: 0, low: 0, moderate: 1, high: 0, critical: 0, total: 1 } },
      }),
      1,
    );

    const md = formatNpmAuditMarkdown(all, prod);
    expect(md).toContain('Production (`--omit=dev`)');
    expect(md).toContain('All (`prod + dev`)');
    expect(md).toContain('| 0 | 0 | 0 | 0 | 0 | 0 | PASS |');
    expect(md).toContain('| 0 | 0 | 1 | 0 | 0 | 1 | PASS |');
  });
});
