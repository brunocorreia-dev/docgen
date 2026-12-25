export interface BundleAuditViolation {
  file: string;
  ruleId: string;
  category: 'structure' | 'sourcemap' | 'dev-only' | 'demo-data' | 'credential' | 'isolation';
  count: number;
}

export interface BundleAuditReport {
  ok: boolean;
  distDir: string;
  filesScanned: number;
  jsChunks: number;
  violations: BundleAuditViolation[];
}

export interface BundleAuditOptions {
  forbiddenLiterals?: readonly string[];
}

export function auditProductionBundle(
  distDir: string,
  options?: BundleAuditOptions,
): BundleAuditReport;
