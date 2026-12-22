import {
  AlertCircle,
  FlaskConical,
  Inbox,
  KeyRound,
  Lock,
  RefreshCw,
  ServerOff,
  Terminal,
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

function problemRecoveryHint(code: string | undefined): string | null {
  switch (code) {
    case 'APPROVAL_OUTDATED':
      return 'The plan or change set was updated since you opened it. Review the latest version before approving.';
    case 'INVALID_STATE':
      return 'This resource changed state outside this view (for example, via the CLI). Reload to inspect the current state.';
    case 'RESUME_CONFLICT':
      return 'Repository files changed after the interruption (listed above). Restore the modified files or cancel this task.';
    case 'TASK_ACTIVE':
      return 'This project still has an active task. Cancel or wait for active tasks to finish before removing the registration.';
    case 'MODEL_NOT_CHOSEN':
      return 'No default model is configured and no model was provided. Specify a local model name and retry creating the task.';
    case 'REPOSITORY_UNAVAILABLE':
      return 'The project repository directory is currently unreachable on disk. Verify the local path and retry.';
    case 'NOTE_EXISTS':
      return 'A note with the same category, project, and title already exists. Open the existing note (ID listed above) to update it.';
    case 'NOTE_CONFLICT':
      return 'The note body changed outside this editor (for example, in Obsidian or the CLI). Reload the latest version before saving again.';
    case 'NOTE_READ_ONLY':
      return 'This note lives in an unmanaged Obsidian folder outside DocGen/. Edit it directly in Obsidian.';
    case 'VAULT_NOT_CONNECTED':
      return 'No Obsidian vault is currently connected. Connect a vault before syncing.';
    case 'VAULT_UNAVAILABLE':
      return 'The connected Obsidian vault cannot be accessed right now (reason above). Search continues using the last scan until the vault returns.';
    case 'DEPENDENCY_UNAVAILABLE':
      return 'A local dependency (engine or Ollama) is currently unavailable. Check System Status or Models.';
    case 'RATE_LIMITED':
      return 'Too many requests sent to the local server. Wait briefly before retrying.';
    default:
      return null;
  }
}

export function ErrorState({ title = 'Unable to load data', error, onRetry }: ErrorStateProps) {
  if (isApiError(error) && error.kind === 'BACKEND_UNAVAILABLE') {
    return <BackendUnavailableState message={error.message} onRetry={onRetry} />;
  }
  if (isApiError(error) && error.kind === 'UNAUTHORIZED') {
    return <SessionExpiredState message={error.message} traceId={error.traceId} onRetry={onRetry} />;
  }
  if (isApiError(error) && error.kind === 'PERMISSION_DENIED') {
    return <PermissionDeniedState message={error.message} />;
  }

  const message =
    error instanceof Error
      ? error.message
      : 'An unexpected error occurred while contacting the backend.';
  const code = isApiError(error) ? error.code : undefined;
  const traceId = isApiError(error) ? error.traceId : undefined;
  const fieldErrors = isApiError(error) ? error.fieldErrors : [];
  const recoveryHint = problemRecoveryHint(code);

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

/**
 * Shown on HTTP 401 (`UNAUTHENTICATED`) or after ending a local GUI session.
 * Follows docs/api/frontend-integration.md §1: DocGen uses single-use launch codes
 * exchanged for HttpOnly cookies — there is no password login form.
 */
export function SessionExpiredState({
  title = 'Local Session Required',
  message,
  traceId,
  onRetry,
}: {
  title?: string;
  message?: string;
  traceId?: string;
  onRetry?: () => void;
}) {
  return (
    <div
      role="alert"
      className="rounded-[var(--dg-radius-lg)] border border-[var(--dg-warning-border)] bg-[var(--dg-bg-surface)] p-5"
    >
      <div className="flex items-start gap-3">
        <KeyRound aria-hidden="true" className="mt-0.5 h-5 w-5 shrink-0 text-[var(--dg-warning)]" />
        <div className="min-w-0 flex-1">
          <h3 className="text-[14px] font-semibold text-[var(--dg-text-primary)]">{title}</h3>
          <p className="mt-1 text-[13px] text-[var(--dg-text-secondary)]">
            {message ||
              'Your local DocGen session cookie is missing, expired, or was closed. Re-open this interface from the terminal to issue a fresh single-use launch code.'}
          </p>
          <div className="mt-3 inline-flex items-center gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-3 py-1.5 font-mono text-[12px] text-[var(--dg-text-primary)]">
            <Terminal aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-accent)]" />
            <code>docgen ui</code>
          </div>
          <p className="mt-2 text-[12px] text-[var(--dg-text-muted)]">
            Launch codes are single-use and expire after 60 seconds. Sessions are authenticated
            exclusively through <code className="font-mono">HttpOnly</code> cookies without
            storing tokens in browser storage.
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
                Check Session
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
