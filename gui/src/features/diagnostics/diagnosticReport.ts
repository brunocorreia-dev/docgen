import type { SessionStatus } from '@/app/providers/AppProviders';
import type { LocalePreference, ResolvedTheme } from '@/preferences/uiPreferences';
import type { SseConnectionState } from '@/services/events/sseClient';
import type { DataMode, MemoryOverview, SystemHealth } from '@/types/domain';

export type DiagnosticStatus =
  | 'AVAILABLE'
  | 'DEGRADED'
  | 'UNAVAILABLE'
  | 'NOT_CONFIGURED'
  | 'UNKNOWN';

export interface DiagnosticComponentCheck {
  id: string;
  name: string;
  status: DiagnosticStatus;
  source: string;
  detail: string;
  recoveryHint: string | null;
}

export interface SanitizedDiagnosticSnapshot {
  generatedAt: string;
  dataMode: DataMode;
  locale: LocalePreference;
  theme: ResolvedTheme;
  backendVersion: string;
  contractVersion: string;
  sessionStatus: SessionStatus;
  sseState: SseConnectionState;
  browserOnline: boolean;
  components: DiagnosticComponentCheck[];
}

const UNIX_PRIVATE_PATH_PATTERN = /(?:\/(?:home|Users|root|var|tmp|mnt|srv)\/[^\s,;'"`)\]]+)/g;
const WINDOWS_PRIVATE_PATH_PATTERN = /(?:[A-Za-z]:\\[^\s,;'"`)\]]+)/g;
const SECRET_PATTERN =
  /\b(?:Bearer\s+[A-Za-z0-9._~+/=-]+|docgen_session=[^;\s]+|(?:token|secret|password|apikey|api_key)\s*[:=]\s*[^\s,;]+)/gi;

/**
 * Strips potentially sensitive filesystem paths, credentials, tokens, and session cookies
 * from diagnostic detail strings before displaying or exporting them.
 */
export function sanitizeDiagnosticText(input: string | null | undefined): string {
  if (!input) return '';
  return input
    .replace(SECRET_PATTERN, '<redacted>')
    .replace(WINDOWS_PRIVATE_PATH_PATTERN, '<redacted-path>')
    .replace(UNIX_PRIVATE_PATH_PATTERN, '<redacted-path>')
    .trim();
}

function mapRawComponentState(state: string | undefined): DiagnosticStatus {
  switch (state?.toUpperCase()) {
    case 'UP':
    case 'HEALTHY':
    case 'AVAILABLE':
      return 'AVAILABLE';
    case 'DEGRADED':
      return 'DEGRADED';
    case 'DOWN':
    case 'UNAVAILABLE':
    case 'ERROR':
      return 'UNAVAILABLE';
    case 'NOT_CONFIGURED':
    case 'DISABLED':
    case 'DISCONNECTED':
      return 'NOT_CONFIGURED';
    default:
      return 'UNKNOWN';
  }
}

export interface BuildDiagnosticInput {
  health: SystemHealth | null | undefined;
  healthError?: unknown;
  memoryOverview?: MemoryOverview | null;
  dataMode: DataMode;
  locale: LocalePreference;
  theme: ResolvedTheme;
  sessionStatus: SessionStatus;
  sseState: SseConnectionState;
  browserOnline: boolean;
  now?: Date;
}

export function buildDiagnosticSnapshot(input: BuildDiagnosticInput): SanitizedDiagnosticSnapshot {
  const {
    health,
    healthError,
    memoryOverview,
    dataMode,
    locale,
    theme,
    sessionStatus,
    sseState,
    browserOnline,
  } = input;
  const isPt = locale === 'pt-BR';
  const generatedAt = (input.now ?? new Date()).toISOString();
  const rawComponents = health?.components ?? [];
  const findRaw = (name: string) =>
    rawComponents.find((c) => c.name.toLowerCase() === name.toLowerCase());

  const checks: DiagnosticComponentCheck[] = [];

  // 1. Local Backend API
  if (healthError) {
    checks.push({
      id: 'backend',
      name: isPt ? 'Servidor Backend Local' : 'Local Backend Server',
      status: 'UNAVAILABLE',
      source: 'GET /api/v1/system/status',
      detail: sanitizeDiagnosticText(
        healthError instanceof Error ? healthError.message : 'Unable to reach local server',
      ),
      recoveryHint: isPt
        ? 'Inicie o servidor local com `docgen serve` ou abra a interface com `docgen ui`.'
        : 'Start the local server with `docgen serve` or launch via `docgen ui`.',
    });
  } else if (health) {
    checks.push({
      id: 'backend',
      name: isPt ? 'Servidor Backend Local' : 'Local Backend Server',
      status: health.status === 'UP' ? 'AVAILABLE' : 'DEGRADED',
      source: 'GET /api/v1/system/status',
      detail:
        health.status === 'UP'
          ? isPt
            ? `Respondendo normalmente (modo ${dataMode}).`
            : `Responding normally (${dataMode} mode).`
          : isPt
            ? 'Servidor ativo em estado degradado.'
            : 'Server reachable in degraded state.',
      recoveryHint:
        health.status === 'UP'
          ? null
          : isPt
            ? 'Verifique os componentes degradados abaixo.'
            : 'Review degraded components below.',
    });
  } else {
    checks.push({
      id: 'backend',
      name: isPt ? 'Servidor Backend Local' : 'Local Backend Server',
      status: 'UNKNOWN',
      source: 'GET /api/v1/system/status',
      detail: isPt ? 'Status ainda não reportado.' : 'Status not reported yet.',
      recoveryHint: null,
    });
  }

  // 2. Authentication / Local Session
  const sessionDiagStatus: DiagnosticStatus =
    sessionStatus === 'ready'
      ? 'AVAILABLE'
      : sessionStatus === 'exchanging'
        ? 'UNKNOWN'
        : 'UNAVAILABLE';
  checks.push({
    id: 'session',
    name: isPt ? 'Sessão e Autenticação Local' : 'Local Session & Auth',
    status: sessionDiagStatus,
    source: 'HttpOnly cookie /api/v1/session',
    detail:
      sessionStatus === 'ready'
        ? isPt
          ? 'Sessão local ativa (sem credenciais armazenadas no navegador).'
          : 'Active local session (no credentials stored in browser storage).'
        : isPt
          ? `Estado da sessão: ${sessionStatus}.`
          : `Session state: ${sessionStatus}.`,
    recoveryHint:
      sessionStatus === 'ready'
        ? null
        : isPt
          ? 'Execute `docgen ui` no terminal para emitir um novo código de lançamento único.'
          : 'Run `docgen ui` in your terminal to issue a fresh single-use launch code.',
  });

  // 3. Operational Database (H2)
  const rawDb = findRaw('database');
  const dbStatus: DiagnosticStatus = rawDb
    ? mapRawComponentState(rawDb.state)
    : health
      ? mapRawComponentState(health.memory.operationalH2.status)
      : 'UNKNOWN';
  checks.push({
    id: 'database',
    name: isPt ? 'Banco Operacional (H2)' : 'Operational Database (H2)',
    status: dbStatus,
    source: 'GET /api/v1/system/status',
    detail: rawDb?.detail
      ? sanitizeDiagnosticText(rawDb.detail)
      : health
        ? isPt
          ? `Estado reportado: ${health.memory.operationalH2.status}.`
          : `Reported status: ${health.memory.operationalH2.status}.`
        : isPt
          ? 'Não reportado pelo backend.'
          : 'Not reported by backend.',
    recoveryHint:
      dbStatus === 'AVAILABLE' || dbStatus === 'UNKNOWN'
        ? null
        : isPt
          ? 'Verifique permissões e integridade do diretório de dados local do DocGen.'
          : 'Verify local DocGen data directory permissions and database lock state.',
  });

  // 4. Python Engine (never assumed healthy if not present in components)
  const rawEngine = findRaw('engine') ?? findRaw('pythonEngine');
  const engineStatus: DiagnosticStatus = rawEngine
    ? mapRawComponentState(rawEngine.state)
    : 'UNKNOWN';
  checks.push({
    id: 'engine',
    name: isPt ? 'Engine Python / Runtime de IA' : 'Python Engine / AI Runtime',
    status: engineStatus,
    source: 'GET /api/v1/system/status',
    detail: rawEngine
      ? sanitizeDiagnosticText(rawEngine.detail) || `State: ${rawEngine.state}`
      : isPt
        ? 'Componente não reportado separadamente nesta resposta da API.'
        : 'Component not reported separately in this API response.',
    recoveryHint:
      engineStatus === 'UNAVAILABLE' || engineStatus === 'DEGRADED'
        ? isPt
          ? 'Verifique se a engine Python local está instalada e acessível ao backend.'
          : 'Verify that the local Python engine runtime is installed and reachable by the backend.'
        : null,
  });

  // 5. Local AI Provider (Ollama via Backend)
  const rawProvider = findRaw('modelProvider');
  const providerStatus: DiagnosticStatus = rawProvider
    ? mapRawComponentState(rawProvider.state)
    : health
      ? mapRawComponentState(health.provider.status)
      : 'UNKNOWN';
  checks.push({
    id: 'provider',
    name: isPt ? 'Provedor de IA Local (Ollama via Backend)' : 'Local AI Provider (Ollama via Backend)',
    status: providerStatus,
    source: 'GET /api/v1/system/status',
    detail:
      sanitizeDiagnosticText(rawProvider?.detail ?? health?.provider.message) ||
      (health
        ? isPt
          ? `Provedor: ${health.provider.provider} (${health.provider.status}).`
          : `Provider: ${health.provider.provider} (${health.provider.status}).`
        : isPt
          ? 'Não reportado.'
          : 'Not reported.'),
    recoveryHint:
      providerStatus === 'AVAILABLE'
        ? null
        : isPt
          ? 'Inicie o Ollama localmente (`ollama serve`) e verifique se há modelos instalados. Projetos, arquitetura determinística, busca de código e memória continuam funcionando sem IA.'
          : 'Start Ollama locally (`ollama serve`) and ensure a model is pulled. Projects, deterministic architecture, code search, and memory continue working without AI.',
  });

  // 6. Persistent Memory (H2 + Optional Obsidian Vault)
  const obsidian = memoryOverview?.status.obsidianVault ?? health?.memory.obsidianVault;
  const obsidianStatus: DiagnosticStatus = !obsidian
    ? 'UNKNOWN'
    : !obsidian.connected
      ? 'NOT_CONFIGURED'
      : obsidian.indexStatus === 'INDEXED'
        ? 'AVAILABLE'
        : obsidian.indexStatus === 'ERROR'
          ? 'DEGRADED'
          : 'UNKNOWN';
  checks.push({
    id: 'obsidian',
    name: isPt ? 'Obsidian Vault (Opcional)' : 'Obsidian Vault (Optional)',
    status: obsidianStatus,
    source: 'GET /api/v1/memory',
    detail: !obsidian
      ? isPt
        ? 'Status da memória ainda não carregado.'
        : 'Memory status not loaded yet.'
      : !obsidian.connected
        ? isPt
          ? 'Nenhum vault Obsidian conectado. A memória operacional H2 funciona normalmente sem Obsidian.'
          : 'No Obsidian vault connected. Operational H2 memory works normally without Obsidian.'
        : isPt
          ? `Vault conectado (índice: ${obsidian.indexStatus}, notas: ${obsidian.noteCount ?? 0}). Caminho omitido por privacidade.`
          : `Vault connected (index: ${obsidian.indexStatus}, notes: ${obsidian.noteCount ?? 0}). Path omitted for privacy.`,
    recoveryHint:
      obsidianStatus === 'DEGRADED'
        ? isPt
          ? 'Verifique a acessibilidade do vault conectado na tela Memória e clique em Sincronizar.'
          : 'Verify the connected vault accessibility in the Memory page and trigger Sync.'
        : null,
  });

  // 7. Realtime SSE Stream
  const sseDiagStatus: DiagnosticStatus =
    sseState === 'connected'
      ? 'AVAILABLE'
      : sseState === 'demo_static'
        ? 'NOT_CONFIGURED'
        : sseState === 'connecting' || sseState === 'reconnecting'
          ? 'DEGRADED'
          : sseState === 'idle'
            ? 'UNKNOWN'
            : 'UNAVAILABLE';
  checks.push({
    id: 'sse',
    name: isPt ? 'Eventos em Tempo Real (SSE)' : 'Realtime Event Stream (SSE)',
    status: sseDiagStatus,
    source: 'GET /api/v1/events',
    detail: isPt ? `Estado da conexão SSE: ${sseState}.` : `SSE connection state: ${sseState}.`,
    recoveryHint:
      sseDiagStatus === 'UNAVAILABLE' || sseDiagStatus === 'DEGRADED'
        ? isPt
          ? 'Verifique se o backend local está ativo e reconecte o stream SSE.'
          : 'Verify the local backend is running and reconnect the SSE stream.'
        : null,
  });

  // 8. Product & Contract Version
  const backendVersion = health?.backendVersion ?? (isPt ? 'Desconhecida' : 'Unknown');
  const contractVersion = health?.contractVersion ?? (isPt ? 'Não reportada' : 'Not reported');
  checks.push({
    id: 'version',
    name: isPt ? 'Versão do Produto e Contrato OpenAPI' : 'Product & OpenAPI Contract Version',
    status: health?.backendVersion ? 'AVAILABLE' : 'UNKNOWN',
    source: 'GET /api/v1/system/version',
    detail: isPt
      ? `Backend: ${backendVersion} · Contrato API: ${contractVersion}`
      : `Backend: ${backendVersion} · API Contract: ${contractVersion}`,
    recoveryHint: null,
  });

  return {
    generatedAt,
    dataMode,
    locale,
    theme,
    backendVersion,
    contractVersion,
    sessionStatus,
    sseState,
    browserOnline,
    components: checks,
  };
}

export function formatDiagnosticMarkdown(snapshot: SanitizedDiagnosticSnapshot): string {
  const lines = [
    '# DocGen Environment Diagnostic Report (Sanitized)',
    '',
    `- Generated at: ${snapshot.generatedAt}`,
    `- Mode: ${snapshot.dataMode}`,
    `- Backend Version: ${snapshot.backendVersion}`,
    `- OpenAPI Contract: ${snapshot.contractVersion}`,
    `- Session Status: ${snapshot.sessionStatus}`,
    `- SSE State: ${snapshot.sseState}`,
    `- Browser Online: ${snapshot.browserOnline ? 'yes' : 'no'}`,
    `- UI Locale / Theme: ${snapshot.locale} / ${snapshot.theme}`,
    '',
    '## Components',
    '',
    '| Component | Status | Source | Detail |',
    '| --- | --- | --- | --- |',
    ...snapshot.components.map(
      (c) =>
        `| ${c.name} | ${c.status} | \`${c.source}\` | ${c.detail.replaceAll('|', '\\|')} |`,
    ),
    '',
    '_Sanitization guarantee: this report excludes authentication tokens, session cookies, credentials, full private filesystem paths, source code, prompts, diffs, logs, and memory contents._',
    '',
  ];
  return lines.join('\n');
}

export function formatDiagnosticJson(snapshot: SanitizedDiagnosticSnapshot): string {
  return JSON.stringify(snapshot, null, 2);
}

export function triggerLocalDownload(filename: string, content: string, mimeType: string): void {
  if (typeof document === 'undefined' || typeof URL === 'undefined') return;
  const blob = new Blob([content], { type: mimeType });
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = filename;
  anchor.rel = 'noopener';
  document.body.appendChild(anchor);
  anchor.click();
  document.body.removeChild(anchor);
  URL.revokeObjectURL(url);
}
