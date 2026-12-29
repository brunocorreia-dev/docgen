import {
  Check,
  CheckCircle2,
  Copy,
  Download,
  RefreshCw,
} from 'lucide-react';
import { useMemo, useState } from 'react';
import { useWorkspace } from '@/app/providers/AppProviders';
import { PageHeader } from '@/components/shared/PageHeader';
import { Alert } from '@/components/ui/Alert';
import { Badge, type BadgeProps } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Panel } from '@/components/ui/Panel';
import { useMemoryOverview } from '@/hooks/useMemory';
import { useOverview } from '@/hooks/useOverview';
import { useUiPreferences } from '@/preferences/useUiPreferences';
import {
  buildDiagnosticSnapshot,
  formatDiagnosticJson,
  formatDiagnosticMarkdown,
  triggerLocalDownload,
  type DiagnosticStatus,
} from './diagnosticReport';

function statusBadgeTone(status: DiagnosticStatus): NonNullable<BadgeProps['tone']> {
  switch (status) {
    case 'AVAILABLE':
      return 'success';
    case 'DEGRADED':
      return 'warning';
    case 'UNAVAILABLE':
      return 'danger';
    case 'NOT_CONFIGURED':
      return 'info';
    case 'UNKNOWN':
    default:
      return 'neutral';
  }
}

