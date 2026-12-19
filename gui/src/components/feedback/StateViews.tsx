import {
  AlertCircle,
  FlaskConical,
  Inbox,
  Lock,
  RefreshCw,
  ServerOff,
  WifiOff,
} from 'lucide-react';
import type { ReactNode } from 'react';
import { Button } from '@/components/ui/Button';
import { Skeleton } from '@/components/ui/Skeleton';
import { isApiError } from '@/services/api/errors';

export function LoadingState({ label = 'Loading data…' }: { label?: string }) {
  return (
    <div role="status" aria-busy="true" aria-label={label} className="space-y-3">
      <div className="grid grid-cols-1 gap-3 md:grid-cols-3">
        <Skeleton className="h-24 w-full" />
        <Skeleton className="h-24 w-full" />
        <Skeleton className="h-24 w-full" />
      </div>
      <Skeleton className="h-44 w-full" />
      <span className="sr-only">{label}</span>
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

export function ErrorState({ title = 'Unable to load data', error, onRetry }: ErrorStateProps) {
  if (isApiError(error) && error.kind === 'BACKEND_UNAVAILABLE') {
    return <BackendUnavailableState message={error.message} onRetry={onRetry} />;
  }
  if (isApiError(error) && error.kind === 'PERMISSION_DENIED') {
    return <PermissionDeniedState message={error.message} />;
  }

  const message =
    error instanceof Error ? error.message : 'An unexpected error occurred while contacting the backend.';
  const code = isApiError(error) ? error.code : undefined;
  const traceId = isApiError(error) ? error.traceId : undefined;

  return (
    <div
      role="alert"
      className="rounded-[var(--dg-radius-lg)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)] p-4"
    >
      <div className="flex items-start gap-2.5">
        <AlertCircle aria-hidden="true" className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-danger)]" />
        <div className="min-w-0 flex-1">
          <h3 className="text-[13px] font-semibold text-[var(--dg-text-primary)]">{title}</h3>
          <p className="mt-1 text-[12px] text-[var(--dg-text-secondary)]">{message}</p>
          {(code || traceId) && (
            <p className="mt-1 font-mono text-[11px] text-[var(--dg-text-muted)]">
              {code ? `Code: ${code}` : ''}
              {code && traceId ? ' · ' : ''}
              {traceId ? `Trace: ${traceId}` : ''}
            </p>
          )}
          {onRetry && (
            <div className="mt-3">
              <Button size="sm" variant="secondary" onClick={onRetry}>
                <RefreshCw aria-hidden="true" className="h-3.5 w-3.5" />
                Retry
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
  return (
    <div
      role="alert"
      className="rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-surface)] p-5"
    >
      <div className="flex items-start gap-3">
        <ServerOff aria-hidden="true" className="mt-0.5 h-5 w-5 shrink-0 text-[var(--dg-danger)]" />
        <div className="min-w-0 flex-1">
          <h3 className="text-[14px] font-semibold text-[var(--dg-text-primary)]">
            Local DocGen Backend Unavailable
          </h3>
          <p className="mt-1 text-[13px] text-[var(--dg-text-secondary)]">
            {message ||
              'The web interface could not connect to the local DocGen API server. Start the DocGen backend daemon locally and retry.'}
          </p>
          {baseUrl && (
            <p className="mt-2 font-mono text-[12px] text-[var(--dg-text-muted)]">
              Target endpoint: {baseUrl}
            </p>
          )}
          <p className="mt-2 text-[12px] text-[var(--dg-text-muted)]">
            This interface does not simulate backend state in live mode. You can continue operating
            DocGen directly from the CLI while the local API is offline.
          </p>
          {onRetry && (
            <div className="mt-3">
              <Button size="sm" variant="primary" onClick={onRetry}>
                <RefreshCw aria-hidden="true" className="h-3.5 w-3.5" />
                Reconnect
              </Button>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}

export function PermissionDeniedState({ message }: { message?: string }) {
  return (
    <div
      role="alert"
      className="rounded-[var(--dg-radius-lg)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)] p-4"
    >
      <div className="flex items-start gap-2.5">
        <Lock aria-hidden="true" className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-warning)]" />
        <div>
          <h3 className="text-[13px] font-semibold text-[var(--dg-text-primary)]">
            Operation Not Permitted
          </h3>
          <p className="mt-1 text-[12px] text-[var(--dg-text-secondary)]">
            {message ||
              'The DocGen backend rejected this action according to local workspace security policies.'}
          </p>
        </div>
      </div>
    </div>
  );
}

export function DemoModeBanner() {
  return (
    <div
      role="status"
      aria-label="Demonstration mode active"
      className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)] px-4 py-1.5 text-[12px] text-[var(--dg-warning)]"
    >
      <div className="flex items-center gap-2">
        <FlaskConical aria-hidden="true" className="h-3.5 w-3.5 shrink-0" />
        <span className="font-mono font-semibold uppercase tracking-wide">Demo Mode</span>
        <span className="text-[var(--dg-text-primary)]">
          Showing development fixtures while <code className="font-mono">docs/api/openapi.yaml</code>{' '}
          endpoints are pending. Realtime agent activity is not simulated.
        </span>
      </div>
    </div>
  );
}

export function OfflineBanner() {
  return (
    <div
      role="status"
      className="flex items-center gap-2 border-b border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)] px-4 py-1.5 text-[12px] text-[var(--dg-danger)]"
    >
      <WifiOff aria-hidden="true" className="h-3.5 w-3.5 shrink-0" />
      <span>Browser is offline. Local requests will resume once connectivity is restored.</span>
    </div>
  );
}
