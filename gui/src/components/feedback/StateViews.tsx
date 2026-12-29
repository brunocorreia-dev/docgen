import {
  AlertCircle,
  ChevronDown,
  ChevronRight,
  FlaskConical,
  Inbox,
  KeyRound,
  Lock,
  RefreshCw,
  ServerOff,
  Terminal,
  WifiOff,
} from 'lucide-react';
import { useState, type ReactNode } from 'react';
import { Button } from '@/components/ui/Button';
import { Skeleton } from '@/components/ui/Skeleton';
import type { TranslationKey } from '@/i18n';
import { useI18n } from '@/preferences/useUiPreferences';
import { isApiError } from '@/services/api/errors';

export function LoadingState({ label }: { label?: string }) {
  const { t } = useI18n();
  const effectiveLabel = label ?? t('common.loading');
  return (
    <div role="status" aria-busy="true" aria-label={effectiveLabel} className="space-y-3">
      <div className="grid grid-cols-1 gap-3 md:grid-cols-3">
        <Skeleton className="h-24 w-full" />
        <Skeleton className="h-24 w-full" />
        <Skeleton className="h-24 w-full" />
      </div>
      <Skeleton className="h-44 w-full" />
      <span className="sr-only">{effectiveLabel}</span>
    </div>
  );
}

export interface EmptyStateProps {
  title: string;
  description: string;
  action?: ReactNode;
}

export function EmptyState({ title, description, action }: EmptyStateProps) {
  return (
    <div className="flex flex-col items-start gap-2 rounded-[var(--dg-radius-lg)] border border-dashed border-[var(--dg-border-default)] bg-[var(--dg-bg-surface)] p-5">
      <div className="flex items-center gap-2 text-[var(--dg-text-primary)]">
        <Inbox aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />
        <h3 className="text-[13px] font-semibold">{title}</h3>
      </div>
      <p className="max-w-xl text-[12px] text-[var(--dg-text-secondary)]">{description}</p>
      {action && <div className="mt-1">{action}</div>}
    </div>
  );
}

export interface ErrorStateProps {
  title?: string;
  error: unknown;
  onRetry?: () => void;
}

const KNOWN_ERROR_HINT_KEYS: Record<string, TranslationKey> = {
  APPROVAL_OUTDATED: 'errors.hint.APPROVAL_OUTDATED',
  INVALID_STATE: 'errors.hint.INVALID_STATE',
  RESUME_CONFLICT: 'errors.hint.RESUME_CONFLICT',
  TASK_ACTIVE: 'errors.hint.TASK_ACTIVE',
  MODEL_NOT_CHOSEN: 'errors.hint.MODEL_NOT_CHOSEN',
  REPOSITORY_UNAVAILABLE: 'errors.hint.REPOSITORY_UNAVAILABLE',
  NOTE_EXISTS: 'errors.hint.NOTE_EXISTS',
  NOTE_CONFLICT: 'errors.hint.NOTE_CONFLICT',
  NOTE_READ_ONLY: 'errors.hint.NOTE_READ_ONLY',
  VAULT_NOT_CONNECTED: 'errors.hint.VAULT_NOT_CONNECTED',
  VAULT_UNAVAILABLE: 'errors.hint.VAULT_UNAVAILABLE',
  DEPENDENCY_UNAVAILABLE: 'errors.hint.DEPENDENCY_UNAVAILABLE',
  RATE_LIMITED: 'errors.hint.RATE_LIMITED',
  WRITE_NOT_ALLOWED: 'errors.hint.WRITE_NOT_ALLOWED',
};

