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

export type NpmLaunchSpecResult =
  | {
      ok: true;
      command: string;
      args: string[];
    }
  | {
      ok: false;
      reason: string;
      message: string;
    };

export interface ResolveNpmLaunchOptions {
  platform?: NodeJS.Platform;
  execPath?: string;
  env?: NodeJS.ProcessEnv;
  isFileSync?: (filePath: string) => boolean;
}

export interface SpawnResultLike {
  error?: (Error & { code?: string }) | undefined;
  status: number | null;
  signal: NodeJS.Signals | null;
  stdout?: string | null;
  stderr?: string | null;
}

export interface InvokeNpmAuditOptions extends ResolveNpmLaunchOptions {
  timeoutMs?: number;
  resolveSpec?: (extraArgs: string[]) => NpmLaunchSpecResult;
  spawnSyncImpl?: (command: string, args: string[], opts: Record<string, unknown>) => SpawnResultLike;
}

export interface NpmAuditPolicyDecision {
  exitCode: 0 | 1 | 2;
  status: 'PASS' | 'BLOCKED' | 'ERROR';
  message: string;
}

export function resolveNpmLaunchSpec(
  extraArgs?: string[],
  options?: ResolveNpmLaunchOptions,
): NpmLaunchSpecResult;
export function parseNpmAuditJson(rawStdout: string, exitStatus: number | null): NpmAuditParseResult;
export function formatNpmAuditMarkdown(
  allResult: NpmAuditParseResult,
  prodResult: NpmAuditParseResult,
): string;
export function evaluateNpmAuditPolicy(
  allResult: NpmAuditParseResult,
  prodResult: NpmAuditParseResult,
): NpmAuditPolicyDecision;
export function invokeNpmAudit(
  extraArgs?: string[],
  options?: InvokeNpmAuditOptions,
): NpmAuditParseResult;
