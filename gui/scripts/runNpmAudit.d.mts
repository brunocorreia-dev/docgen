export interface NpmAuditCounts {
  critical: number;
  high: number;
  moderate: number;
  low: number;
  info: number;
  total: number;
}

export type NpmAuditParseResult =
  | {
      ok: true;
      counts: NpmAuditCounts;
      dependencies: { prod: number; dev: number; total: number };
      blocking: number;
    }
  | {
      ok: false;
      reason: string;
      message: string;
    };

export function parseNpmAuditJson(rawStdout: string, exitStatus: number | null): NpmAuditParseResult;
export function formatNpmAuditMarkdown(
  allResult: NpmAuditParseResult,
  prodResult: NpmAuditParseResult,
): string;
