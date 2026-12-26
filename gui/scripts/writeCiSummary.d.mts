export interface CiFileCounts {
  total: number;
  passed: number;
  failed: number;
  skipped: number;
  unreported: number;
}

export interface CiSuiteCounts {
  total: number;
  passed: number;
  failed: number;
  skipped: number;
}

export interface CiTestCounts {
  total: number;
  passed: number;
  failed: number;
  skipped: number;
}

export interface SanitizedCiSummaryResult {
  markdown: string;
  hasResultsErrors: boolean;
  files: CiFileCounts | null;
  suites: CiSuiteCounts | null;
  tests: CiTestCounts | null;
  coverageAvailable: boolean;
  warnings: string[];
}

export function generateSanitizedCiSummary(
  resultsJsonPath: string | null | undefined,
  coverageSummaryPath: string | null | undefined,
): SanitizedCiSummaryResult;

export function buildSanitizedCiSummary(
  resultsJsonPath: string | null | undefined,
  coverageSummaryPath: string | null | undefined,
): string;
