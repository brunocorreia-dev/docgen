export interface BundleAuditViolation {
  file: string;
  ruleId: string;
  category:
    | 'structure'
    | 'sourcemap'
    | 'dev-only'
    | 'demo-data'
    | 'credential'
    | 'isolation'
    | 'unsupported'
    | 'read-error';
  count: number;
}

export interface BundleAuditReport {
  ok: boolean;
  distDir: string;
  filesDiscovered: number;
  filesScanned: number;
  textFilesScanned: number;
  binaryFilesClassified: number;
  filesRejected: number;
  filesSkipped: number;
  unreadableFiles: number;
  jsChunks: number;
  violations: BundleAuditViolation[];
}

export interface BundleAuditOptions {
  forbiddenLiterals?: readonly string[];
  readFileImpl?: (filePath: string) => Buffer | string;
}

export function auditProductionBundle(
  distDir: string,
  options?: BundleAuditOptions,
): BundleAuditReport;