export function ErrorState({ title, error, onRetry }: ErrorStateProps) {
  const { t } = useI18n();
  const [detailsOpen, setDetailsOpen] = useState(false);

  if (isApiError(error) && error.kind === 'BACKEND_UNAVAILABLE') {
    return <BackendUnavailableState message={error.message} onRetry={onRetry} />;
  }
  if (isApiError(error) && error.kind === 'UNAUTHORIZED') {
    return <SessionExpiredState message={error.message} traceId={error.traceId} onRetry={onRetry} />;
  }
  if (isApiError(error) && error.kind === 'PERMISSION_DENIED') {
    return <PermissionDeniedState message={error.message} />;
  }

  const effectiveTitle = title ?? t('errors.unableToLoad');
  const message = error instanceof Error ? error.message : t('errors.unexpected');
  const code = isApiError(error) ? error.code : undefined;
  const status = isApiError(error) ? error.status : undefined;
  const traceId = isApiError(error) ? error.traceId : undefined;
  const fieldErrors = isApiError(error) ? error.fieldErrors : [];
  const hintKey = code ? KNOWN_ERROR_HINT_KEYS[code] : undefined;
  const recoveryHint = hintKey ? t(hintKey) : null;
  const hasTechnicalDetails = Boolean(code || traceId || status);

  return (
    <div
      role="alert"
      className="rounded-[var(--dg-radius-lg)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)] p-4"
    >
      <div className="flex items-start gap-2.5">
        <AlertCircle aria-hidden="true" className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-danger)]" />
        <div className="min-w-0 flex-1">
          <h3 className="text-[13px] font-semibold text-[var(--dg-text-primary)]">{effectiveTitle}</h3>
          <p className="mt-1 text-[12px] text-[var(--dg-text-secondary)]">{message}</p>
          {recoveryHint && (
            <p className="mt-1 text-[12px] text-[var(--dg-text-primary)]">{recoveryHint}</p>
          )}
          {fieldErrors.length > 0 && (
            <ul className="mt-2 space-y-1 font-mono text-[11px] text-[var(--dg-text-primary)]">
              {fieldErrors.map((fieldError) => (
                <li key={`${fieldError.field}-${fieldError.message}`}>
                  <span className="text-[var(--dg-danger)]">{fieldError.field}</span>:{' '}
                  {fieldError.message}
                </li>
              ))}
            </ul>
          )}
          {(code || traceId) && (
            <p className="mt-1.5 font-mono text-[11px] text-[var(--dg-text-muted)]">
              {code ? `${t('common.errorCode')}: ${code}` : ''}
              {code && traceId ? ' · ' : ''}
              {traceId ? `Trace: ${traceId}` : ''}
            </p>
          )}
          {hasTechnicalDetails && (
            <div className="mt-2">
              <button
                type="button"
                aria-expanded={detailsOpen}
                onClick={() => setDetailsOpen((open) => !open)}
                className="inline-flex items-center gap-1 rounded-[var(--dg-radius-sm)] text-[11px] font-medium text-[var(--dg-text-secondary)] hover:text-[var(--dg-text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)]"
              >
                {detailsOpen ? (
                  <ChevronDown aria-hidden="true" className="h-3.5 w-3.5" />
                ) : (
                  <ChevronRight aria-hidden="true" className="h-3.5 w-3.5" />
                )}
                <span>{detailsOpen ? t('common.hideDetails') : t('common.expandDetails')}</span>
              </button>
              {detailsOpen && (
                <dl className="mt-1.5 grid grid-cols-1 gap-1 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] px-3 py-2 font-mono text-[11px] text-[var(--dg-text-secondary)] sm:grid-cols-2">
                  {code && (
                    <div>
                      <dt className="inline text-[var(--dg-text-muted)]">{t('common.errorCode')}: </dt>
                      <dd className="inline text-[var(--dg-text-primary)]">{code}</dd>
                    </div>
                  )}
                  {typeof status === 'number' && status > 0 && (
                    <div>
                      <dt className="inline text-[var(--dg-text-muted)]">HTTP: </dt>
                      <dd className="inline text-[var(--dg-text-primary)]">{status}</dd>
                    </div>
                  )}
                  {traceId && (
                    <div className="sm:col-span-2">
                      <dt className="inline text-[var(--dg-text-muted)]">{t('common.traceId')}: </dt>
                      <dd className="inline break-all text-[var(--dg-text-primary)]">{traceId}</dd>
                    </div>
                  )}
                  {recoveryHint && (
                    <div className="sm:col-span-2">
                      <dt className="inline text-[var(--dg-text-muted)]">{t('common.nextAction')}: </dt>
                      <dd className="inline font-sans text-[var(--dg-text-primary)]">{recoveryHint}</dd>
                    </div>
                  )}
                </dl>
              )}
            </div>
          )}
          {onRetry && (
            <div className="mt-3">
              <Button size="sm" variant="secondary" onClick={onRetry}>
                <RefreshCw aria-hidden="true" className="h-3.5 w-3.5" />
                {t('common.retry')}
              </Button>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}

/**
 * Shown on HTTP 401 (`UNAUTHENTICATED`) or after ending a local GUI session.
 * Follows docs/api/frontend-integration.md §1: DocGen uses single-use launch codes
 * exchanged for HttpOnly cookies — there is no password login form.
 */
export function SessionExpiredState({
  title,
  message,
  traceId,
  onRetry,
}: {
  title?: string;
  message?: string;
  traceId?: string;
  onRetry?: () => void;
}) {
  const { t } = useI18n();
  return (
    <div
      role="alert"
      className="rounded-[var(--dg-radius-lg)] border border-[var(--dg-warning-border)] bg-[var(--dg-bg-surface)] p-5"
    >
      <div className="flex items-start gap-3">
        <KeyRound aria-hidden="true" className="mt-0.5 h-5 w-5 shrink-0 text-[var(--dg-warning)]" />
        <div className="min-w-0 flex-1">
          <h3 className="text-[14px] font-semibold text-[var(--dg-text-primary)]">
            {title ?? t('errors.sessionRequiredTitle')}
          </h3>
          <p className="mt-1 text-[13px] text-[var(--dg-text-secondary)]">
            {message || t('errors.sessionRequiredBody')}
          </p>
          <div className="mt-3 inline-flex items-center gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-3 py-1.5 font-mono text-[12px] text-[var(--dg-text-primary)]">
            <Terminal aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-accent)]" />
            <code>docgen ui</code>
          </div>
          <p className="mt-2 text-[12px] text-[var(--dg-text-muted)]">
            {t('errors.sessionCookieNote')}
          </p>
          {traceId && (
            <p className="mt-1.5 font-mono text-[11px] text-[var(--dg-text-muted)]">
              Trace: {traceId}
            </p>
          )}
          {onRetry && (
            <div className="mt-3">
              <Button size="sm" variant="secondary" onClick={onRetry}>
                <RefreshCw aria-hidden="true" className="h-3.5 w-3.5" />
                {t('errors.checkSession')}
              </Button>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}

export function BackendUnavailableState({
  baseUrl,
  message,
  onRetry,
}: {
  baseUrl?: string;
  message?: string;
  onRetry?: () => void;
}) {
  const { t } = useI18n();
  return (
    <div
      role="alert"
      className="rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-surface)] p-5"
    >
      <div className="flex items-start gap-3">
        <ServerOff aria-hidden="true" className="mt-0.5 h-5 w-5 shrink-0 text-[var(--dg-danger)]" />
        <div className="min-w-0 flex-1">
          <h3 className="text-[14px] font-semibold text-[var(--dg-text-primary)]">
            {t('errors.backendUnavailableTitle')}
          </h3>
          <p className="mt-1 text-[13px] text-[var(--dg-text-secondary)]">
            {message || t('errors.backendUnavailableBody')}
          </p>
          {baseUrl && (
            <p className="mt-2 font-mono text-[12px] text-[var(--dg-text-muted)]">
              Target endpoint: {baseUrl}
            </p>
          )}
          <p className="mt-2 text-[12px] text-[var(--dg-text-muted)]">
            {t('errors.backendUnavailableNote')}
          </p>
          {onRetry && (
            <div className="mt-3">
              <Button size="sm" variant="primary" onClick={onRetry}>
                <RefreshCw aria-hidden="true" className="h-3.5 w-3.5" />
                {t('common.reconnect')}
              </Button>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}

export function PermissionDeniedState({ message }: { message?: string }) {
  const { t } = useI18n();
  return (
    <div
      role="alert"
      className="rounded-[var(--dg-radius-lg)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)] p-4"
    >
      <div className="flex items-start gap-2.5">
        <Lock aria-hidden="true" className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-warning)]" />
        <div>
          <h3 className="text-[13px] font-semibold text-[var(--dg-text-primary)]">
            {t('errors.permissionDeniedTitle')}
          </h3>
          <p className="mt-1 text-[12px] text-[var(--dg-text-secondary)]">
            {message || t('errors.permissionDeniedBody')}
          </p>
        </div>
      </div>
    </div>
  );
}

export function DemoModeBanner() {
  const { locale } = useI18n();
  if (import.meta.env.PROD) {
    return null;
  }
  return (
    <div
      role="status"
      aria-label="Demonstration mode active"
      className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)] px-4 py-1.5 text-[12px] text-[var(--dg-warning)]"
    >
      <div className="flex items-center gap-2">
        <FlaskConical aria-hidden="true" className="h-3.5 w-3.5 shrink-0" />
        <span className="font-mono font-semibold uppercase tracking-wide">
          {locale === 'pt-BR' ? 'Modo Demo' : 'Demo Mode'}
        </span>
        <span className="text-[var(--dg-text-primary)]">
          {locale === 'pt-BR'
            ? 'Exibindo dados de demonstração de desenvolvimento. Atividade em tempo real de agentes não é simulada.'
            : 'Showing development fixtures while docs/api/openapi.yaml endpoints are pending. Realtime agent activity is not simulated.'}
        </span>
      </div>
    </div>
  );
}

export function OfflineBanner() {
  const { t } = useI18n();
  return (
    <div
      role="status"
      className="flex items-center gap-2 border-b border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)] px-4 py-1.5 text-[12px] text-[var(--dg-danger)]"
    >
      <WifiOff aria-hidden="true" className="h-3.5 w-3.5 shrink-0" />
      <span>{t('shell.offlineBanner')}</span>
    </div>
  );
}