export function DiagnosticsPage() {
  const { dataMode, isOnline, reconnectSse, sessionStatus, sseState } = useWorkspace();
  const { locale, resolvedTheme, t } = useUiPreferences();
  const overviewQuery = useOverview();
  const memoryQuery = useMemoryOverview();
  const [copied, setCopied] = useState(false);

  const snapshot = useMemo(
    () =>
      buildDiagnosticSnapshot({
        health: overviewQuery.data?.data.health,
        healthError: overviewQuery.isError ? overviewQuery.error : undefined,
        memoryOverview: memoryQuery.data?.data,
        dataMode,
        locale,
        theme: resolvedTheme,
        sessionStatus,
        sseState,
        browserOnline: isOnline,
      }),
    [
      overviewQuery.data,
      overviewQuery.isError,
      overviewQuery.error,
      memoryQuery.data,
      dataMode,
      locale,
      resolvedTheme,
      sessionStatus,
      sseState,
      isOnline,
    ],
  );

  const issues = useMemo(
    () =>
      snapshot.components.filter(
        (c) => (c.status === 'UNAVAILABLE' || c.status === 'DEGRADED') && c.recoveryHint,
      ),
    [snapshot.components],
  );

  function statusLabel(status: DiagnosticStatus): string {
    switch (status) {
      case 'AVAILABLE':
        return t('common.available');
      case 'DEGRADED':
        return t('common.degraded');
      case 'UNAVAILABLE':
        return t('common.unavailable');
      case 'NOT_CONFIGURED':
        return t('common.notConfigured');
      case 'UNKNOWN':
      default:
        return t('common.unknown');
    }
  }

  function handleRecheck() {
    void overviewQuery.refetch();
    void memoryQuery.refetch();
    if (sseState === 'disconnected' || sseState === 'unavailable') {
      reconnectSse();
    }
  }

  function handleExportMarkdown() {
    const md = formatDiagnosticMarkdown(snapshot);
    triggerLocalDownload('docgen-diagnostics-sanitized.md', md, 'text/markdown;charset=utf-8');
  }

  function handleExportJson() {
    const json = formatDiagnosticJson(snapshot);
    triggerLocalDownload(
      'docgen-diagnostics-sanitized.json',
      json,
      'application/json;charset=utf-8',
    );
  }

  async function handleCopySummary() {
    const md = formatDiagnosticMarkdown(snapshot);
    try {
      if (typeof navigator !== 'undefined' && navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(md);
        setCopied(true);
        window.setTimeout(() => setCopied(false), 2500);
      }
    } catch {
      // Clipboard access can be restricted in headless contexts; ignore safely.
    }
  }

  const isChecking = overviewQuery.isFetching || memoryQuery.isFetching;

  return (
    <div className="space-y-4">
      <PageHeader
        title={t('diagnostics.title')}
        description={t('diagnostics.subtitle')}
        actions={
          <Button size="sm" variant="primary" onClick={handleRecheck} disabled={isChecking}>
            <RefreshCw
              aria-hidden="true"
              className={`h-3.5 w-3.5 ${isChecking ? 'animate-spin' : ''}`}
            />
            {isChecking ? t('common.checking') : t('diagnostics.recheck')}
          </Button>
        }
      />

      <Alert tone="info" title={t('diagnostics.reportTitle')}>
        <p>{t('diagnostics.privacyNotice')}</p>
        <p className="mt-1 text-[11px] text-[var(--dg-text-muted)]">
          {t('diagnostics.contractNote')}
        </p>
      </Alert>

      <Panel
        title={t('diagnostics.componentsTitle')}
        subtitle={t('diagnostics.componentsSubtitle')}
      >
        <div className="grid grid-cols-1 gap-3 md:grid-cols-2">
          {snapshot.components.map((component) => (
            <div
              key={component.id}
              data-diagnostic-component={component.id}
              data-diagnostic-status={component.status}
              className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3"
            >
              <div className="flex flex-wrap items-center justify-between gap-2">
                <h3 className="text-[13px] font-semibold text-[var(--dg-text-primary)]">
                  {component.name}
                </h3>
                <Badge tone={statusBadgeTone(component.status)}>
                  {statusLabel(component.status)}
                </Badge>
              </div>
              <p className="mt-1 font-mono text-[11px] text-[var(--dg-text-muted)]">
                {component.source}
              </p>
              <p className="mt-1.5 text-[12px] text-[var(--dg-text-secondary)]">
                {component.detail}
              </p>
              {component.recoveryHint && (
                <p className="mt-2 rounded-[var(--dg-radius-sm)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)] px-2.5 py-1.5 text-[11px] text-[var(--dg-text-primary)]">
                  {component.recoveryHint}
                </p>
              )}
            </div>
          ))}
        </div>
      </Panel>

      <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
        <Panel title={t('diagnostics.recoveryTitle')}>
          {issues.length === 0 ? (
            <div className="flex items-center gap-2 text-[12px] text-[var(--dg-success)]">
              <CheckCircle2 aria-hidden="true" className="h-4 w-4 shrink-0" />
              <span>{t('diagnostics.allHealthy')}</span>
            </div>
          ) : (
            <ul className="space-y-2.5">
              {issues.map((item) => (
                <li
                  key={item.id}
                  className="rounded-[var(--dg-radius-md)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)] p-3"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-[12px] font-semibold text-[var(--dg-text-primary)]">
                      {item.name}
                    </span>
                    <Badge tone={statusBadgeTone(item.status)}>
                      {statusLabel(item.status)}
                    </Badge>
                  </div>
                  <p className="mt-1 text-[12px] text-[var(--dg-text-secondary)]">
                    {item.recoveryHint}
                  </p>
                </li>
              ))}
            </ul>
          )}
        </Panel>

        <Panel
          title={t('diagnostics.reportTitle')}
          subtitle={t('diagnostics.reportSubtitle')}
        >
          <div className="space-y-3">
            <div className="flex flex-wrap gap-2">
              <Button size="sm" variant="secondary" onClick={handleExportMarkdown}>
                <Download aria-hidden="true" className="h-3.5 w-3.5" />
                {t('common.exportMarkdown')}
              </Button>
              <Button size="sm" variant="secondary" onClick={handleExportJson}>
                <Download aria-hidden="true" className="h-3.5 w-3.5" />
                {t('common.exportJson')}
              </Button>
              <Button size="sm" variant="ghost" onClick={() => void handleCopySummary()}>
                {copied ? (
                  <Check aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-success)]" />
                ) : (
                  <Copy aria-hidden="true" className="h-3.5 w-3.5" />
                )}
                {copied ? t('common.copied') : t('common.copySummary')}
              </Button>
            </div>
            <pre className="max-h-56 overflow-auto rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 font-mono text-[11px] leading-relaxed text-[var(--dg-text-secondary)]">
              {formatDiagnosticMarkdown(snapshot)}
            </pre>
          </div>
        </Panel>
      </div>
    </div>
  );
}
